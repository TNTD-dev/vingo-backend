# Critical Flows Appendix

Phụ lục đọc cùng các sơ đồ chính khi cần lần theo một request giữa Browser, Backend, Agent và PostgreSQL, hoặc xác định dữ liệu nào xác nhận kết quả sau sự cố.

| Read this when | Starting diagram |
| --- | --- |
| Cần xác định service nhận request, lưu dữ liệu hoặc phát event | [System Containers](../SYSTEM_ARCHITECTURE.md#runtime-containers-c4-level-2) |
| Khách thấy còn chỗ nhưng giữ thất bại, hoặc hai request cạnh tranh | [Booking Sequence](../../ARCHITECTURE.md#booking--inventory) |
| Cổng báo thành công nhưng đơn và vé chưa có kết quả tương ứng | [Payment Sequence](../../ARCHITECTURE.md#payment--ticket-issuance) · [Order Lifecycle](../../ARCHITECTURE.md#order-lifecycle) |
| Người dùng đã confirm rồi stream biến mất | [Agent Action Execution](https://github.com/TNTD-dev/vingo-agent/blob/develop/docs/ARCHITECTURE.md#action-execution--concurrency) |
| UI còn cũ sau đổi tab, reconnect hoặc VNPay return | [Web Chat and Realtime](https://github.com/TNTD-dev/vingo-web/blob/develop/docs/ARCHITECTURE.md#chat--realtime) |

## Correlation Keys

| Key | Scope and use |
| --- | --- |
| `X-Request-Id` / `request_id` | Tìm log của một request Backend. Gửi tin, confirm, đọc lại đơn và callback VNPay có request ID riêng. |
| `conversation_id`, `command_id` and `turn_id` | Dùng conversation để đọc history. Command định danh một lần gửi trong hội thoại. Turn định danh stream và kết quả lượt đã lưu. |
| `action_id` and `version` | Định danh thẻ xác nhận. Dùng ID/version để phân biệt proposal hiện tại với proposal cũ. |
| `Idempotency-Key` | Đối chiếu mutation hỗ trợ idempotency theo actor, endpoint và payload. Agent giữ key của execution cho operation tương ứng. |
| `order_id` and `txn_ref` | Một đơn có thể có nhiều payment. `txn_ref` phân biệt giao dịch VNPay đang xem với lần thanh toán mới nhất. |
| `ticket_id` and business SSE ID | Dùng ticket ID khi điều tra phát/soát vé. Dùng ID sự kiện nhận gần nhất làm cursor SSE. |

## Inventory Race and Atomic Rollback

`availability` là read model có cache. Ghế đủ điều kiện ghi khi là `AVAILABLE` hoặc `HELD` với `held_until < now`. Vé đứng dùng điều kiện SQL `capacity - sold - held >= quantity`, phụ thuộc bộ đếm đã được cập nhật.

| Scenario | What happens |
| --- | --- |
| Hai Buyer giữ cùng ghế | PostgreSQL khóa hàng và kiểm lại điều kiện lúc ghi. Một request thành công, request còn lại rollback và nhận `409 SEAT_TAKEN`, có thể kèm ghế gợi ý đọc sau rollback. |
| Order gồm ghế A và hai vé đứng khu B, nhưng B vừa hết chỗ | Toàn bộ transaction rollback, kể cả hold A đã thực hiện trước, order mới, idempotency record và event của attempt. API trả `409 NOT_ENOUGH_STOCK`. |
| Cùng user tạo hai hold trên một suất | Advisory lock theo user–suất và partial unique index giới hạn một order `PENDING`. Key mới trả `ORDER_STATE_INVALID` khi order cũ còn hạn. Replay key/body lấy order đã lưu. |
| Worker expire order cũ khi ghế đã được giữ lại | Release theo `order_id`. Ghế đã thuộc order mới không bị nhả theo order cũ. |

Response idempotent là snapshot của lần mutation thành công. Nếu cần biết hold còn hiệu lực tại thời điểm retry, đọc `GET /api/v1/orders/{order_id}`.

## Settlement Around Hold Expiry

Expiry và settlement phối hợp trên cùng hàng order. Settlement khóa order trước rồi payment, kiểm lại hạn giữ và inventory trước khi phát vé. QueryDR qua mạng chạy ngoài transaction có khóa.

```mermaid
---
config:
  flowchart:
    rankSpacing: 28
    nodeSpacing: 24
---
flowchart TB
    Result["Verified IPN or QueryDR result"] --> Lock["Lock order, then payment"]
    Lock --> Duplicate{"Same payment already succeeded?"}
    Duplicate -->|"Yes"| Repeat["Skip issuance; IPN RspCode 02"]
    Duplicate -->|"No"| Outcome{"Gateway result"}
    Outcome -->|"Failed"| Failed["Mark payment FAILED; keep order state"]
    Outcome -->|"Suspected"| Review["Flag eligible order for review"]
    Outcome -->|"Success"| Checks{"Eligible order, valid amount and stock?"}
    Checks -->|"Yes"| Issue["Commit sale, tickets, outbox and events"]
    Checks -->|"Late, cancelled, duplicate or inventory lost"| Review
    Checks -->|"Amount mismatch"| CheckState["Review eligible orders; log other states"]
```

| Evidence | Interpretation |
| --- | --- |
| IPN chạy khi order `PENDING`, hạn chưa qua, tổng tiền đúng và tồn kho còn hợp lệ | Cập nhật payment, bán inventory, đặt order `PAID` và phát vé trong cùng transaction. |
| Worker đã expire order, hoặc đã quá hạn khi settlement kiểm tra dưới lock | Payment có thể ghi `SUCCEEDED` và order vào `NEEDS_REVIEW`. Hạn vẫn được kiểm khi worker chưa kịp ghi `EXPIRED`. |
| Tiền thành công ở hai `txn_ref` của cùng order | Đây là hai payment trên một order. Backend đưa order đủ điều kiện vào review và không phát vé thêm trong nhánh này. |
| Payment `SUCCEEDED` và order `NEEDS_REVIEW` | Đối chiếu order history và gateway log theo `txn_ref`. Admin có thể chọn `ISSUE_TICKETS` khi đủ điều kiện hoặc từ chối để đưa đơn tới `REJECTED`. |
| Trang VNPay return hiện chờ hoặc giao dịch cũ | Web so order và payment mới nhất qua REST. Nếu `txn_ref` trên URL khác giao dịch mới nhất, UI hiển thị lần thanh toán đã bị thay. |
| Cần đối soát thủ công | Kiểm `payment_gateway_log`, worker và luồng review. Route `POST /api/v1/admin/orders/{order_id}/reconcile` hiện trả `501` theo implementation mặc định. |

## Retry after Chat Confirmation

Gửi tin và confirm có command riêng. Xác nhận action dùng row lock và state/version để claim execution. Khi mở lại conversation, Agent có thể đọc/đối soát execution theo operation policy.

| Situation | Behavior and recovery |
| --- | --- |
| Gửi lại cùng message `command_id` và payload | Nếu turn kết thúc, Agent dựng SSE từ kết quả lưu sẵn. Turn còn lease trả `409 TURN_IN_PROGRESS`. Cùng command ID khác payload trả `409 IDEMPOTENCY_CONFLICT`. |
| Confirm đồng thời ở hai tab cho cùng action/version | Request thắng claim tạo execution và gửi mutation. Request còn lại đọc/chờ execution, tối đa 25 giây trong nhánh chờ kết quả. |
| Backend đã commit nhưng Agent mất response | Execution có thể `RUNNING` hoặc `UNKNOWN`. Đọc lại conversation để kích hoạt lookup; execution stale có thể chuyển `UNKNOWN` trước khi lookup. Kiểm dữ liệu Backend trước khi tạo proposal mới. |
| Hold bị timeout | Spec hold cho phép retry với key execution và snapshot đã lưu. Backend replay kết quả nếu mutation trước đã thành công trong scope của key. |
| Confirm tạo payment timeout, rồi mở lại hội thoại | Retry trong request hiện tại có thể dùng buyer form. Khi mở lại, form không có trong snapshot và spec hiện không dựng lại request lookup từ form. Kết quả có thể còn `UNKNOWN`; dùng order/payment REST để xác minh. |
| Cancel bị timeout | Lookup đọc order. `CANCELLED` xác nhận thao tác. Nếu thiếu bằng chứng, kết quả còn unknown. |
| Resend vé bị timeout | Operation không tự replay. Đối chiếu trạng thái giao thư trước khi gửi lại. |

Sau khi hold thành công, hook có thể tạo thẻ Create Payment và thông báo nếu tổng đã đổi. Checkout tiếp tục từ `order_id`, `total_amount` và `expires_at` Backend trả khi giữ chỗ.

## Event Delivery and UI Recovery

| Channel | Replay and recovery |
| --- | --- |
| Chat POST response | Frame có `turn_id`, `seq`, `type`, `payload`. Nếu chưa nhận terminal frame, đọc history hoặc `GET /api/v1/chat/turns/{turn_id}`. Mất stream không xác định được mutation đã commit hay chưa. |
| `GET /api/v1/me/stream` | Lưu event trong DB theo user. Reconnect gửi `Last-Event-ID`, replay 5 phút với overlap 10 giây theo mặc định. Web deduper giữ 500 ID gần nhất. |
| REST polling | `useOrderPolling` theo dõi order/payment với jitter và backoff. Chat có polling riêng cho order liên quan đến payment block. Kiểm đúng `order_id` và `txn_ref` trước khi kết luận UI stale. |

Business stream mở lần đầu không có cursor bắt đầu live. Cursor sai hoặc quá hạn có thể trả cả cửa sổ replay của user. Khi event đã ra khỏi cửa sổ, cần đọc lại order/ticket qua REST. Cập nhật UI dựa trên state hiện tại, vì một frame phát lại không tương ứng một mutation mới.

## Sandbox Acceptance Cases

Dùng fixture hoặc account được phép ở local/staging sandbox. Xem điều kiện khởi tạo và xác minh trong [System Deployment](../SYSTEM_DEPLOYMENT.md#end-to-end-verification).

| Case | Evidence of correct behavior |
| --- | --- |
| Concurrent seat hold | Hai user yêu cầu cùng ghế. Một hold thành công. Request thua không để lại order hoặc hold mới. |
| Mixed inventory failure | Ghế còn trống và khu đứng hết chỗ. Đọc lại inventory xác nhận ghế không bị giữ riêng. |
| Duplicate signed callback | Gửi lại cùng IPN sandbox hợp lệ của cùng `txn_ref`. Số vé và outbox không tăng. |
| Checkout returns after expiry | Đọc riêng payment và order. Nếu đi review, Buyer không thấy vé phát từ nhánh đó. |
| Lost confirm response | Ngắt stream sau khi gửi confirm trong môi trường test; mở history và đối chiếu Backend trước khi bấm lại. |
| Reconnect across API replicas | Gửi `Last-Event-ID` khi nối lại. Kiểm UI refetch; event replay không làm tăng số vé hoặc lặp mutation. |
