# AGENTS.md · vingo-backend

## Repository Scope

Backend quản lý dữ liệu nghiệp vụ của Vingo. Profile `api` phục vụ REST, SSE và chat proxy. Profile `worker` chạy job nền. PostgreSQL quyết định trạng thái ghế, đơn, thanh toán và vé. Redis phục vụ cache đọc và rate limit.

Đọc [Backend Architecture](docs/ARCHITECTURE.md) trước khi sửa nghiệp vụ. Tra [API Reference](docs/appendix/API_REFERENCE.md) để nắm hợp đồng, [Data Consistency](docs/appendix/DATA_CONSISTENCY.md) để nắm thứ tự khóa và [System Architecture](docs/system/SYSTEM_ARCHITECTURE.md) khi thay đổi liên quan Web hoặc Agent. Khi code và tài liệu mâu thuẫn, nêu rõ chỗ lệch và hỏi trước khi thay đổi hành vi.

## Development Commands

| Task                           | Command                                                          |
| ------------------------------ | ---------------------------------------------------------------- |
| Start local dependencies       | `docker compose -f deploy/compose.dev.yaml up -d --wait`         |
| Run HTTP API                   | `./mvnw spring-boot:run -Dspring-boot.run.profiles=api,local`    |
| Run worker after API migration | `./mvnw spring-boot:run -Dspring-boot.run.profiles=worker,local` |
| Regenerate OpenAPI interfaces  | `./mvnw -q generate-sources`                                     |
| Verify module boundaries       | `./mvnw test -Dtest=ModularityTest`                              |
| Verify build and tests         | `./mvnw verify`                                                  |

Profile `local` có thể bật reset schema trong migration. Dùng profile này với DB dev có thể bỏ. Quy trình khởi động và cấu hình ở [README](README.md#getting-started) và [Deployment](docs/DEPLOYMENT.md).

## Change Workflow

1. Xác định module sở hữu use case, contract chịu ảnh hưởng và transaction boundary. Báo chủ module trước khi sửa module của người khác.
2. Với thay đổi API, sửa `contracts/vingo-openapi.yaml` trước và chạy `generate-sources`. Contract đi qua PR có Đức review. Ghi operation description đủ rõ cho Agent và ví dụ lỗi cho client.
3. Với booking, payment hoặc quy tắc nghiệp vụ có rủi ro cao, viết test mô tả nhánh mới trước khi sửa implementation và đưa test qua review theo quy tắc module.
4. Cập nhật tài liệu tương ứng với hành vi thay đổi. Giữ thay đổi trong phạm vi được yêu cầu.

| Modules                                        | Owner | Review                            |
| ---------------------------------------------- | ----- | --------------------------------- |
| `auth`, `catalog`, `payment`                   | Luân  | Hai người review khi sửa payment. |
| `search`, `chat`                               | Đức   |                                   |
| `booking`, `ticketing`, `adminops`, `realtime` | Danh  | Hai người review khi sửa booking. |
| `notifications`, `reporting`                   | Tiến  |                                   |

## Module and API Boundaries

- Mỗi package con nghiệp vụ của `vingo` là module Spring Modulith. Module khác gọi public API ở package gốc, truyền UUID thay vì entity. `web` và `internal` thuộc module sở hữu. Giữ dependency graph không có vòng. `shared` chứa hạ tầng và không phụ thuộc module nghiệp vụ.
- Controller public triển khai interface sinh trong `vingo.api`. Thêm endpoint qua contract, giữ generated sources dưới `target/generated-sources` và để Maven quản lý file sinh.
- Dùng Bean Validation cho model request và `DomainException` cùng `ErrorCode` cho lỗi nghiệp vụ. `GlobalExceptionHandler` tạo Problem Detail kèm `code`. Dùng exception do contract quy định, ví dụ response riêng của VNPay IPN.
- Giữ tiền là số nguyên VND và thời gian API theo ISO 8601. Với cursor pagination, giữ quan hệ giữa cursor, filter và sort theo từng operation.

## Data and Concurrency

- Booking, payment, ticketing và realtime dùng `JdbcClient`. Với module CRUD có JPA, dùng API phù hợp và giữ một chiến lược truy cập cho cùng bảng trong một use case.
- Đặt transaction tại service/use case. Giữ các mutation liên quan trong cùng transaction khi cần tính nguyên tử. Repository tham gia transaction do service sở hữu. Hoàn tất hoặc nhả lock trước khi gọi VNPay, email, Agent hoặc hệ thống ngoài.
- Dùng `uuidv7()` cho khóa chính do PostgreSQL sinh và `Clock` có thể inject cho thời gian nghiệp vụ Java. Lưu timestamp có timezone.
- Thay đổi schema qua Flyway revision mới theo mẫu `V<yyyyMMdd_HHmm>__<module>_<change>.sql`. Giữ checksum của migration đã merge. Thêm unique, CHECK hoặc partial index cho invariant cần DB bảo vệ. Kiểm tra dữ liệu nền và khả năng chạy migration đồng thời với bản ứng dụng đang hoạt động.

## Business Invariants

- **Hold.** Đọc availability là một snapshot. Giữ ghế bằng cập nhật có điều kiện trên PostgreSQL, cho phép ghế `AVAILABLE` hoặc hold đã hết hạn theo rule trong query. Thiếu một ghế thì rollback cả lần hold. Với vé đứng, cập nhật tồn kho chỉ khi sức chứa còn đủ. Order `PENDING` và inventory commit cùng nhau. Giữ giới hạn một order `PENDING` theo user/suất và deadline của hệ thống.
- **Payment.** Xác minh IPN, khóa order và so amount của gateway với total trên Backend. Finalize qua luồng IPN hoặc `querydr`. Handler return có thể kích hoạt `querydr` khi đủ điều kiện, còn UI chỉ hiển thị kết quả đọc từ Backend. Callback lặp giữ semantics idempotent. Đưa sai amount, tiền về muộn hoặc mâu thuẫn inventory vào nhánh review theo policy.
- **Ticketing.** Giữ mutation chốt đơn, giữ/chốt inventory và phát vé trong transaction tương ứng. Giữ kiểm tra ownership, vé hợp lệ và chống scan lặp tại Backend. Refund và đổi ghế nằm ngoài phạm vi nghiệp vụ hiện tại.
- **Showtime.** Tính trạng thái đọc từ vòng đời event, cờ hủy và các mốc bán/diễn. `showtime` không lưu cột `status`.
- **Jobs.** Giữ policy idempotent, khóa và batch của từng job. Worker dùng ShedLock và các query khóa/claim phù hợp. Tra [Background Jobs](docs/ARCHITECTURE.md#background-jobs) trước khi đổi nhịp chạy hoặc thứ tự khóa.
- **Idempotency.** Hold, create payment và resolve review yêu cầu `Idempotency-Key`. Giữ replay cho cùng payload và báo conflict khi cùng key khác payload.

## Security and Observability

- Khai báo route public, authenticated hoặc `ADMIN` theo contract. Kiểm role, ownership và session ở Backend. Lấy principal qua `CurrentUser`. Giữ kiểm Origin cho cookie write và giới hạn riêng cho Agent token.
- Dùng email đã xác minh để cấp phiên nghiệp vụ. Số điện thoại là thông tin liên hệ và có thể trùng giữa tài khoản. Giữ HttpOnly, SameSite và Secure theo môi trường. Lưu hash phiên, OTP và mật khẩu theo cơ chế hiện có. Rotation giữ nguyên `expires_at`. Dùng `last_seen_at` cho thông tin thiết bị.
- Đọc secret từ cấu hình môi trường. Giữ password, token, OTP, contact nhạy cảm và gateway secret ngoài log và commit.
- Giữ structured logging, `request_id` và ID nghiệp vụ phù hợp ở event quan trọng. Để lỗi bất ngờ đi qua cơ chế báo lỗi hiện có. Tránh log request body.

## Style and Verification

- Dùng constructor injection, field `final` và `record` cho DTO/kết quả phù hợp. Dùng `Optional` hoặc exception cho trường hợp không có kết quả theo API của service. Tên code tiếng Anh. Giữ dependency hiện có, hỏi trước khi thêm thư viện.
- Integration test dùng PostgreSQL 18 qua Testcontainers. Với endpoint thay đổi, bao phủ nhánh thành công và lỗi đã công bố. Booking cần test tranh chấp 50 luồng cùng giữ một ghế với đúng một lần thành công. Payment cần kiểm chữ ký sai, callback trùng, sai amount, tiền về sau hạn và race với job expire.
- Chạy `./mvnw verify` trước khi báo hoàn tất, gồm kiểm tra Spring Modulith. Giữ các test đang có. Với thay đổi API cần release, kiểm smoke trên staging theo [System Deployment](docs/system/SYSTEM_DEPLOYMENT.md#end-to-end-verification).
- Bỏ các dòng attribution `Co-Authored-By` và `Generated with Codex` khỏi commit và PR description.
