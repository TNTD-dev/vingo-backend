# Backend Deployment

## Infrastructure Requirements

Java 25 để build, PostgreSQL 18 có `uuidv7()`, Redis 7 và một Docker host có Compose v2. Cấu hình chia sẻ đặt API, worker và Redis trên mạng Compose, dùng PostgreSQL managed ngoài Compose. Caddy public dùng cổng 80/443. Xem [System Deployment](system/SYSTEM_DEPLOYMENT.md) để biết file trên host, DNS, secrets SSH và thứ tự chạy cả stack.

## Environment Configuration

Đọc `application.yml`, `application-local.yml` và `deploy/.env.example` cùng nhau. File mẫu chỉ có một phần các biến nhóm dưới đây.

| Configuration | Usage |
| --- | --- |
| `DB_URL`, `DB_USER`, `DB_PASSWORD` | JDBC PostgreSQL cho API và worker. API cần quyền Flyway DDL. |
| `REDIS_URL` | API có mặc định Compose `redis://redis:6379`. Đặt địa chỉ nội bộ phù hợp trong `.env` để worker đọc cùng cấu hình. |
| `SPRING_PROFILES_ACTIVE`, `QR_SECRET` | Compose đặt profile cho từng service. API và worker phải dùng cùng secret ký QR. |
| `AUTH_FRONTEND_RETURN_URL`, `AUTH_SECURE_COOKIES`, `AUTH_SESSION_TTL`, `AUTH_STREAM_MAX` | Frontend callback và origin, chính sách cookie và thời hạn. Local dùng HTTP, staging/production dùng HTTPS và cookie Secure. |
| `GOOGLE_LOGIN_ENABLED`, `GOOGLE_CLIENT_ID`, `GOOGLE_CLIENT_SECRET`, `GOOGLE_REDIRECT_URI` | Bật Google OAuth2 và khai báo callback API đúng host. |
| `VNPAY_TMN_CODE`, `VNPAY_HASH_SECRET`, `VNPAY_PAY_URL`, `VNPAY_API_URL`, `VNPAY_RETURN_URL`, `VNPAY_FRONTEND_RETURN_URL` | Cùng môi trường VNPay. IPN gọi `/api/v1/payments/vnpay/ipn`, callback trình duyệt qua `/api/v1/payments/vnpay/return` rồi về Web. |
| `MAIL_API_KEY`, `MAIL_FROM`, `MAIL_BASE_URL`, `MAIL_PAYLOAD_KEY`, `WEB_BASE_URL` | Gửi email, tạo liên kết vé và giải mã payload outbox cũ (khi dùng `MAIL_PAYLOAD_KEY`). |
| `GEOAPIFY_API_KEY` | Backend geocoding cho tìm và đọc địa chỉ theo tọa độ sân. Dùng key phía server. |
| `AGENT_URL`, `AGENT_TOKEN_SECRET` | Agent nội bộ và secret HS256 chung với Agent. Secret phải dài ít nhất 32 byte UTF-8. Cả hai tiến trình dùng nguyên giá trị cấu hình. |
| `SENTRY_DSN`, `SENTRY_ENVIRONMENT`, `SENTRY_TRACES_SAMPLE_RATE` | Sentry khi bật. |
| `IMAGE_TAG` | Image dùng chung cho `api` và `worker`. Dùng tag commit đã xác minh. |

## Build & Deployment

```bash
./mvnw verify
docker build -t vingo-backend:local .
```

Dockerfile dùng Maven để sinh code từ OpenAPI và đóng gói JAR, dùng Temurin 25 JRE ở runtime. Test chạy ở bước verify. Workflow build image lên GHCR với tag SHA 12 ký tự. Push `main` dùng staging. Workflow Backend chỉ khai báo trigger push. Git tag `release-v*` chọn environment và alias `production`. Workflow bỏ qua bước SSH nếu `DEPLOY_HOST` trống. `contract-v*` do workflow khác dùng để đóng gói OpenAPI.

Trên host đã có stack, workflow giữ lock chung, pull `api worker`, chạy `docker compose up -d api worker` và đợi health HTTPS. Quy trình này cập nhật hai service cùng lượt. CI chưa kiểm tra riêng worker có chạy job và chưa chứng minh một rollout không gián đoạn.

## Database Migration

Dùng [Migration Decision Matrix](appendix/DATA_CONSISTENCY.md#migration-decision-matrix) để phân biệt DB mới, DB v1 và các baseline v2 có dữ liệu.

API tự chạy Flyway khi khởi động. Worker tắt Flyway và Hibernate kiểm schema. Khi khởi tạo stack mới, đợi API hoàn tất migration trước khi bật worker. Kiểm tra migrations chưa áp dụng trên bản sao DB trước release, giữ nguyên checksum migration đã phát hành.

`V20261119_1400__shared_schema_v2.sql` reset các bảng nghiệp vụ do migration liệt kê và mặc định từ chối khi gặp dữ liệu. Profile `local` bật `allowDestructiveReset`. Khi nâng DB v1 có dữ liệu, cần phương án chuyển dữ liệu đã kiểm chứng hoặc một DB v2 riêng với cutover đã duyệt.

## Post-deployment Verification

```bash
docker compose ps api worker
docker compose logs --tail 100 api worker
curl -fsS "https://$DOMAIN/actuator/health/readiness"
curl -fsS --retry 5 "https://$DOMAIN/api/v1/events?limit=1" >/dev/null
```

Chạy các lệnh trên từ thư mục Compose, với `DOMAIN` đã đặt trong shell. Caddy có health probe riêng cho `/api/*`, nên readiness trực tiếp có thể xanh trước khi catalog qua proxy sẵn sàng. Kiểm tra Swagger tại `/swagger-ui/index.html` và xác nhận image của cả API lẫn worker. Thực hiện smoke có đăng nhập và giao dịch sandbox theo [System Deployment](system/SYSTEM_DEPLOYMENT.md#end-to-end-verification).

## Monitoring & Logging

API/worker ghi structured log ra stdout theo cấu hình chung, có request ID đối với HTTP và định danh nghiệp vụ tại các luồng chính. Health API có readiness và liveness. Readiness không dùng để kết luận Redis khỏe. Sentry chỉ xuất dữ liệu khi có DSN. Compose/Caddy chưa có route metrics public hay collector/dashboard đã cấu hình; kiểm tra riêng lỗi job, độ trễ outbox và số lượng đơn `NEEDS_REVIEW` bằng log và dữ liệu vận hành.

## Backup & Recovery

Backend cần sao lưu PostgreSQL cùng các cấu hình/secret đang dùng, đặc biệt khóa ký QR. Repo chưa có job backup, RPO/RTO, runbook PITR hay bằng chứng restore drill. Xác nhận khả năng snapshot/restore của dịch vụ PostgreSQL và kiểm tra dữ liệu ở môi trường cách ly trước khi mở lại hệ thống. Recovery của DB dùng chung phải tính đến [Agent schema](system/SYSTEM_DEPLOYMENT.md#backup-and-recovery).

## Rollback

Có thể chọn lại image bằng `IMAGE_TAG`, nhưng workflow hiện chưa có rollback tự động. Chỉ hạ phiên bản API và worker khi image cũ tương thích schema hiện tại. Flyway không có bộ down migration đi kèm. Với thay đổi schema không tương thích, cần quy trình restore/cutover đã kiểm chứng và đối soát lại VNPay, đơn, vé, outbox phát sinh sau mốc backup.

## Troubleshooting

| Symptom | Check |
| --- | --- |
| API chưa ready | Log Flyway và Hibernate, phiên bản/quyền DB và `QR_SECRET`. Đối với schema reset, kiểm tra dữ liệu trước khi chạy tiếp. |
| Cookie login bị 401/403 | Origin lấy từ `AUTH_FRONTEND_RETURN_URL`, scheme HTTPS, cookie Secure, thời hạn và phiên đã bị thu hồi hay chưa. |
| Đơn còn chờ sau thanh toán | IPN, chữ ký, `txn_ref`, gateway log, worker đối soát và cờ `NEEDS_REVIEW`. |
| Vé có nhưng email chưa đến | Worker, hàng đợi outbox, cấu hình sender và lỗi Resend. |
| Chat trả lỗi upstream hoặc ngắt SSE | DNS nội bộ, `AGENT_URL`, secret chia sẻ, timeout và log hai service. |
