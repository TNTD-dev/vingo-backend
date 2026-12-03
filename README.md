![Vingo Backend](docs/assets/readme-banner.svg)

# Vingo Backend

Backend của **Vingo**, nền tảng đặt vé sự kiện qua web và hội thoại. Repo này sở hữu dữ liệu nghiệp vụ từ lúc mở bán đến lúc soát vé. Cùng một JAR chạy profile `api` để phục vụ HTTP và profile `worker` để xử lý tác vụ nền.

[Quickstart](#getting-started) · [Local Configuration](#local-configuration) · [API Reference](docs/appendix/API_REFERENCE.md) · [Architecture](docs/ARCHITECTURE.md) · [Deployment](docs/DEPLOYMENT.md)

## Product Capabilities

| Area              | Capabilities                                                                                                                |
| ----------------- | --------------------------------------------------------------------------------------------------------------------------- |
| Identity          | Đăng ký, xác minh email qua OTP, đăng nhập, quản lý phiên và phân quyền Buyer/Admin. Hỗ trợ Google OAuth khi được cấu hình. |
| Discovery         | Tìm sự kiện, xem suất diễn, availability, sơ đồ ghế và gợi ý ghế.                                                           |
| Booking & payment | Giữ ghế hoặc vé đứng, tạo payment intent VNPay, tiếp nhận IPN, đối soát và đưa đơn bất thường vào review.                   |
| Ticketing         | Phát hành vé QR, gửi email, gửi lại vé và soát vé theo suất.                                                                |
| Admin             | Quản lý sân, nhập sơ đồ SVG, cấu hình sự kiện/suất/giá, vận hành đơn, theo dõi báo cáo và audit.                            |
| Chat & realtime   | Proxy Buyer Chat và Admin Copilot. Phát sự kiện nghiệp vụ theo user để Web làm mới đơn và vé.                               |

## Architecture at a Glance

```mermaid
flowchart LR
    W["Vingo Web"] -->|"REST and SSE"| A["Backend API"]
    A <-->|"Internal chat and tools"| G["Vingo Agent"]
    A --> P[("PostgreSQL")]
    K["Backend Worker"] --> P
    A --> R[("Redis")]
```

**PostgreSQL** là nguồn dữ liệu cho ghế, đơn, thanh toán và vé. **Redis** phục vụ cache đọc và rate limit. **Worker** xử lý hết hạn hold, đối soát VNPay, gửi outbox và dọn dữ liệu realtime. Sơ đồ module và thứ tự khóa nằm trong [Backend Architecture](docs/ARCHITECTURE.md) và [Data Consistency](docs/appendix/DATA_CONSISTENCY.md).

| Layer        | Technology                                            |
| ------------ | ----------------------------------------------------- |
| Runtime      | Java 25, Spring Boot 4.1, Spring MVC, virtual threads |
| Application  | Spring Modulith, Spring Security, OpenAPI Generator   |
| Storage      | PostgreSQL 18, Flyway, Redis 7                        |
| Build & test | Maven Wrapper, JUnit 5, Testcontainers                |

## Getting Started

Cần **JDK 25**, Docker có Compose v2, và các cổng `5432`, `6379`, `8080` còn trống. Chạy lệnh tại thư mục gốc của `vingo-backend`.

### 1. Start Dependencies and API

Dành một PostgreSQL dev có thể bỏ cho profile `local`. Profile này cho phép migration nền cũ reset schema nghiệp vụ khi nâng baseline.

```bash
cp -n deploy/.env.example .env.local
docker compose -f deploy/compose.dev.yaml up -d --wait
./mvnw spring-boot:run -Dspring-boot.run.profiles=api,local
```

Compose dev khởi động PostgreSQL và Redis. API chạy Flyway khi khởi động.

### 2. Verify and Start the Worker

Tại terminal khác, đợi readiness thành công rồi khởi động worker.

```bash
curl -fsS http://localhost:8080/actuator/health/readiness
curl -fsS 'http://localhost:8080/api/v1/events?limit=1'
./mvnw spring-boot:run -Dspring-boot.run.profiles=worker,local
```

Mở [Swagger UI](http://localhost:8080/swagger-ui.html) để xem contract trên máy dev. Catalog mới có thể rỗng. `scripts/seed-local.sh` nạp dữ liệu mẫu sau migration, đồng thời xóa dữ liệu nghiệp vụ mẫu hiện có và flush Redis. Chỉ dùng với DB và Redis dev có thể bỏ.

### 3. Run the Full Stack

Web chạy tại `http://localhost:3000`. Agent local chạy tại `http://127.0.0.1:8090`. Chuẩn bị schema Agent và đồng bộ `AGENT_TOKEN_SECRET` trước khi gửi chat. Luồng email và VNPay dùng cấu hình test tương ứng. [System Local Integration](docs/system/SYSTEM_DEPLOYMENT.md#local-integration)

## Local Configuration

Profile `local` đọc `.env.local` tại thư mục gốc. API và worker đọc cấu hình từ cùng repo.

| Setting                            | What to Configure                                                                      |
| ---------------------------------- | -------------------------------------------------------------------------------------- |
| `DB_URL`, `DB_USER`, `DB_PASSWORD` | JDBC PostgreSQL. Mặc định local dùng DB `vingo` tại `localhost:5432`.                  |
| `REDIS_URL`                        | Mặc định `redis://localhost:6379`.                                                     |
| `AUTH_FRONTEND_RETURN_URL`         | URL callback Web. Origin của URL này được dùng khi kiểm request ghi bằng cookie.       |
| `AGENT_URL`, `AGENT_TOKEN_SECRET`  | URL Agent và secret ký token dùng chung, ít nhất 32 byte UTF-8.                        |
| `VNPAY_*`, `MAIL_*`, `QR_SECRET`   | Cấu hình các luồng payment, email và QR cần kiểm. API và worker dùng cùng `QR_SECRET`. |

Xem biến môi trường, profile và cấu hình deploy đầy đủ tại [Backend Deployment](docs/DEPLOYMENT.md#environment-configuration).

## API Entry Points

Base path là `/api/v1`. Các ví dụ dưới đây ghi path tương đối với base path.

| Surface            | Entry Points                                                              | Session                           |
| ------------------ | ------------------------------------------------------------------------- | --------------------------------- |
| Catalog            | `GET /events`, `GET /showtimes/{showtime_id}/availability`                | Public                            |
| Account            | `POST /auth/login`, `GET /me`                                             | Login public, profile cần phiên   |
| Commerce           | `POST /showtimes/{showtime_id}/holds`, `POST /orders/{order_id}/payments` | Phiên và ownership theo operation |
| Payment callback   | `GET /payments/vnpay/ipn`, `GET /payments/vnpay/return`                   | Gateway callback                  |
| Admin and check-in | `/admin/**`, `POST /checkins`                                             | `ADMIN`                           |
| Chat and realtime  | `/chat/conversations`, `GET /me/stream`                                   | Phiên hợp lệ                      |

Hold, create payment và resolve review yêu cầu `Idempotency-Key`. Tra mọi method, body, response, lỗi và header trong [API Reference](docs/appendix/API_REFERENCE.md) và [API Schemas](docs/appendix/API_SCHEMAS.md).

## Project Structure

| Path                            | Responsibility                                           |
| ------------------------------- | -------------------------------------------------------- |
| `contracts/`                    | OpenAPI nguồn. Maven sinh interface và model Java.       |
| `src/main/java/vingo/`          | Module nghiệp vụ, HTTP adapter, repository và job nền.   |
| `src/main/resources/`           | Spring profiles và Flyway migrations.                    |
| `src/test/`                     | Unit, integration, concurrency và kiểm ranh giới module. |
| `deploy/`, `.github/workflows/` | Docker Compose, Caddy và CI/CD.                          |
| `docs/`                         | Tài liệu Backend và tài liệu cấp hệ thống.               |

## Running Tests

```bash
./mvnw verify
```

| Task                          | Command                                 |
| ----------------------------- | --------------------------------------- |
| Check module boundaries       | `./mvnw test -Dtest=ModularityTest`     |
| Regenerate OpenAPI interfaces | `./mvnw -q generate-sources`            |
| Build a local image           | `docker build -t vingo-backend:local .` |

Integration dùng PostgreSQL qua Testcontainers và cần Docker. Benchmark polling là opt-in với `vingo.benchmark.polling`.

## Troubleshooting

| Symptom                          | First Check                                                       |
| -------------------------------- | ----------------------------------------------------------------- |
| API không sẵn sàng               | Kiểm cổng local, PostgreSQL và lỗi Flyway trong log API.          |
| API chạy còn worker lỗi schema   | Đợi Flyway của API hoàn tất trước khi bật worker.                 |
| Web trả `401` hoặc `403` khi ghi | Kiểm phiên, quyền và origin Web trong `AUTH_FRONTEND_RETURN_URL`. |
| Chat trả `503`                   | Kiểm Agent đang nghe tại `AGENT_URL`, shared secret và log Agent. |

## Documentation

| Need                              | Start Here                                                                                                           |
| --------------------------------- | -------------------------------------------------------------------------------------------------------------------- |
| Module, booking, payment và quyền | [Backend Architecture](docs/ARCHITECTURE.md)                                                                         |
| Toàn hệ thống và luồng nhiều repo | [System Architecture](docs/system/SYSTEM_ARCHITECTURE.md) · [Critical Flows](docs/system/appendix/CRITICAL_FLOWS.md) |
| Deploy, migration và vận hành     | [Backend Deployment](docs/DEPLOYMENT.md) · [System Deployment](docs/system/SYSTEM_DEPLOYMENT.md)                     |
| Quy tắc khi sửa repo              | [Contributor Rules](AGENTS.md)                                                                                       |
