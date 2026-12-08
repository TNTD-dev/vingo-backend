# System Deployment

Tài liệu mô tả hạ tầng triển khai trên AWS, cấu hình chia sẻ giữa ba repository, luồng CI/CD, thứ tự khởi tạo/rollout, xác minh sau triển khai và hướng dẫn chạy tích hợp local.

## Contents

- [Environment Topology](#environment-topology)
- [Shared Configuration](#shared-configuration)
- [Deployment Order](#deployment-order)
- [End-to-end Verification](#end-to-end-verification)
- [Local Integration](#local-integration)
- [Backup and Recovery](#backup-and-recovery)
- [Rollback & Production Readiness](#rollback--production-readiness)

## Environment Topology

Môi trường staging chạy trên **AWS Cloud (`ap-southeast-2 · Sydney`)** trong cùng một **AWS VPC**:

- **Amazon EC2 (App Server):** một máy ảo Linux (~2 GB RAM) chạy toàn bộ stack bằng Docker Compose tại `~/vingo/`. Outer **Edge Caddy** là public ingress duy nhất (`:80`/`:443`, Auto TLS) cho Web SPA, REST, business SSE, chat SSE, Swagger và health check của Backend. Các container `web` (`:80`), `api` (2 replicas, `:8080`), `agent` (`:8090`) và `redis` (`:6379`) chỉ nghe trong mạng nội bộ Compose; `worker` không mở HTTP.
- **Amazon EC2 (Self-Hosted Runner):** runner GitHub Actions (`[self-hosted, linux, x64, aws]`) đặt trong cùng VPC để build image Backend và SSH qua **Private IP (`:22`)** vào App Server khi rollout cho cả ba repo.
- **Amazon RDS (PostgreSQL 18, `:5432`):** cơ sở dữ liệu managed nằm ngoài Compose, lưu chung Business Schema (quản lý bởi Flyway) và `agent` Schema (quản lý bởi Alembic với role tách biệt).
- **Container Registry:** GitHub Container Registry (`ghcr.io/tntd-dev/*`) lưu image của cả ba service.

![Vingo CI/CD & AWS Deployment Architecture](../assets/system-deployment-architecture.svg)

### Network and Port Boundaries

| Layer | Port / Protocol | Exposure and rule |
| --- | --- | --- |
| Edge Caddy (`caddy`) | `80`, `443` (HTTPS / Auto TLS) | Public ingress theo `DOMAIN`. Chuyển `/api/*`, `/api/v1/me/stream`, `/swagger-ui*`, `/v3/api-docs*`, `/actuator/health*` vào `api:8080`; các đường dẫn còn lại vào `web:80`. |
| SSH Deploy (`EC2 Runner` → `EC2 App`) | `22` (SSH) | Chỉ đi qua **Private IP** trong AWS VPC từ Self-Hosted Runner vào `~/vingo`. |
| Compose Internal Network | `80` (`web`), `8080` (`api`), `8090` (`agent`), `6379` (`redis`) | Chỉ giao tiếp nội bộ giữa các container. Backend gọi Agent qua `http://agent:8090` kèm JWT HS256; Agent gọi ngược Backend qua `http://api:8080/api/v1`. |
| Amazon RDS (`PostgreSQL 18`) | `5432` (PostgreSQL) | Truy cập từ `EC2 App Server` trong VPC cho `api`, `worker` và `agent` (gồm cả container one-off chạy Alembic). |

## Shared Configuration

Compose, Caddyfile và biến môi trường được chuẩn bị sẵn trên EC2 App Server trước khi các workflow SSH vào `~/vingo`.

| File or setting | Value and ownership |
| --- | --- |
| `~/vingo/compose.yaml`, `~/vingo/Caddyfile` | Lấy từ `vingo-backend/deploy/`. Workflow từng repo chỉ cập nhật container image, không tự upload hai file này. |
| `~/vingo/.env` | `DOMAIN`, kết nối RDS Backend (`DB_URL`, `DB_USER`, `DB_PASSWORD`), `REDIS_URL`, cookie Origin, VNPay, Resend mail, Geoapify, `QR_SECRET`, `AGENT_URL=http://agent:8090` và `AGENT_TOKEN_SECRET`. |
| `~/vingo/.env.agent` | Kết nối RDS cho Agent (`DATABASE_URL`), `BACKEND_URL=http://api:8080/api/v1`, `AGENT_TOKEN_SECRET` (khớp Backend) và model provider keys. Compose khai báo `required: false` để rollout Backend/Web không bị chặn khi chưa cấu hình Agent, nhưng chat thật cần đủ biến này. |
| `IMAGE_TAG`, `AGENT_TAG`, `WEB_TAG` | GHCR image tags đã xác minh cho cùng release. Pin trong `.env` để giữ giá trị ổn định khi thao tác thủ công bằng shell. Workflow chỉ `export` tag của service mình cập nhật. |
| `DEPLOY_HOST`, `DEPLOY_USER`, `DEPLOY_SSH_KEY` | GitHub Environment Secrets của từng repo (`staging`, riêng Backend có thêm `production`). Host cần Docker Compose v2, `flock` và quyền pull GHCR. |
| DNS and callbacks | Bản ghi DNS trỏ `DOMAIN` về EC2 App Server để Caddy cấp TLS. Đồng bộ public origin, Google OAuth callback (nếu bật), VNPay IPN/return và `WEB_BASE_URL` trong email. |

Cấp quyền DDL cho role chạy Flyway và tạo role/owner riêng cho schema `agent`, kiểm tra ACL thực tế trên Amazon RDS. Lưu toàn bộ secret ở kênh vận hành môi trường, không commit vào Git. Tham chiếu biến chi tiết: [Backend environment](../DEPLOYMENT.md#environment-configuration) · [Agent environment](https://github.com/TNTD-dev/vingo-agent/blob/develop/docs/DEPLOYMENT.md#environment-configuration) · [Web environment](https://github.com/TNTD-dev/vingo-web/blob/develop/docs/DEPLOYMENT.md#environment-configuration)

## Deployment Order

```mermaid
---
config:
  flowchart:
    rankSpacing: 27
    nodeSpacing: 24
    padding: 10
    wrappingWidth: 200
---
flowchart TB
    Inputs["Approved commits and compatible image tags"] --> Host["Prepare EC2 host, env files and Amazon RDS"]
    Host --> Api["Start Backend API and apply Flyway"]
    Api --> Ready{"API readiness passes?"}
    Ready -->|"Yes"| Worker["Start Backend Worker"]
    Worker --> Migration["Apply Agent Alembic migration"]
    Migration --> Agent["Start Agent and verify container health"]
    Agent --> Web["Start Web and edge Caddy"]
    Web --> Smoke["Verify hosted SPA and authenticated cross-service flows"]
    Ready -->|"No"| Stop["Inspect configuration and migration logs"]
```

Sơ đồ mô tả lần khởi tạo toàn stack. Kiểm tra readiness trực tiếp ở API khi Caddy chưa chạy. Trên môi trường đã khởi tạo, workflow của từng repo chỉ cập nhật service tương ứng.

### Initial Bring-up

Repo chưa có workflow bootstrap toàn stack. Sau khi chuẩn bị EC2 App Server (`~/vingo/compose.yaml`, `Caddyfile`, `.env`, `.env.agent`), image tag và Amazon RDS PostgreSQL 18, khởi tạo theo đúng thứ tự:

```bash
cd ~/vingo
docker compose config --quiet
docker compose pull
docker compose up -d --wait redis api
docker compose up -d worker
docker compose run --rm -T --no-deps agent alembic upgrade head </dev/null
docker compose up -d --wait agent web caddy
```

API chạy Flyway trước khi worker cần schema. Agent chạy Alembic trước khi nhận chat. Revision `0001` của Agent tạo schema `agent`, nên lần chạy đầu cần cấp tạm quyền `CREATE` trên database cho role migrate rồi thu hồi ngay sau khi hoàn tất. Với DB đã có dữ liệu, kiểm tra điều kiện migration tại [Migration Decision Matrix](../appendix/DATA_CONSISTENCY.md#migration-decision-matrix).

### Existing Environment (CI/CD Rollout)

Mỗi repo có workflow `.github/workflows/deploy.yml` độc lập. Tất cả bước SSH rollout đều khóa bằng `flock -w 300 ~/vingo/.deploy.lock` để tuần tự hóa thao tác Compose trên EC2, và chỉ recreate đúng service của repo mình.

| Repo | Trigger & Environment | Build runner | GHCR Tags | Rollout on EC2 (`~/vingo`) | Health verification |
| --- | --- | --- | --- | --- | --- |
| `vingo-backend` | Push `main` (`staging`); tag `release-v*` (`production`) | `self-hosted` (AWS EC2) | `<sha12>`, `:staging` / `:production` | `pull api worker` → `up -d api worker` (`IMAGE_TAG`) | Poll `https://$DOMAIN/actuator/health` (tối đa 3 phút) |
| `vingo-agent` | Push `main` / manual (`staging`) | `ubuntu-latest` | `<sha12>`, `:staging` | `pull agent` → one-off `alembic upgrade head` → `up -d --no-deps agent` (`AGENT_TAG`) | Poll Docker healthcheck `/health` (tối đa 60 giây) |
| `vingo-web` | Push `main` / manual (`staging`) | `ubuntu-latest` | `<sha12>`, `:staging` | `pull web` → `up -d --no-deps web` (`WEB_TAG`) | Poll `https://$DOMAIN/` kiểm tra `id="root"` (tối đa 60 giây) |

**Quy tắc rollout nhiều repo:**
- File lock chỉ chống đụng độ Compose, không gom các service thành một atomic release.
- Với thay đổi đi qua nhiều repo, rollout **Backend tương thích ngược trước**, tiếp theo là **Agent**, cuối cùng là **Web**, và chạy kiểm tra giữa các bước. Nếu contract có breaking change, phải có kế hoạch cutover trước khi rollout.
- Luôn kiểm tra lại tag/digest thực tế trên server sau khi workflow xanh, vì cả ba workflow đều bỏ qua bước SSH (và vẫn trả exit `0`) nếu `DEPLOY_HOST` của environment chưa được cấu hình.

## End-to-end Verification

### Deployed Configuration Checks

Tại thư mục `~/vingo` trên EC2 App Server, xác minh các container và image đang chạy trước khi đối chiếu OpenAPI hoặc thực hiện smoke test:

```bash
docker compose config --quiet
docker compose ps
docker inspect -f '{{.Name}} {{.Config.Image}} {{.Image}}' $(docker compose ps -q api worker agent web)
```

`.Config.Image` cho biết tag/reference khi tạo container, `.Image` cho biết local image ID (có thể đối chiếu với digest đã build trên GHCR). Giá trị mặc định trong `compose.yaml` là `latest` cho Backend và `staging` cho Web/Agent, trong khi workflow Backend publish alias `staging`/`production` và tag theo SHA — vì vậy cần truyền hoặc pin `IMAGE_TAG` rõ ràng khi chạy lệnh thủ công.

### Smoke Verification

Health check trong CI hiện mới xác nhận tiến trình hoặc HTML trang chủ, chưa kiểm tra nghiệp vụ hay tình trạng job của `worker`. Thực hiện các bước ghi dữ liệu dưới đây bằng account, dữ liệu và gateway sandbox đã cấp, sau đó ghi lại image tag/digest từng service và phiên bản schema vào hồ sơ release:

| Check | Pass condition |
| --- | --- |
| Ingress and assets | HTTPS tải home, route SPA sâu (`/events`, ...), static asset, Swagger (`/swagger-ui/index.html`), readiness và catalog. |
| Session and roles | Buyer/Admin đăng nhập qua HTTPS, gọi `/me` thành công, Buyer bị chặn ở Admin API; logout thu hồi phiên, request chat hết phiên bị từ chối. |
| Buyer and Copilot | Buyer gửi chat nhận `turn.completed`, xác nhận proposal giữ chỗ. Admin gửi form nháp, nhận và xác nhận action phù hợp. Kiểm tra nội dung block, role và trạng thái do Backend trả về. |
| Booking and concurrency | Hai phiên chọn cùng một ghế, chỉ một phiên giữ thành công. Kiểm tra vé đứng, hết hạn giữ chỗ và job nhả tồn kho của `worker`. |
| Payment, ticket and email | VNPay sandbox thanh toán thành công và Backend chốt `PAID` qua IPN hoặc `querydr`, sinh vé, gửi email và mã QR chỉ check-in thành công một lần. Mở lại trang return hoặc retry và đối chiếu kết quả. |
| Reconnect and failure | Nối lại business SSE (`/api/v1/me/stream`), đọc lại đơn hoặc hội thoại cuối. Kiểm tra log/trace của Backend và Agent khi lỗi integration hoặc fallback model. |

## Local Integration

Đặt ba checkout (`vingo-backend`, `vingo-agent`, `vingo-web`) cạnh nhau. Khởi động PostgreSQL 18, Redis 7 và Backend theo [Backend Quickstart](../../README.md#getting-started). Tại thư mục Backend, mở `psql` trên PostgreSQL local:

```bash
docker compose -f deploy/compose.dev.yaml exec postgres psql -U vingo -d vingo
```

Trong `psql` (chạy một lần trên DB dev mới, đặt mật khẩu qua prompt và cập nhật `DATABASE_URL` của Agent tương ứng; có thể tham khảo thêm `vingo-agent/scripts/local_agent_role.sql`):

```sql
CREATE ROLE vingo_agent LOGIN NOSUPERUSER NOCREATEDB NOCREATEROLE NOINHERIT;
\password vingo_agent
REVOKE ALL ON SCHEMA public FROM vingo_agent;
CREATE SCHEMA agent AUTHORIZATION vingo_agent;
GRANT CREATE ON DATABASE vingo TO vingo_agent;
```

Cấu hình và khởi chạy các service còn lại:
1. Đặt cùng một giá trị `AGENT_TOKEN_SECRET` (tối thiểu 32 byte) cho `vingo-backend/.env.local` và `vingo-agent/.env`. Backend local mặc định gọi `http://127.0.0.1:8090`, Agent gọi `http://localhost:8080/api/v1`.
2. Chạy Alembic migration và khởi động Agent theo [Agent README](https://github.com/TNTD-dev/vingo-agent/blob/develop/README.md#getting-started).
3. Ngay sau lần migrate đầu (kể cả khi gặp lỗi), dùng tài khoản quản trị DB thu hồi quyền tạm bằng `REVOKE CREATE ON DATABASE vingo FROM vingo_agent;`. Chỉ cấp lại tạm thời nếu cần chạy lại revision `0001`.
4. Chạy `npm ci` và `npm run dev` trong `vingo-web`, mở `http://localhost:3000` đúng origin mặc định. Chỉ nạp fixture trên DB/Redis local có thể bỏ; luồng email, LLM và VNPay thật cần cấu hình test tương ứng.

## Backup and Recovery

Amazon RDS PostgreSQL 18 là thành phần stateful cần sao lưu cho cả hai schema (`public` và `agent`). Lưu kèm cấu hình DB role/ACL, image tag đang chạy, `compose.yaml`, `Caddyfile` và nguồn backup toàn bộ secret (đặc biệt `QR_SECRET`, `AGENT_TOKEN_SECRET`, khóa VNPay và mail).

Repo hiện chưa định nghĩa lịch snapshot tự động, chỉ số RPO/RTO, quy trình PITR hay báo cáo restore drill. Sau khi khôi phục DB, cần đối chiếu lại giao dịch VNPay, đơn hàng, vé, outbox email và các Agent execution chưa chốt trước khi mở lại luồng ghi. Redis chỉ lưu cache và rate limit nên được tái tạo tự động khi khởi động lại Compose.

## Rollback & Production Readiness

- **Rollback:** Chưa có cơ chế rollback tự động trong workflow. Khi cần hạ phiên bản, pin lại `IMAGE_TAG` / `AGENT_TAG` / `WEB_TAG` đã xác minh tương thích với schema Backend, schema Agent và contract API hiện tại rồi chạy lại lệnh Compose tương ứng. Cả Flyway lẫn Alembic không đảm bảo downgrade an toàn khi đã đổi schema không tương thích — trường hợp đó cần quy trình restore/cutover riêng kèm đối soát dữ liệu phát sinh.
- **Production readiness:** Hiện mới có workflow `vingo-backend` khai báo trigger `release-v*` cho environment `production`; `vingo-agent` và `vingo-web` mới khai báo `staging`. Các hạng mục chưa hoàn tất cho production gồm: workflow production đồng bộ cho cả ba repo, smoke test staging có xác thực đầy đủ, diễn tập khôi phục Amazon RDS, và cân nhắc triển khai production tại region gần người dùng Việt Nam hơn (như `ap-southeast-1 · Singapore`) thay cho staging hiện tại ở `ap-southeast-2 · Sydney`.
