# System Architecture

Vingo là nền tảng tìm sự kiện và mua vé trực tiếp hoặc qua hội thoại. Ba repository triển khai các tiến trình độc lập.

## Contents

- [System context and ingress](#system-boundaries)
- [Protocols and trust boundaries](#inter-service-communication)
- [Chat to booking](#chat-to-booking-data-flow)
- [Data ownership and degradation](#data-ownership)
- [Compatibility and component references](#state--compatibility)

## System Boundaries

### System Context (C4 Level 1)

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
    Buyer["Buyer<br/>Find events, book and receive tickets"]
    Admin["Admin<br/>Manage catalog, review orders and scan tickets"]
    Vingo["Vingo<br/>Event ticketing and AI-assisted workflows"]
    VNPay["VNPay"]
    Mail["Resend"]
    Google["Google OAuth"]
    Maps["Geoapify geocoding"]
    Tiles["Map tile provider"]
    Model["Model providers"]

    Buyer -->|"Search, book and chat"| Vingo
    Admin -->|"Manage, report and check in"| Vingo
    Buyer -->|"Hosted checkout"| VNPay
    VNPay -->|"Signed IPN"| Vingo
    Vingo -->|"QueryDR"| VNPay
    Vingo -->|"OTP and ticket email"| Mail
    Vingo -->|"Optional OAuth"| Google
    Vingo -->|"Venue address lookup"| Maps
    Admin -->|"Map tiles"| Tiles
    Vingo -->|"Model inference and tool context"| Model
```

### Runtime Containers (C4 Level 2)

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
    U["Browser<br/>Buyer or Admin"]
    DB[("Managed PostgreSQL 18<br/>Business tables and agent schema")]

    subgraph Host["Docker Compose host"]
        Edge["Edge Caddy<br/>Public HTTPS, REST and SSE routes"]
        W["Web Caddy<br/>Static React SPA"]
        B["Backend API x2<br/>Spring Boot api profile"]
        A["Agent Runtime<br/>FastAPI internal API"]
        J["Backend Worker<br/>Spring Boot worker profile"]
        R[("Redis 7<br/>Read cache and rate limits")]
    end

    U -->|"HTTPS"| Edge
    Edge -->|"SPA routes and assets"| W
    Edge -->|"Public API, SSE and health"| B
    B -->|"Internal chat HTTP and SSE"| A
    A -->|"Business REST with agent token"| B
    B --> R
    B -->|"SQL and LISTEN / NOTIFY"| DB
    J -->|"SQL and ShedLock"| DB
    A -->|"SQL in agent schema"| DB
```

Web, API, Agent và Redis giao tiếp trong mạng Compose khi cần. Caddy là ingress công khai của stack. Hai replica API dùng chung PostgreSQL cho nghiệp vụ và realtime. Worker dùng cùng image Backend, còn schema `agent` có vòng đời migration riêng.

| Repository | Ownership |
| --- | --- |
| `vingo-web` | React SPA, UI, browser state, API/SSE client và rendering block. [Web Architecture](https://github.com/TNTD-dev/vingo-web/blob/develop/docs/ARCHITECTURE.md) |
| `vingo-backend` | Public REST/SSE, Authentication & Authorization, catalog, inventory, order, payment, ticket, check-in và job nền. [Backend Architecture](../ARCHITECTURE.md) |
| `vingo-agent` | Internal API, Agent Loop, system prompts, role-based tools, guardrails, dữ liệu hội thoại và action. [Agent Architecture](https://github.com/TNTD-dev/vingo-agent/blob/develop/docs/ARCHITECTURE.md) |

### Network, Ingress and Process Configuration

| Hop or service | Configured behavior |
| --- | --- |
| Public ingress | Edge Caddy là container publish `80` và `443`, TLS theo `DOMAIN`. Nén zstd/gzip. Caddy data volume lưu dữ liệu TLS. |
| `/api/v1/me/stream` | Route riêng tới `api:8080`, round-robin, `flush_interval -1`, transport `read_timeout 0`. Backend tự giới hạn tuổi stream và gửi heartbeat. |
| `/api/*` | Route API chung gồm chat POST SSE và IPN/return. Caddy round-robin và probe `/actuator/health/readiness` mỗi 5 giây. Chat POST SSE được flush ở proxy Backend. |
| Docs and health paths | `/swagger-ui*`, `/v3/api-docs*` và `/actuator/health*` đến API. Các đường dẫn còn lại vào `web:80`; Caddy bên trong Web xử lý SPA fallback. |
| Backend API and Worker | Compose khai báo 2 API replica và một worker service, dùng cùng `IMAGE_TAG`. API nhận `SERVER_FORWARD_HEADERS_STRATEGY=native` để dùng forwarding headers từ ingress. Worker chạy scheduling không có HTTP. |
| Agent | Chạy cổng `8090` trong mạng Compose. `AGENT_URL` của API mặc định `http://agent:8090`. `BACKEND_URL` trong `.env.agent` phải chứa prefix `/api/v1`; dùng API qua mạng nội bộ. |
| Persistence | PostgreSQL 18 managed nằm ngoài file Compose môi trường dùng chung. Redis `redis:7-alpine` chạy trong Compose cho cache/rate limit. Stack này khai báo một host app, không có replica host hoặc failover tự động. |

`.env` của stack chứa cấu hình Backend và biến Compose. `.env.agent` là env file riêng cho Agent và khai báo optional ở Compose. Nếu thiếu, health của process vẫn có thể xanh trong khi turn thất bại vì DB, token hoặc model key. Cấu hình cổng từ source mô tả topology dự kiến, còn tag, số replica và cấu hình triển khai thực tế phải đối chiếu môi trường.

## Inter-service Communication

| Path | Protocol and trust |
| --- | --- |
| Browser → Caddy → Backend | Cùng origin qua `/api/v1`. Cookie phiên HttpOnly, request ghi kiểm Origin. Backend thực thi quyền route và ownership. |
| Backend → Agent | `/internal/v1` trên mạng Compose. Chat proxy ký agent token HS256 TTL 5 phút theo phiên. Stream chat đi ngược về browser trên cùng POST. |
| Agent → Backend | `BACKEND_URL` gồm `/api/v1`, dùng cùng Bearer agent token. Backend đối chiếu lại phiên/vai trò. Agent dùng operation allowlist. |
| Backend → Browser | `GET /api/v1/me/stream` mang sự kiện nghiệp vụ theo user. Browser dùng REST khi cần xác nhận trạng thái. |
| Browser và Backend ↔ VNPay | Browser mở hosted checkout. IPN đi từ gateway đến Backend. `querydr` chạy qua Backend/worker. Trang return hiển thị trạng thái lấy từ Backend. |
| Agent → Model provider | Model nhận prompt theo role, context và tool projection. Giá trị để render block có đường truyền riêng từ Agent qua Backend đến Web. |

### Trust and Credential Boundaries

| Boundary | Credential and authority |
| --- | --- |
| Browser → Backend | Session cookie HttpOnly dùng cùng origin. Backend kiểm `Origin` cho cookie write, role và ownership. Đăng nhập và quản lý phiên thuộc Backend. |
| Backend → Agent | Backend xác thực Browser hoặc API caller trước, tạo JWT HS256 5 phút chứa `sub`, `role`, `sid`. Agent nhận Bearer token thay cookie. |
| Agent → Backend | Dùng cùng token cho business REST. Backend kiểm chữ ký, session record và quyền hiện tại. Agent cũng kiểm owner/role của conversation và giới hạn operation được gọi. |
| Agent → LLM | Provider key chỉ tồn tại trong process. Model nhận prompt theo role và tool projection; endpoint, token, ID xác nhận và quyền được quyết định bởi code. Dữ liệu gõ tự do đi qua redaction theo mẫu. |
| Backend/Worker → payment and email | VNPay được xác thực qua chữ ký gateway, Resend qua provider key. Payment gateway raw dùng cho đối soát; email và QR được xử lý theo luồng ticketing/notifications. |
| Browser → maps and telemetry | Map tiles và Sentry có thể tạo request ngoài origin. Browser tile key là public; geocoding key của Backend và token upload sourcemap là cấu hình server/build. |

## Chat-to-Booking Data Flow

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
    actor U as Buyer
    participant W as Web
    participant B as Backend API
    participant A as Agent
    participant M as Model provider
    U->>W: Send chat message
    W->>B: POST message with session cookie
    B->>A: Forward request with signed agent token
    A->>M: Role prompt, context and tools
    opt Read current inventory
        A->>B: Search or availability tool with agent token
        B-->>A: Business data
        A-->>M: Filtered tool result
    end
    A-->>B: Chat SSE with confirmation block
    B-->>W: Relay chat SSE
    U->>W: Confirm action
    W->>B: POST confirmation
    B->>A: Confirm stored proposal
    A->>B: Hold with execution idempotency key
    B-->>A: Order and expiry
    A-->>B: SSE with action result blocks
    B-->>W: Relay action result
    Note over W,B: Payment then uses VNPay and business SSE
```

Buyer cũng có thể chọn chỗ và thanh toán trực tiếp trên Web. Cả hai luồng dùng transaction và policy inventory của Backend. Admin Copilot dùng cùng chat gateway với tool set theo `ADMIN`, trong khi màn admin gọi trực tiếp API quản trị. Chi tiết settlement và khóa dữ liệu nằm ở [Data Consistency](../appendix/DATA_CONSISTENCY.md).

## Data Ownership

Backend và Agent dùng PostgreSQL với hai ranh giới schema. Flyway quản lý bảng nghiệp vụ, Alembic quản lý `agent`. Agent đọc nghiệp vụ qua API. Redis phục vụ cache và rate limit của Backend. Browser giữ query cache và chỉ mục lịch sử, còn Web image chỉ chứa file tĩnh.

### Shared Data and Consistency Model

| State | Owner | Consumer contract |
| --- | --- | --- |
| Identity and access | Backend `user_account` và `login_session` | Web đọc `/me`. Agent nhận principal có scope theo session. |
| Catalog, inventory, order and ticket | Backend PostgreSQL | Web/Agent đọc qua REST. Availability có thể stale; write quyết định ở PostgreSQL dưới transaction. |
| Payment settlement | Backend cùng VNPay | Hosted checkout chỉ tạo giao dịch. IPN/QueryDR điều khiển settlement Backend; browser đọc lại trạng thái. |
| Chat turn and proposal | PostgreSQL schema `agent` | Backend proxy và Web nhận history, blocks và action result. Action phải được claim, lookup theo policy nếu chưa rõ kết quả. |
| Realtime | Backend `realtime_event` và Agent stream | Business SSE replay có cửa sổ. Chat SSE thuộc từng HTTP request và có dữ liệu cuối trong `agent.turn`. |
| Derived data | Redis, browser cache và conversation summary | Cache giúp đọc nhanh hoặc tái dựng context. Dữ liệu đặt vé và kết quả thanh toán được xác nhận tại Backend. |

Flyway và Alembic quản lý hai miền bảng. Trên Compose dùng chung máy DB, role/schema phải được cấu hình riêng. `owner_id` hoặc resource references trong Agent chứa ID từ các dịch vụ tương ứng, Agent không cần truy vấn trực tiếp bảng nghiệp vụ khi chạy thật.

### Dependency Failures and Degradation

| Failure | What stays available and how to recover |
| --- | --- |
| Agent, provider hoặc Agent DB lỗi | Booking trực tiếp và Admin REST dùng Backend. Chat có HTTP `503`, `turn.failed` hoặc lỗi stream tùy thời điểm; xem hai nguồn log và đọc history trước khi gửi lại action. |
| Redis lỗi | Một số read path đọc PostgreSQL; rate limiter Redis có hành vi fail-open cho các endpoint nghiệp vụ, riêng `GET /api/v1/auth/google` fail-closed với `503 SERVICE_UNAVAILABLE`. Kiểm latency DB và request rate riêng, vì health đã tắt Redis indicator. |
| Worker dừng | API có thể trả REST. Expiry batch, đối soát tự động và gửi outbox bị chậm. Theo dõi trạng thái đơn và thông báo khi worker phục hồi. |
| VNPay IPN mất hoặc tới muộn | Return/worker có thể dùng QueryDR. Đơn hết hạn, sai tiền hoặc mất inventory có thể đi `NEEDS_REVIEW`. Buyer lấy trạng thái qua Backend. |
| SSE gián đoạn | Web reconnect business stream và refetch. Chat stream lưu kết quả cuối khi turn kết thúc, chưa có replay theo từng frame. |
| Email provider lỗi | Gửi ticket email có cơ chế outbox retry/pause. OTP tích hợp gửi trực tiếp nên có thể thất bại trong luồng xác minh. |
| PostgreSQL hoặc host Compose lỗi | Availability nghiệp vụ phụ thuộc DB; toàn bộ ingress nằm trên một app host theo cấu hình hiện tại. Phục hồi theo [System Deployment](SYSTEM_DEPLOYMENT.md#backup-and-recovery). |

## State & Compatibility

- **Implemented.** Public REST/SSE, chat proxy, confirm trong Agent, hold/payment/ticket qua Backend, staging workflows độc lập cho ba repo.
- **Unsupported.** Hoàn tiền và đổi ghế. Quy trình release phối hợp production chưa có trong CI hiện tại.
- **Unverified.** Tính tương thích runtime của ba image đích, live-model eval và giao dịch sandbox end-to-end trên bộ image phát hành.

### Contract Compatibility

OpenAPI nguồn ở Backend. Web sinh REST hooks từ snapshot commit trong repo và dùng transport riêng cho streaming chat. `CONTRACT_VERSION` hiện là `local`. Snapshot Web đồng bộ từ OpenAPI Backend (bao gồm `selection_lines` và bốn draft field `venue_draft`, `event_draft`, `showtime_draft`, `pricing_draft`), trong khi chat runtime của Web vẫn dùng transport và kiểu dữ liệu tự viết cho streaming. Kiểm tra type và snapshot diff không thay phép thử trên body gửi thật.

Agent dùng `scripts/sync_contract.py` để đối chiếu operation ID, method/path và mapping liên quan từ OpenAPI trong phạm vi script. CI Agent lấy contract từ `develop` Backend. Protocol `/internal/v1`, frame SSE và block payload phải được thử bằng tích hợp Backend–Agent–Web. [End-to-end Verification](SYSTEM_DEPLOYMENT.md#end-to-end-verification)

### Where to Continue

| Concern | Documentation |
| --- | --- |
| Đơn, thanh toán, khóa, catalog, auth, schema | [Backend Architecture](../ARCHITECTURE.md) |
| React, cookie, REST client, polling, chat rendering | [Web Architecture](https://github.com/TNTD-dev/vingo-web/blob/develop/docs/ARCHITECTURE.md) |
| Agent Loop, prompt, tools, action recovery, eval | [Agent Architecture](https://github.com/TNTD-dev/vingo-agent/blob/develop/docs/ARCHITECTURE.md) |
| API Backend, request/response và mã lỗi | [Backend API Reference](../appendix/API_REFERENCE.md) |
| Contract Agent, Chat SSE và UI blocks | [Agent Internal API](https://github.com/TNTD-dev/vingo-agent/blob/develop/docs/appendix/INTERNAL_API.md) |
| API consumer, booking và transport của browser | [Web API Consumption](https://github.com/TNTD-dev/vingo-web/blob/develop/docs/appendix/API_CONSUMPTION.md) |
| Bootstrap, migration, vận hành, smoke và rollback | [System Deployment](SYSTEM_DEPLOYMENT.md) |
| Race condition, payment review, mất response và SSE replay | [Critical Flows Appendix](appendix/CRITICAL_FLOWS.md) |
