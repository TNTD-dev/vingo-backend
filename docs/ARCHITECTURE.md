# Backend Architecture

## Contents

- [Runtime and components](#architecture-overview)
- [Transaction model](#transaction-and-concurrency-model)
- [Core flows](#core-business-flows) and [data model](#data-architecture)
- [Interfaces](#api--external-integrations) and [identity](#authentication--authorization)
- [Realtime, notifications and worker](#security--reliability)
- [Change Verification](#change-verification)

## Architecture Overview

Vingo Backend là modular monolith Spring MVC với virtual threads. Một JAR cung cấp profile `api` và `worker`. Các module giao tiếp qua API ở package gốc và dùng chung PostgreSQL. Test Spring Modulith kiểm tra ranh giới module.

### Backend Components (C4 Level 3)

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
    Web["Web or API client"]
    Gateway["VNPay"]
    Agent["Agent Runtime"]
    DB[("PostgreSQL")]
    Redis[("Redis")]

    subgraph API["Backend API"]
        Auth["Spring Security<br/>Session, role and Origin"]
        Chat["Chat proxy"]
        Admin["Admin Ops and Reporting"]
        Catalog["Catalog and Search"]
        subgraph Sales["Sale and issuance"]
            Payment["Payment"]
            Booking["Booking"]
            Ticketing["Ticketing"]
        end
        Events["Realtime<br/>User events"]
        Mail["Notifications<br/>Direct OTP and outbox"]
    end

    Web --> Auth
    Auth --> Chat & Admin & Catalog & Sales
    Chat <-->|"Internal HTTP and SSE"| Agent
    Agent -.->|"Business REST"| Auth
    Gateway -->|"Signed IPN"| Payment
    Payment -->|"Settles order"| Booking
    Payment -->|"Issues after sale"| Ticketing
    Admin -->|"Resolve review"| Booking
    Booking & Ticketing --> Events
    Ticketing --> Mail
    Catalog --> Redis
    Sales & Mail --> DB
    Events -->|"Event log and LISTEN / NOTIFY"| DB
```

Worker dùng cùng code với API theo profile riêng. Các tác vụ nền được mô tả ở [Background Jobs](#background-jobs).

### Process Profiles and Effective Defaults

| Profile or property | Effective behavior |
| --- | --- |
| `api` | Spring MVC/Tomcat trên `PORT`, mặc định `8080`. Virtual threads bật. Chạy Flyway, nhận REST, chat proxy và SSE nghiệp vụ. |
| `worker` | Chạy cùng JAR với `spring.main.web-application-type=none` và `keep-alive=true`. Flyway tắt, Hibernate vẫn kiểm schema, ShedLock bảo vệ job trên PostgreSQL. |
| `local` | Bổ sung cho `api` hoặc `worker`. Nạp `.env.local` nếu có, log console dạng text, DEBUG cho `vingo` và mặc định cookie HTTP không Secure. Bật placeholder `allowDestructiveReset` cho Flyway local. |
| `spring.jpa.hibernate.ddl-auto` | `validate`. Flyway quản lý DDL. `open-in-view=false` giữ truy cập persistence trong tầng use case. |
| `spring.data.redis.timeout` và `connect-timeout` | Cùng mặc định `200ms`. Cache và rate limit có handler riêng khi Redis lỗi. |
| `spring.servlet.multipart` | Giới hạn Spring `20MB` mỗi file và `21MB` mỗi request. Venue import và chat áp giới hạn nghiệp vụ nhỏ hơn. |
| `server.shutdown` | `graceful`. Registry realtime dừng nhận stream mới và đóng emitter/thread gửi khi app shutdown. |
| `Auth and observability` | Cookie Secure mặc định ngoài local. Sentry bật theo DSN, mặc định sampling trace `1.0` và `send-default-pii=false`. Redis health indicator tắt. |

Backend dùng Java 25, Spring Boot 4.1.2 và Spring Modulith 2.1.2 ở baseline này. JDBC phù hợp các đoạn cần chỉ định khóa/thứ tự cập nhật. Một số phần catalog và auth dùng JPA bên cạnh các read model SQL. Cách cấp cấu hình khi chạy xem [Backend Deployment](DEPLOYMENT.md#environment-configuration).

## Components & Responsibilities

| Component | Responsibility |
| --- | --- |
| `auth` | Tài khoản, email OTP, mật khẩu, Google login khi bật, phiên và hồ sơ người mua. |
| `catalog`, `search` | Quản lý sân, SVG, sự kiện, suất và giá. Read model tìm kiếm, seat map, availability và gợi ý ghế. |
| `booking`, `payment` | Giữ và nhả inventory, tính tổng đơn, VNPay, đối soát và chuyển đơn cần kiểm tra. |
| `ticketing`, `notifications` | Phát hành vé QR, check-in, gửi lại vé, email tài khoản và ticket outbox. |
| `adminops`, `reporting` | Xử lý đơn cần review, audit log, dashboard và reporting. |
| `realtime`, `chat` | SSE nghiệp vụ qua PostgreSQL và HTTP proxy đến Agent cho chat. |
| `shared` | Spring Security, lỗi, idempotency, cấu hình và logging. |

### Transaction and Concurrency Model

Xem thứ tự khóa theo từng mutation và constraint bảo vệ dữ liệu ở [Data Consistency Appendix](appendix/DATA_CONSISTENCY.md#lock-acquisition-matrix).

| Boundary | Guarantee and failure behavior |
| --- | --- |
| `BookingService.holdSeats` | Transaction template bọc idempotency, đơn, dòng giá, tồn kho, lịch sử và event. Khóa advisory theo user–suất, khóa đơn cũ, rồi khóa inventory theo thứ tự. Thiếu một dòng có thể giữ làm rollback cả nhóm. |
| `PaymentService.createPayment` | Khóa đơn và kiểm owner. Trong idempotency scope, xác nhận còn hạn và có buyer, rồi tạo hoặc tái dùng payment `OPEN`. Tổng tiền lấy từ đơn đã lưu. Ký URL checkout thực hiện tại Backend. |
| Gateway result | Mọi nhánh ghi dùng thứ tự `ticket_order → payment → inventory`. Payment gateway log, trạng thái đơn, vé, realtime và outbox được commit theo kết quả nghiệp vụ. `querydr` thực hiện ngoài transaction đó. |
| Expiry and cancellation | Dùng khóa hàng đơn để tuần tự hóa với settlement. Expiry chọn batch qua `FOR UPDATE SKIP LOCKED`. Release ghế đứng và ghế ngồi chỉ tác động tồn kho ứng với đơn được xử lý. |
| Check-in | Khóa vé theo ID sau khi kiểm chữ ký QR, rồi kiểm version, suất và trạng thái. Cập nhật vé và ghi kết quả scan trong cùng transaction. |
| Admin review | `Idempotency-Key`, lock đơn và chỉ xử lý `NEEDS_REVIEW`. Nhánh phát vé kiểm buyer, suất còn hợp lệ và lấy lại đủ inventory. Audit đi cùng thao tác quản trị. |
| Network work | Resend, querydr, geocoding và Agent chạy ngoài transaction nghiệp vụ đang giữ khóa. Outbox dùng các transaction ngắn để claim và cập nhật lần giao thư. |

`IdempotencyService` dùng khóa duy nhất `(user_id, endpoint, key)`, TTL 24 giờ và SHA-256 của endpoint cùng JSON đã tuần tự hóa. Endpoint scope của hold gắn với suất, create payment gắn với đơn. Cùng key/body lấy lại response thành công đã lưu. Cùng key khác body, hoặc bản ghi còn hạn thiếu response, trả `409 IDEMPOTENCY_CONFLICT`. Lỗi nghiệp vụ rollback cả key lẫn thay đổi. Đây là idempotency của mutation REST, khác `command_id` của cuộc hội thoại.

## Core Business Flows

Các tình huống nhiều service cùng xử lý được giải thích theo dữ liệu và kết quả cần kiểm ở [Critical Flows Appendix](system/appendix/CRITICAL_FLOWS.md).

### Booking & Inventory

1. `POST /api/v1/showtimes/{showtime_id}/holds` chạy trong một transaction với `Idempotency-Key`. Advisory transaction lock theo user và suất tuần tự hóa chính sách giữ lại. Partial unique index giới hạn một đơn `PENDING` cho mỗi cặp user–suất.
2. Backend kiểm tra cửa sổ bán, giá và giới hạn số vé, tính tổng VND từ dữ liệu DB, rồi tạo đơn và giữ chỗ trong 10 phút. Một đơn hỗ trợ nhiều ghế và nhiều khu đứng trong cùng suất. Câu SQL giữ ghế khóa các hàng hợp lệ theo `seat_id` trước khi `UPDATE … RETURNING`. Ghế `HELD` quá hạn có thể được giữ lại. Khu đứng cập nhật có điều kiện theo sức chứa và được xử lý theo `zone_id` sau ghế.
3. Thiếu ghế hoặc sức chứa làm rollback toàn bộ. Gợi ý ghế được đọc sau rollback. Worker khóa đơn quá hạn với `FOR UPDATE SKIP LOCKED`, giải phóng inventory và ghi trạng thái.

```mermaid
---
config:
  sequence:
    actorMargin: 38
    width: 130
    messageMargin: 30
    wrap: true
---
sequenceDiagram
    autonumber
    participant C as Web or Agent
    participant B as Booking API
    participant D as PostgreSQL
    participant S as Search

    C->>B: POST /showtimes/{id}/holds with Idempotency-Key
    B->>B: Authenticate, validate body and apply request rate limit
    B->>D: Begin and claim idempotency scope
    alt Same key and same request
        D-->>B: Stored response
        B-->>C: 201 with original order
    else Same key and different request
        B-->>C: 409 IDEMPOTENCY_CONFLICT
    else New request
        B->>D: Lock user and showtime scope, then pending order
        B->>D: Check that showtime is on sale
        opt Previous hold has expired
            B->>D: Expire old order and release its inventory
        end
        B->>D: Check selected inventory, prices, quantity and cooldown
        B->>D: Insert PENDING order with 10-minute expiry
        opt Order includes seated tickets
            B->>D: Lock requested seats by seat_id and update eligible rows
            break A requested seat could not be held
                B->>D: Roll back the entire transaction
                B->>S: Find replacement seats after rollback
                B-->>C: 409 SEAT_TAKEN plus suggestions
            end
        end
        opt Order includes standing tickets
            B->>D: Reserve standing stock in zone_id order
            break Standing capacity is insufficient
                B->>D: Roll back the entire transaction
                B-->>C: 409 NOT_ENOUGH_STOCK
            end
        end
        B->>D: Record prices, history, realtime event and response
        B->>D: Commit
        B-->>C: 201 PENDING order with total and expiry
    end
```

### Booking Policies and Failure Cases

| Condition | Effect |
| --- | --- |
| `seat_ids` và `standing` trong cùng request | Cho chọn ghế nhiều khu và vé đứng nhiều khu của cùng suất. Dạng một khu đứng `zone_id` + `quantity` được hỗ trợ khi gửi riêng. |
| Cửa sổ bán và khu bán | Suất phải bán được tại thời điểm xử lý. Ghế/khu hợp lệ phải thuộc suất, có SKU/hạng vé/giá có hiệu lực. Cấu hình bán theo khu ảnh hưởng eligibility. |
| Một đơn chờ trên cùng suất | Nếu đơn cũ còn hạn trả `ORDER_STATE_INVALID`. Nếu đã quá hạn, luồng giữ mới có thể expire và nhả tồn kho cũ trong transaction hiện tại. |
| Hold TTL and cooldown | Mặc định giữ 10 phút. Ba lần nhả do hủy/hết hạn trong một giờ trên cùng user–suất có thể kích hoạt cooldown 10 phút. Controller áp thêm rate limit 10 request/phút theo user. |
| Giá và số lượng | Backend chụp giá vào mỗi dòng đơn và tính tổng VND bằng số nguyên. Lỗi `MAX_TICKETS_EXCEEDED` hoặc inventory thiếu làm rollback cả request. |
| Cache read lag | Availability có thể chậm vài giây so với tồn kho. Phép giữ dùng dữ liệu PostgreSQL và trả conflict ngay cả khi UI vừa thấy còn chỗ. |

### Payment & Ticket Issuance

```mermaid
---
config:
  sequence:
    actorMargin: 38
    width: 130
    messageMargin: 30
    wrap: true
---
sequenceDiagram
    autonumber
    participant W as Web
    participant P as VNPay
    participant B as Payment Service
    participant D as PostgreSQL

    W->>B: POST /orders/{id}/payments with Idempotency-Key
    B->>D: Lock order and verify hold, owner and buyer details
    B->>D: Reuse or insert OPEN payment
    B-->>W: Signed checkout URL
    W->>P: Open hosted checkout

    alt IPN from VNPay
        P->>B: Signed gateway result
        B->>B: Verify HMAC-SHA512
        break Invalid IPN signature
            B-->>P: RspCode 97
        end
    else QueryDR started by return handler or worker
        B->>P: Query payment outside transaction
        P-->>B: Gateway result
    end

    Note over B,D: Apply only a verified IPN or QueryDR result
    B->>D: Begin, lock order, then lock payment
    alt Payment already SUCCEEDED
        Note over B,D: Existing result, no additional write
    else Gateway reports payment failure
        B->>D: Append gateway log, mark payment FAILED and emit event
        Note over B,D: Order is left unchanged
    else Payment requires review
        B->>D: Append gateway log and record NEEDS_REVIEW
        Note over B,D: Late, mismatched, duplicate, suspicious or inventory lost
    else Paid amount and held inventory are valid
        B->>D: Append log, mark payment SUCCEEDED and inventory SOLD
        B->>D: Mark order PAID, issue tickets, enqueue email and record events
    end
    B->>D: Commit
    Note over B,P: IPN returns RspCode 02 for repeat or 00 for accepted result
    W->>B: Read order and payment state from REST
```

- Tạo payment yêu cầu thông tin người mua hợp lệ trên đơn hoặc trong request. Backend có thể dùng lại payment `OPEN` và ký URL từ tổng đơn trong DB.
- IPN kiểm HMAC-SHA512 trước khi xử lý. Giao dịch đã `SUCCEEDED` trả `02` khi nhận lại. Dữ liệu nhận từ VNPay được ghi vào `payment_gateway_log` khi đi qua nhánh áp dụng kết quả mới.
- Backend return chuyển hướng browser. Return có chữ ký hợp lệ với payment `OPEN` có thể khởi chạy `querydr`. Nguồn dùng để cập nhật đơn là IPN hợp lệ hoặc kết quả `querydr` từ VNPay. Worker cũng đối soát các payment đang mở.
- Thanh toán hợp lệ theo tổng đơn và inventory sẽ chốt `PAID`, phát hành vé, ghi realtime và enqueue email trong transaction nghiệp vụ. Sai tiền, thanh toán muộn, thanh toán trùng giữa các intent hoặc mất inventory có thể đưa đơn vào `NEEDS_REVIEW`. Check-in kiểm token QR và ràng buộc chỉ một lượt scan thành công mỗi vé.

### Gateway and Payment State

| Gateway input | Payment and order effect |
| --- | --- |
| IPN chữ ký sai, thiếu dữ liệu hoặc không tìm thấy giao dịch | `RspCode 97` cho chữ ký sai, `99` cho payload không xử lý được hoặc lỗi bất ngờ, `01` khi `txn_ref` không map được đơn. |
| IPN lặp với payment đã `SUCCEEDED` | `RspCode 02`. Bỏ qua cập nhật nghiệp vụ và phát vé. |
| Kết quả thất bại thông thường | Payment `FAILED`, event `payment.failed`. Đơn giữ trạng thái hiện tại để Buyer có thể thử lại nếu còn đủ điều kiện. |
| Kết quả nghi vấn `07` | Gắn review theo trạng thái đơn. Có thể tiếp tục giữ payment `OPEN` nếu không có payment mở khác. |
| Giao dịch thành công nhưng sai tổng tiền, muộn, sau hủy hoặc trùng giữa các payment | Ghi gateway log, cập nhật payment theo kết quả cổng và chuyển đơn sang `NEEDS_REVIEW` khi trạng thái cho phép. |
| `querydr` không tìm thấy | Worker chỉ chuyển payment `OPEN` sang `EXPIRED` nếu đã quá hạn đơn tại thời điểm kiểm tra. |
| Browser return | Backend có thể gọi `querydr` nếu return đã ký và payment còn `OPEN`. Browser nhận redirect với `txn_ref`; Web xác nhận trạng thái bằng REST. |

`txn_ref` được tạo từ mã đơn và số lần thanh toán. Return và worker có thể chạy đồng thời với IPN. `VnpayClient` kiểm chữ ký/`txn_ref` phản hồi QueryDR, dùng connect timeout 3 giây và read timeout 5 giây theo cấu hình khởi tạo mặc định. Cổng sandbox là mặc định trong cấu hình, môi trường triển khai quyết định cổng và merchant thực tế.

### Order Lifecycle

```mermaid
stateDiagram-v2
    direction LR
    [*] --> PENDING: Hold committed
    PENDING --> PAID: Gateway result and stock validated
    PENDING --> CANCELLED: Buyer cancels
    PENDING --> EXPIRED: Hold expires
    PENDING --> NEEDS_REVIEW: Payment exception
    EXPIRED --> NEEDS_REVIEW: Late payment
    CANCELLED --> NEEDS_REVIEW: Payment after cancellation
    PAID --> NEEDS_REVIEW: Duplicate or suspicious payment
    NEEDS_REVIEW --> PAID: Admin issues tickets if eligible
    NEEDS_REVIEW --> REJECTED: Admin rejects order
```

`payment.status` và `ticket_order.status` có vòng đời riêng. Ví dụ payment có thể `SUCCEEDED` trong khi đơn `NEEDS_REVIEW`. Đơn `PENDING` chuyển sang review sẽ nhả tồn kho còn giữ.

### Ticket Check-in

```mermaid
---
config:
  sequence:
    actorMargin: 38
    width: 130
    messageMargin: 30
    wrap: true
---
sequenceDiagram
    autonumber
    actor U as Admin
    participant W as Check-in UI
    participant B as Ticketing API
    participant D as PostgreSQL

    U->>W: Scan QR or enter token
    W->>B: POST /checkins with token, showtime and gate
    B->>B: Require ADMIN and verify QR signature
    opt Signature is valid
        B->>D: Lock ticket by ID and compare QR version
    end
    alt Valid ticket for this showtime and status ISSUED
        B->>D: Set USED and insert ticket_scan OK
        B-->>W: 200 OK with ticket location
    else Rejected scan
        B->>D: Insert ticket_scan with reason
        B-->>W: 409 with CheckinResult
    end
```

Kết quả từ chối gồm `INVALID_QR`, `WRONG_SHOWTIME`, `ALREADY_USED` và `TICKET_VOID`. Một vé chỉ có một bản ghi scan `OK`. QR sinh khi cần ở dạng `VG1.<ticket_id>.<qr_version>.<signature>` với HMAC-SHA256. Cấp lại QR tăng `qr_version`, làm QR cũ mất hiệu lực. Cùng `QR_SECRET` phải được cấp cho API và worker; đổi key làm vô hiệu QR cũ.

### Catalog, Venue Import and Pricing

- **Venue and layout.** `venue_map` lưu SVG nền có version. `seat_map` chứa layout cho sân và nền đã chọn, cùng các `zone` và `seat`. Một `event` gắn với seat map; showtime dùng cùng map theo khóa ngoại ghép. Layout import có thể tạo sân mới hoặc thêm layout vào sân hiện có.
- **Import session.** `POST /api/v1/admin/venue-imports` tạo draft thuộc Admin. Cập nhật nháp, nạp/xóa file và hoàn tất dùng `revision` để phát hiện chỉnh sửa đồng thời. Phiên giữ tối đa một SVG nền, 32 file và 40 MiB. Tổng upload mỗi request giới hạn 10 MiB, mỗi file cũng tối đa 10 MiB. Content được nhận diện và xử lý như dữ liệu SVG không tin cậy, file trùng nội dung được khử theo checksum. Preview cung cấp hệ tọa độ, zone, seat count, gate và lỗi trước khi commit. Khi complete mới tạo bản ghi catalog trong transaction. Hạn phiên dựa trên `updated_at`, 30 ngày với `DRAFT` và 7 ngày với phiên trạng thái khác.
- **SVG structure.** SVG nền dùng marker như `PITCH`, `GATE__`, `AREA__` và `WALKWAY__`. Detail có `ZONE__`, `CONTENT__` và `SEAT__`. Processor xác thực role, mapping khu và hình học rồi tạo đầu ra an toàn cho Web. ID SVG là định danh trình bày; UUID từ Backend được dùng trong API inventory.
- **Publish and visibility.** Publish khóa sự kiện và các suất liên quan, kiểm layout, giá và ít nhất một suất hợp lệ trước khi đặt `PUBLISHED`. Visibility có API riêng. Cancel event/showtime bị chặn khi trạng thái, giao dịch hoặc cửa sổ bán vi phạm điều kiện. Khi hủy một suất của sự kiện đã publish, phải còn suất khác đang hiệu lực. Publish yêu cầu tối thiểu một khu mở bán với giá đầy đủ. `FOOTBALL` chỉ có một suất chưa hủy. Inventory ghế/khu đứng được tạo khi publish.
- **Price and zone sales.** `ticket_type` định nghĩa hạng theo sự kiện. `ticket_type_price` version theo `effective_from`. `event_zone` ánh xạ hạng và bật/tắt bán; `sku` định danh lựa chọn cho ghế hoặc khu đứng. Dòng order giữ snapshot version giá và đơn giá; chỉnh catalog về sau không ghi lại giá của dòng đơn cũ.

#### Venue SVG Input

| Layer | Validation |
| --- | --- |
| Overview | SVG nền phiên bản hiện tại chứa hình nền/cổng/khu vực, có ít nhất một marker `GATE__`. Marker gate có hướng `IN`, `OUT` hoặc `BOTH`. Gate/area có hình học fill trong canvas. |
| Detail | Một hay nhiều SVG khu và ghế. Zone dùng `ZONE__<code>__SEATED` hoặc `ZONE__<code>__STANDING__<capacity>`, ghế dùng `SEAT__<zone>__<row>__<number>`. Marker không nằm trong `defs`/`mask`. |
| Shared coordinates | Nền và detail dùng cùng `viewBox`, gốc `0 0`. File gộp nền/detail bị từ chối ở luồng import hiện tại. Business ID không được trùng giữa các file. |
| Geometry and safety | Parse bằng allowlist SVG và tham chiếu nội bộ; trần 100.000 phần tử. Ghế phải thuộc zone theo geometry thực, với dung sai có giới hạn. Lỗi trả `INVALID_SEAT_LAYOUT` với `issues` để UI chỉ điểm cần sửa. |

### Public Search Read Model

| Concern | Implementation |
| --- | --- |
| Full-text and fuzzy search | PostgreSQL với `unaccent`, `ts_rank` và `pg_trgm / word_similarity`. Query normalize input, có nhánh giảm false match cho cụm quá ngắn. Sort và UUID tie-breaker đi cùng cursor. |
| Public availability | Read model ghép sự kiện, lịch, layout, giá và tồn kho. Phân biệt event public, cửa sổ bán, trạng thái hủy và `sales_enabled`; dữ liệu tồn kho thiếu được xử lý theo hướng không mở bán nhầm. |
| Seatmap | Có JSON để đọc lựa chọn tồn kho và SVG để render. `HELD` đã hết hạn có thể được coi là ghế trống ở read model, còn write được phân xử ở PostgreSQL. |
| Cache | Event/showtime/layout có TTL 10 phút, availability 3 giây. `CatalogChanged` cập nhật thế hệ cache sau commit; key thế hệ cũ tự hết hạn. Khi Redis lỗi, hot path có thể đọc DB. |
| Rate limiting | Search có `SEARCH_RATE_LIMIT_PER_MINUTE` mặc định 120 theo IP. Các luồng nắm giữ chỗ và gửi lại vé có giới hạn riêng theo actor. |

### Admin Operations and Reporting

`adminops` phối hợp Booking/Ticketing cho tra đơn, resolve review, void, cấp lại QR và gửi lại email. Audit ghi actor, tài nguyên, hành động và trước/sau theo luồng; thao tác từ Agent được đánh dấu theo context request. Dashboard và metric dùng PostgreSQL read model, `REPEATABLE_READ` read-only và timeout transaction 8 giây ở service. Doanh số đọc các dòng của đơn `PAID`, occupancy đọc sold/capacity từ inventory, check-in dựa trên trạng thái và lượt scan của vé.

## Data Architecture

| Data | Storage and consistency |
| --- | --- |
| Tài khoản, catalog, giá | PostgreSQL. `event_zone` liên kết khu với `ticket_type`, giá có phiên bản trong `ticket_type_price`. Trạng thái suất tính từ thời gian bán, thời gian kết thúc và trạng thái hủy/nháp. |
| Inventory, order, payment, ticket | `seat_inventory`, `standing_inventory`, `ticket_order`, `order_seat`, `order_standing`, `payment`, `payment_gateway_log` và `ticket`. SQL transaction và constraint bảo vệ số chỗ, vé active theo ghế và scan thành công. |
| Hỗ trợ vận hành | `idempotency_record`, `audit_log`, `notification_outbox`, `realtime_event` và `shedlock`; PostgreSQL lưu các bản ghi dùng chung giữa replica. |
| Cache và rate limiting | Redis phục vụ cache đọc và rate limit. Search dùng TTL 10 phút với dữ liệu catalog tĩnh, 3 giây cho availability. Booking kiểm inventory tại DB. Khi cache lỗi, search đọc PostgreSQL. |

### Catalog and Pricing ERD

Sơ đồ lược bớt cột và khóa ngoại ghép để tập trung vào layout, suất, hạng giá và lựa chọn bán.

```mermaid
erDiagram
    venue ||--o{ venue_map : owns
    venue_map ||--o{ seat_map : contains
    seat_map ||--o{ zone : groups
    zone ||--o{ seat : contains
    seat_map o|--o{ event : configures
    event ||--o{ showtime : schedules
    event ||--o{ event_zone : offers
    zone ||--o{ event_zone : configures
    event ||--o{ ticket_type : defines
    ticket_type o|--o{ event_zone : prices
    ticket_type ||--o{ ticket_type_price : versions
    ticket_type ||--o{ sku : classifies
    seat o|--o{ sku : identifies_seat
    zone o|--o{ sku : identifies_standing_zone

    venue_map {
        uuid id PK
        uuid venue_id FK
        int version
    }
    seat_map {
        uuid id PK
        uuid venue_map_id FK
        uuid venue_id FK
    }
    zone {
        uuid id PK
        uuid seat_map_id FK
        enum kind
        int capacity
    }
    event {
        uuid id PK
        uuid seat_map_id FK
        enum status
    }
    showtime {
        uuid id PK
        uuid event_id FK
        timestamp sale_opens_at
        timestamp sale_closes_at
        timestamp ends_at
        timestamp cancelled_at
    }
    event_zone {
        uuid event_id PK, FK
        uuid zone_id PK, FK
        uuid ticket_type_id FK
        boolean sales_enabled
    }
    ticket_type_price {
        uuid id PK
        uuid ticket_type_id FK
        bigint price
        timestamp effective_from
    }
    sku {
        uuid id PK
        uuid event_id FK
        uuid ticket_type_id FK
        uuid seat_id FK
        uuid zone_id FK
    }
```

Mỗi `sku` tham chiếu đúng một ghế ngồi hoặc một khu đứng. `event_zone.sales_enabled` ảnh hưởng khả năng mua theo khu. Giá có hiệu lực được chụp vào dòng đơn tại thời điểm giữ chỗ.

### Inventory, Payment and Ticket ERD

```mermaid
erDiagram
    showtime ||--o{ seat_inventory : allocates
    showtime ||--o{ standing_inventory : allocates
    showtime ||--o{ ticket_order : receives
    user_account ||--o{ ticket_order : owns
    ticket_order o|--o{ seat_inventory : holds
    ticket_order ||--o{ order_seat : records
    ticket_order ||--o{ order_standing : records
    seat_inventory ||--o{ order_seat : supplies
    standing_inventory ||--o{ order_standing : supplies
    ticket_type_price ||--o{ order_seat : snapshots
    ticket_type_price ||--o{ order_standing : snapshots
    ticket_order ||--o{ order_status_history : tracks
    ticket_order ||--o{ payment : attempts
    payment ||--o{ payment_gateway_log : records
    ticket_order ||--o{ ticket : issues
    ticket o|--o{ ticket_scan : scanned_as

    ticket_order {
        uuid id PK
        uuid user_id FK
        uuid showtime_id FK
        enum status
        bigint total_amount
        timestamp expires_at
    }
    seat_inventory {
        uuid showtime_id PK, FK
        uuid seat_id PK, FK
        uuid order_id FK
        enum status
        timestamp held_until
    }
    standing_inventory {
        uuid showtime_id PK, FK
        uuid zone_id PK, FK
        int capacity
        int held
        int sold
    }
    order_seat {
        uuid order_id PK, FK
        uuid seat_id PK, FK
        uuid ticket_type_price_id FK
        bigint unit_price
    }
    order_standing {
        uuid order_id PK, FK
        uuid zone_id PK, FK
        uuid ticket_type_price_id FK
        int quantity
        bigint unit_price
    }
    payment {
        uuid id PK
        uuid order_id FK
        string txn_ref UK
        enum status
    }
    ticket {
        uuid id PK
        uuid order_id FK
        uuid seat_id FK
        uuid zone_id FK
        int qr_version
        enum status
    }
```

Khóa và constraint ngăn trùng ở nhiều lớp: một đơn `PENDING` mỗi user/suất, một payment `OPEN` mỗi đơn, `sold + held <= capacity` cho khu đứng và một vé active mỗi ghế/suất.

## API & External Integrations

Tra endpoint, tham số, body, HTTP status và lỗi ở [Backend API Reference](appendix/API_REFERENCE.md). Cấu trúc các request và response dùng chung ở [Backend API Schemas](appendix/API_SCHEMAS.md).

- REST dưới `/api/v1`, contract-first theo `contracts/vingo-openapi.yaml`. Lỗi nghiệp vụ trả `ProblemDetail` với `code`. Hold, create payment và resolve-review yêu cầu `Idempotency-Key`.
- `/api/v1/chat/**` chuyển tiếp hội thoại sang Agent. Các POST gửi tin và xác nhận có thể stream phản hồi ngay trên request. `GET /api/v1/me/stream` phát sự kiện nghiệp vụ theo user qua `realtime_event` và PostgreSQL `LISTEN/NOTIFY`.
- Tích hợp VNPay, Resend, Google OAuth2 khi bật và Geoapify cho tra cứu vị trí sân.

### Interface Matrix

Tất cả path dưới đây tính từ `/api/v1`. Public contract dùng REST và JSON. SSE sử dụng `text/event-stream`. Lỗi API thường là `application/problem+json` với `code`, riêng VNPay IPN dùng envelope của cổng và check-in có `CheckinResult`.

| Surface | Main entry points | Application semantics |
| --- | --- | --- |
| Identity | `/auth/register`, `/auth/otp/*`, `/auth/login`, `/auth/google`, `/auth/password/*`, `/me`, `/me/sessions` | Quản lý auth và profile. Buyer có thể lưu attendee contact qua `/me/attendees`; thông tin người mua của từng order được lưu tại Backend. |
| Discovery | `/events`, `/events/{id}/showtimes`, `/showtimes/{id}/seatmap`, `seatmap.svg`, `availability`, `seat-suggestions` | API công khai. Giá và trạng thái tại thời điểm đọc có thể đổi trước khi giữ chỗ. |
| Commerce | `/showtimes/{id}/holds`, `/orders/*`, `/orders/{id}/payments`, `/tickets/*` | Phiên hợp lệ và ownership ở service. Các endpoint hold và create payment nhận idempotency key. |
| Payment callbacks | `/payments/vnpay/ipn`, `/payments/vnpay/return` | IPN xác thực chữ ký; return có thể kích hoạt đối soát qua `querydr`. |
| Admin | `/admin/venue-imports`, `/admin/events`, `/admin/orders`, `/admin/tickets`, `/admin/dashboard`, `/admin/reports/metrics`, `POST /checkins` | ADMIN. Update nghiệp vụ, report, audit, ticket ops và check-in. |
| Chat and realtime | `/chat/conversations`, `/chat/actions/*`, `/chat/uploads`, `/chat/turns/*`, `/me/stream` | Chat chuyển vào Agent; business stream phát từ PostgreSQL của Backend. |

### Upstream Contracts

- `ChatService` kết nối Agent trong 5 giây, đặt HTTP timeout 130 giây. MVC chat stream có timeout async 130 giây, trả `Cache-Control: no-store`, `X-Accel-Buffering: no` và flush servlet response khi nhận dữ liệu. JSON và SSE phải đúng `Content-Type`. Lỗi 4xx từ Agent được giữ nếu `code` tồn tại trong Backend và HTTP status trùng; timeout, 5xx, lỗi protocol hoặc code không khớp trở thành `503 SERVICE_UNAVAILABLE`.
- Chat upload end-to-end hiện nhận SVG. Proxy cho phép thêm một số MIME ảnh, nhưng Agent chỉ chấp nhận một file `image/svg+xml` và từ chối các loại khác. File import cho catalog và upload chat có vòng đời dữ liệu riêng.
- `VenueSetupClients` dùng `GEOAPIFY_API_KEY` cho autocomplete/reverse geocoding tiếng Việt. Connect timeout 5 giây, request timeout 10 giây; thiếu key hoặc lỗi upstream trả `SERVICE_UNAVAILABLE`. Tích hợp Google đang dùng cho đăng nhập OAuth. Các khóa Google Maps/Gemini cũ vẫn khai báo trong YAML, đường geocoding hiện tại dùng Geoapify.

## Authentication & Authorization

Mật khẩu dùng Argon2. Session token lưu dưới dạng SHA-256, dùng cookie HttpOnly, SameSite=Lax hoặc Bearer session token. Cookie có `Secure` và tiền tố `__Host-` theo cấu hình. Request ghi dùng cookie phải có `Origin` đúng origin lấy từ `AUTH_FRONTEND_RETURN_URL`. Spring Security phân quyền route, service kiểm ownership đối với tài nguyên cá nhân.

API chat ký agent token HS256 ngắn hạn từ phiên người dùng. Khi Agent gọi lại, Backend kiểm chữ ký, tra phiên và quyền hiện tại, rồi áp dụng quyền theo route và chặn các route phiên được liệt kê trong filter.

### Session and Identity Lifecycle

1. Đăng ký tạo tài khoản chưa xác minh và OTP email. Backend lưu hash và thời hạn OTP; kiểm mã thành công tiêu thụ OTP, xác minh email rồi cấp phiên. Reset mật khẩu dùng OTP và thu hồi các phiên của tài khoản.
2. Login mật khẩu dùng `identifier` là email chuẩn hóa. Giới hạn sai mặc định 5 lần trong 15 phút, khóa tạm 15 phút. Phiên dùng token ngẫu nhiên với hash SHA-256; session TTL mặc định 7 ngày. Google login tùy cờ, có OAuth callback, state và cookie tạm.
3. Cookie phiên có `HttpOnly`, `SameSite=Lax` và `Path=/`. Bản HTTPS dùng `__Host-vingo_session`. Backend cũng nhận Bearer session token; header Bearer được xét trước cookie. Với authenticated cookie write, `Origin` phải khớp origin frontend.
4. Logout thu hồi phiên hiện tại hoặc tất cả thiết bị theo request. `/me/sessions` quản lý các phiên đang hoạt động. Khi đổi mật khẩu ở profile, rotation đổi giá trị token của phiên hiện tại, giữ hạn phiên.
5. Agent token ký HS256 từ user, role và session ID, issuer `vingo-backend`, audience `vingo-agent`, TTL 300 giây và kiểm lệch đồng hồ 30 giây. Hai tiến trình dùng cùng chuỗi UTF-8 ít nhất 32 byte. Khi token quay lại Backend, server đọc phiên theo `sid` và áp quyền hiện hành; route quản lý phiên và chat có giới hạn riêng cho agent principal.

### Authentication Limits and Storage

| Setting | Default or role |
| --- | --- |
| `AUTH_LOGIN_MAX_ATTEMPTS`, `AUTH_LOGIN_ATTEMPT_WINDOW`, `AUTH_LOGIN_LOCK_DURATION` | 5 lần, 15 phút, 15 phút. Admin lock là trạng thái riêng. |
| `AUTH_SESSION_TTL` and `AUTH_SECURE_COOKIES` | 7 ngày, Secure bật mặc định ngoài local. Cookie hết hạn theo thời gian còn lại của phiên. |
| `AUTH_OTP_TTL` and `AUTH_OTP_MAX_ATTEMPTS` | 5 phút, 5 lần. OTP hiệu lực gắn target email và purpose `VERIFY` hoặc `RESET`. Số điện thoại là liên hệ, có thể trùng giữa tài khoản. |
| `AUTH_OTP_RESEND_COOLDOWN`, `AUTH_OTP_RESEND_MAX`, `AUTH_OTP_RESEND_WINDOW` | 60 giây, tối đa 3 resend trong 15 phút. |
| `AUTH_OTP_REGISTER_MAX` and `AUTH_OTP_REGISTER_WINDOW` | 10 trong một phút. |
| `GOOGLE_LOGIN_ENABLED` and `GOOGLE_LOGIN_RATE_LIMIT_PER_MINUTE` | Mặc định tắt, giới hạn 10/phút khi dùng. Đăng nhập qua OAuth là tích hợp khác với geocoding. |

`login_session` lưu token hash và expiry. `user_device` lưu dấu vết thiết bị đã biết. `otp_verification` lưu từng lần gửi và trạng thái sử dụng; `oauth_state` phục vụ state của OAuth callback. `attendee_profile` lưu người tham dự theo owner. Snapshot buyer để phát vé thuộc `ticket_order`.

## Security & Reliability

Job chạy ở worker, dùng ShedLock với PostgreSQL. Expiry, reconciliation, outbox và cleanup có lịch riêng. Realtime có cửa sổ replay hữu hạn và client có thể đọc lại trạng thái qua REST. API có structured logging với request ID và Sentry tùy cấu hình.

### Business Realtime

```mermaid
sequenceDiagram
    participant S as Domain Service
    participant D as PostgreSQL
    participant A as API Replica
    participant U as Web Client
    U->>A: GET /me/stream with session and optional Last-Event-ID
    A->>A: Register live subscriber first
    A->>D: Replay events from cursor with bounded overlap
    S->>D: Store business change and realtime_event in same transaction
    S->>D: pg_notify with event ID, delivered after commit
    D-->>A: Notification with ID
    A->>D: Fetch event for local subscribers
    A-->>U: SSE event name, ID and JSON payload
```

| Setting | Default and behavior |
| --- | --- |
| `vingo.realtime.replay-window` and `replay-overlap` | 5 phút và 10 giây. Cursor hợp lệ replay theo user với overlap; cursor sai/hết hạn lấy lại toàn cửa sổ. Stream mở lần đầu, không có cursor, chỉ bắt đầu live. Web khử trùng theo event ID. |
| `vingo.realtime.retention` | 10 phút. Worker dọn event đã hết hạn retention, nên dữ liệu REST vẫn cần cho reconnect dài. |
| `vingo.realtime.heartbeat` | 20 giây. API giữ kết nối `LISTEN` riêng, replay bù khi listener nối lại. |
| `max-connections-per-user` and `queue-capacity` | 5 stream/user trên mỗi API instance, queue mỗi subscriber 1.000. Vượt giới hạn stream đóng kết nối cũ nhất; sender tách khỏi listener để không chặn tất cả client. |
| `AUTH_STREAM_MAX` | Mặc định 15 phút; hạn thực tế bị chặn bởi hạn phiên. Client dùng REST/SSE reconnect khi stream đóng. |

Event nghiệp vụ chính gồm `order.held`, `order.paid`, `order.expired`, `order.needs_review`, `payment.failed` và `ticket.issued`. Công bố event cùng transaction nghiệp vụ giúp subscriber chỉ thấy state đã commit. API replica theo dõi các subscriber của chính nó.

### Notifications and Failure Isolation

OTP email có luồng gửi đồng bộ qua Resend bên ngoài transaction giữ khóa. Ticket email và thông báo thiết bị mới dùng `notification_outbox`. Worker claim, render/prep, gọi provider với outbox ID làm idempotency key, rồi cập nhật trạng thái. Lỗi cấu hình có thể tạm hoãn và giữ payload. Xung đột idempotency provider cần đối soát trước khi phát lại. Resend client có connect timeout 5 giây và request timeout 10 giây.

### Background Jobs

```mermaid
---
config:
  sequence:
    actorMargin: 38
    width: 130
    messageMargin: 30
    wrap: true
---
sequenceDiagram
    participant J as Worker
    participant D as PostgreSQL
    participant V as VNPay
    participant M as Resend

    Note over J,D: Each job has its own PostgreSQL-backed ShedLock
    loop expire_holds every 5 seconds
        J->>D: Lock expired PENDING orders with SKIP LOCKED
        J->>D: Release inventory, record EXPIRED and publish event
    end
    loop reconcile_payments every minute
        J->>D: Select eligible OPEN payments in batches
        J->>V: QueryDR outside transaction
        V-->>J: Gateway result
        J->>D: Apply gateway result under order and payment locks
    end
    loop outbox_sender every 2 seconds
        J->>D: Claim and prepare due notification
        J->>M: Send outside transaction with outbox ID as key
        M-->>J: Accepted or error
        J->>D: Complete, retry later, fail or pause
    end
```

Reconciliation xét payment `OPEN` đã tạo ít nhất 2 phút, trong khoảng 24 giờ sau hạn giữ đơn. Cleanup phiên, idempotency và realtime chạy theo lịch riêng.

| Scheduled job | Fixed delay | Work bound |
| --- | --- | --- |
| `expire_holds` | 5 giây | Batch 100, tối đa 50 batch/lượt. |
| `reconcile_payments` | 1 phút | Batch 50, tối đa 10 batch/lượt; HTTP ngoài transaction chọn batch. |
| `outbox_sender` | 2 giây | Tối đa 20 bản ghi hoặc ngân sách 30 giây mỗi lượt, kiểm ngân sách giữa các lần gửi. |
| `realtime_gc` | 1 phút | Dọn event vượt retention. |
| `venue_import_cleanup` | 5 phút | Dọn phiên nhập theo thời hạn. |
| `session_cleanup` and `idempotency_cleanup` | 1 giờ | Dọn batch tối đa 1.000 mỗi câu lệnh. |

## Design Decisions & Trade-offs

| Decision | Trade-off |
| --- | --- |
| Một DB cho transaction nghiệp vụ và outbox | Giữ được tính nguyên tử khi bán vé. PostgreSQL là dependency bắt buộc và là nơi điều tra contention. |
| Tách API và worker bằng profile | Triển khai từ cùng artifact. Đọc API vẫn có thể hoạt động khi worker dừng, trong khi expiry, đối soát và gửi outbox bị chậm. |
| SSE theo user và truy vấn REST | Cập nhật nhanh với retention hữu hạn. Trạng thái hiển thị sau reconnect cần được đối chiếu với API. |

## Technical Limitations

Hệ thống hiện hỗ trợ hủy đơn chờ, review thanh toán và thao tác vòng đời vé theo contract. Hoàn tiền và đổi ghế chưa được hỗ trợ.


## Change Verification

| Area | Verification path |
| --- | --- |
| Module coupling | `./mvnw test -Dtest=ModularityTest` kiểm ranh giới module. |
| Inventory and payments | `HoldSeatsConcurrencyTest`, `HoldSeatsThousandConcurrencyTest`, `BookingPaymentApiTest` và `VnpayIpnTest` kiểm giữ chỗ cạnh tranh, hợp đồng API và xử lý gateway. |
| Identity, SVG and check-in | `SessionSecurityChainTest`, `VenueImportIntegrationTest` và `CheckinApiTest` kiểm quyền, import và giao dịch scan. |
| Migration and packaging | `./mvnw verify` sinh mã, build và chạy test trên PostgreSQL Testcontainers. Sau thay đổi schema, xác nhận cả DB mới và DB có dữ liệu theo [Database Migration](DEPLOYMENT.md#database-migration). |
