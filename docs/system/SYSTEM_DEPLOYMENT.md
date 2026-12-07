# System Deployment

## Environment Topology

Stack staging dùng Docker Compose và Caddy trên một VM, PostgreSQL managed bên ngoài. Outer Caddy là public ingress cho Web, REST, business SSE, chat SSE, Swagger và health của Backend. Agent, Redis, API replica và static Web nghe trong mạng Compose. Worker không mở HTTP. Compose, Caddyfile và cấu hình được đặt trên host trước khi các workflow SSH vào `~/vingo`.

## Shared Configuration

| File or setting | Value and ownership |
| --- | --- |
| `~/vingo/compose.yaml`, `~/vingo/Caddyfile` | Lấy từ `vingo-backend/deploy/`. Workflow image hiện không upload hai file này. |
| `~/vingo/.env` | `DOMAIN`, Backend DB, Redis, cookie Origin, VNPay, mail, QR, `AGENT_URL=http://agent:8090` và shared secret. |
| `~/vingo/.env.agent` | Agent DB, `BACKEND_URL=http://api:8080/api/v1`, shared secret và model keys. Compose khai báo file là optional để các rollout khác vẫn chạy, chat thật cần thông tin kết nối. |
| `IMAGE_TAG`, `AGENT_TAG`, `WEB_TAG` | GHCR image tags đã xác minh cho cùng release. Pin trong `.env` để có giá trị ổn định khi thao tác ở shell sau. Workflow chỉ export tag của service mình cập nhật. |
| `DEPLOY_HOST`, `DEPLOY_USER`, `DEPLOY_SSH_KEY` | Cấu hình environment của từng repo. Self-hosted runner cần đường SSH và host cần Compose, `flock`, quyền pull GHCR. |
| DNS and callbacks | DNS/TLS cho `DOMAIN`. Căn chỉnh public origin, Google callback nếu bật, VNPay IPN/return và URL trong email. |

Cấp quyền DDL cho Flyway và owner riêng cho schema Agent, kiểm tra ACL thực tế của role trên DB managed. Lưu cấu hình và secret ở kênh vận hành của môi trường. [Backend environment](../DEPLOYMENT.md#environment-configuration) · [Agent environment](https://github.com/TNTD-dev/vingo-agent/blob/develop/docs/DEPLOYMENT.md#environment-configuration) · [Web environment](https://github.com/TNTD-dev/vingo-web/blob/develop/docs/DEPLOYMENT.md#environment-configuration)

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
    Inputs["Approved commits and compatible image tags"] --> Host["Prepare Compose host, environment and database"]
    Host --> Api["Start Backend API and apply Flyway"]
    Api --> Ready{"API readiness passes?"}
    Ready -->|"Yes"| Worker["Start Backend Worker"]
    Worker --> Migration["Apply Agent Alembic migration"]
    Migration --> Agent["Start Agent and verify container health"]
    Agent --> Web["Start Web and edge Caddy"]
    Web --> Smoke["Verify hosted SPA and authenticated cross-service flows"]
    Ready -->|"No"| Stop["Inspect configuration and migration logs"]
```

Sơ đồ mô tả lần khởi tạo. Kiểm readiness tại API khi Caddy chưa chạy. Deployment workflow của từng repo cập nhật service tương ứng trên stack đã khởi tạo.

### Initial Bring-up

Thứ tự này dùng các thao tác Compose đã có để khởi tạo staging. Repo chưa có workflow bootstrap toàn stack. Trên host đã chuẩn bị file cấu hình, image tag và PostgreSQL:

```bash
cd ~/vingo
docker compose config --quiet
docker compose pull
docker compose up -d --wait redis api
docker compose up -d worker
docker compose run --rm -T --no-deps agent alembic upgrade head </dev/null
docker compose up -d --wait agent web caddy
```

API chạy Flyway trước khi worker cần schema. Agent chạy Alembic trước khi nhận chat. Revision đầu cần role migrate có quyền `CREATE` trên database. Thu hồi quyền tạm sau lần chạy đầu. Với DB có dữ liệu, xem điều kiện migration trong [Migration Decision Matrix](../appendix/DATA_CONSISTENCY.md#migration-decision-matrix).

### Existing Environment

Workflow từng repo build/push GHCR và thay container theo SHA. Cả ba dùng `~/vingo/.deploy.lock` để tuần tự hóa SSH rollout. Lock không ràng buộc các version thành một release. Backend cập nhật API và worker cùng lượt. Agent migrate trước khi thay container. Web thay static image.

Với thay đổi đi qua nhiều repo, áp dụng Backend tương thích ngược trước, sau đó Agent rồi Web, và chạy smoke giữa các bước. Nếu contract không tương thích với phiên bản còn chạy, cần kế hoạch cutover trước rollout. Kiểm tra tag/digest thực tế sau các workflow vì job có thể trả xanh dù bỏ qua SSH khi thiếu `DEPLOY_HOST`.

## Local Integration

Đặt ba checkout cạnh nhau. Chạy PostgreSQL, Redis và Backend theo [Backend Quickstart](../../README.md#getting-started). Tại thư mục Backend, mở `psql` trên PostgreSQL local.

```bash
docker compose -f deploy/compose.dev.yaml exec postgres psql -U vingo -d vingo
```

Trong `psql`, dùng một lần trên DB dev mới. Đặt mật khẩu dev qua prompt và cập nhật `DATABASE_URL` của Agent tương ứng.

```sql
CREATE ROLE vingo_agent LOGIN;
\password vingo_agent
CREATE SCHEMA agent AUTHORIZATION vingo_agent;
GRANT CREATE ON DATABASE vingo TO vingo_agent;
```

Đặt cùng một `AGENT_TOKEN_SECRET` cho `vingo-backend/.env.local` và `vingo-agent/.env`. Backend local mặc định gọi `http://127.0.0.1:8090`, Agent gọi `http://localhost:8080/api/v1`. Chạy migration và khởi động Agent theo [Agent README](https://github.com/TNTD-dev/vingo-agent/blob/develop/README.md#getting-started). Sau lần migrate đầu, dùng tài khoản quản trị DB thu hồi quyền đã cấp tạm bằng `REVOKE CREATE ON DATABASE vingo FROM vingo_agent;`, kể cả khi lần chạy migration gặp lỗi. Nếu cần chạy lại revision đầu, cấp lại quyền cho lần thử tiếp theo. Chạy `npm ci` và `npm run dev` trong Web. Mở `http://localhost:3000` đúng origin mặc định. Chỉ nạp fixture trên DB/Redis local có thể bỏ. Luồng email, model và thanh toán thật cần cấu hình test tương ứng.

### Deployed Configuration Checks

Tại thư mục Compose của môi trường, xem các service và image đang chạy trước khi đối chiếu OpenAPI/flow.

```bash
docker compose config --quiet
docker compose ps
docker inspect -f '{{.Name}} {{.Config.Image}} {{.Image}}' $(docker compose ps -q api worker agent web)
```

`.Config.Image` cho biết reference được dùng khi tạo container, `.Image` cho biết local image ID. So sánh với tag đã build/pull và digest đã xác nhận nếu cần xác minh provenance qua GHCR. Caddy và Compose đọc cấu hình trên host. Workflow từng repo không đồng bộ các file này tự động. Giá trị mặc định Compose là `latest` cho Backend, `staging` cho Web/Agent. Workflow Backend publish alias `staging` hoặc `production` và tag theo SHA, vì vậy cần đặt `IMAGE_TAG` rõ ràng khi thao tác thủ công.

## End-to-end Verification

Chạy các bước ghi dữ liệu bằng account, dữ liệu và gateway sandbox đã cấp. Ghi image tag/digest của từng service và phiên bản schema vào hồ sơ release.

| Check | Pass condition |
| --- | --- |
| Ingress and assets | HTTPS tải home, route SPA sâu, asset, Swagger, readiness và catalog. |
| Session and roles | Buyer/Admin nhận phiên qua HTTPS, gọi `/me` được, Buyer không truy cập Admin API; logout thu hồi phiên, request chat hết phiên bị từ chối. |
| Buyer and Copilot | Buyer gửi chat nhận `turn.completed`, xác nhận proposal giữ chỗ. Admin gửi form nháp, nhận và xác nhận action phù hợp. Kiểm cả nội dung block, role và trạng thái do Backend trả. |
| Booking and concurrency | Hai người chọn cùng ghế, chỉ một người giữ được. Kiểm thêm vé đứng, hết hạn và job nhả chỗ. |
| Payment, ticket and email | VNPay sandbox nhận tiền và Backend đi đến `PAID` qua IPN hoặc `querydr`, hiện vé, email được phát và QR chỉ check-in thành công một lần. Mở lại trang return hoặc retry và đối chiếu kết quả. |
| Reconnect and failure | Nối lại SSE, đọc lại đơn hoặc hội thoại cuối. Kiểm log/trace của Backend và Agent khi lỗi integration hoặc fallback. |

Health workflow hiện chỉ xác nhận tiến trình hoặc HTML.

## Backup and Recovery

PostgreSQL là dữ liệu cần backup cho cả hai schema. Lưu kèm DB role/ACL, image tag hiện hành, cấu hình ingress và nguồn backup secret. Repo chưa cung cấp lịch backup, RPO/RTO, quy trình PITR hay báo cáo restore drill. Sau restore cần đối chiếu giao dịch VNPay, order/ticket/outbox và các Agent execution chưa chốt trước khi nhận ghi mới. Redis được tái tạo theo cấu hình hiện tại.

## Rollback & Production Readiness

Rollback toàn hệ thống chưa được tự động hóa. Đối chiếu image cũ với schema Backend, schema Agent và cặp API/consumer trước khi pin lại image. Nếu schema đã thay đổi không tương thích, cần phương án phục hồi riêng có đối soát dữ liệu phát sinh.

Backend workflow có trigger `release-v*` cho environment production. Web và Agent chỉ khai báo staging. Chưa xác minh smoke test staging có xác thực, rollout production cả ba service và diễn tập khôi phục PostgreSQL.
