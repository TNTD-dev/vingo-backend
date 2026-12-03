# Data Consistency Appendix

Tra thứ tự khóa, constraint và điểm dừng migration khi sửa Backend hoặc kiểm release. Sơ đồ nghiệp vụ và ERD nằm trong [Backend Architecture](../ARCHITECTURE.md). Các tình huống qua Web, Agent và VNPay nằm trong [Critical Flows Appendix](../system/appendix/CRITICAL_FLOWS.md).

## Lock Acquisition Matrix

Các mũi tên chỉ thứ tự khóa hoặc claim ở use case. Kiểm tra cả thứ tự trước và sau khi thay đổi, kể cả các nhánh cleanup, exception và retry.

| Use case | Lock or claim order | Transaction boundary |
| --- | --- | --- |
| Tạo hold với key mới | `idempotency_record` → advisory transaction lock theo user–suất → khóa order `PENDING` hiện tại nếu có → ghế theo `seat_id` → khu đứng theo `zone_id` | Claim key, quyết định tồn kho, tạo order và lưu response trong một transaction. Đồng hồ xác định hạn giữ được đọc sau khi khóa scope và order cũ. Gợi ý đọc ghế sau rollback. |
| Tạo hold thay order cũ quá hạn | Cùng thứ tự hold. Trước khi nhả order cũ, khóa hợp các ghế cũ đang giữ và ghế mới, rồi khóa hợp các khu đứng cũ và mới | Nhả order cũ và tạo order mới cùng transaction. Nếu hold mới thất bại, thay đổi trên order cũ trong attempt này cũng rollback. |
| Tạo payment | `ticket_order FOR UPDATE` → kiểm owner → claim idempotency → đọc/tạo payment `OPEN` | Replay thành công lấy response đã lưu. Request mới kiểm order còn `PENDING`, hạn giữ và buyer trước khi trả link đã ký. |
| Áp dụng IPN hoặc QueryDR | `ticket_order FOR UPDATE` → `payment FOR UPDATE` → ghế theo `seat_id` → khu đứng theo `zone_id`, khi nhánh cần inventory | Kiểm eligibility dưới lock. Gateway log, payment, order, inventory, vé, outbox và business event được ghi theo cùng kết quả nghiệp vụ. Đọc QueryDR qua mạng ngoài transaction này. |
| Chọn batch QueryDR | `FOR UPDATE OF p SKIP LOCKED` trong truy vấn chọn payment | Commit bước chọn batch trước khi gọi VNPay. Lúc áp dụng kết quả, lấy lại khóa theo thứ tự order → payment và kiểm state hiện tại. |
| Hủy hoặc expire hold | Hủy khóa order theo ID. Expiry chọn batch order quá hạn bằng `FOR UPDATE SKIP LOCKED`, thứ tự `expires_at`. Sau đó nhả ghế theo `seat_id` rồi khu đứng theo `zone_id` | Nhả inventory và ghi terminal state/lịch sử trong một transaction. Expiry ghi `order.expired`. Hủy cho phép order còn `PENDING` dù hết hạn trên đồng hồ. |
| Admin resolve review | Claim `idempotency_record` theo Admin–order → khóa order `NEEDS_REVIEW` → ghế theo `seat_id` rồi reclaim khu đứng nếu phát vé | Chỉ nhánh phát vé kiểm và lấy lại toàn bộ inventory. Khi thành công, cập nhật order, phát vé, ghi event và audit trong transaction. |
| Admin block/unblock ghế | Khóa `event` → `showtime FOR NO KEY UPDATE` → hàng `seat_inventory` theo `seat_id` | Kiểm toàn bộ danh sách dưới khóa. Có một ghế đang giữ hiệu lực hoặc đã bán thì cả thao tác thất bại. Block chấp nhận ghế `HELD` quá hạn; unblock chỉ xử lý các ghế ở trạng thái được phép. |
| Check-in và thao tác QR | Check-in xác minh chữ ký rồi khóa hàng `ticket` theo ID. Void và reissue dùng khóa vé trong nghiệp vụ Admin. | Check-in kiểm `qr_version`, suất và trạng thái, rồi commit cùng log scan. Void không hoàn tồn kho. Reissue đổi version cho vé đủ điều kiện để vô hiệu QR cũ. |

### Maintenance Invariants

- Scope advisory của hold là user–suất. Bảo vệ hai người mua cạnh tranh cùng ghế vẫn cần row lock và điều kiện ghi PostgreSQL.
- Với order hỗn hợp, nhánh bán khóa và kiểm toàn bộ ghế/khu đứng trước khi đổi inventory. Thiếu một phần có thể chuyển order vào review; nhánh phát vé chạy sau khi bán thành công.
- `seat_inventory.held_until < now` là điều kiện ghế hết hạn theo read model và hold SQL. Job tìm order quá hạn theo `ticket_order.expires_at <= now`. Khu đứng dùng bộ đếm, nên việc nhả phụ thuộc luồng cancel/expire/replacement.
- Thứ tự ghế trước khu đứng và sắp theo ID giúp các transaction đa khu không lấy cùng tập hàng theo thứ tự ngược nhau. Các vòng QueryDR/Resend không được dùng để giữ transaction qua HTTP.
- Cùng key idempotency và body chuẩn hóa chỉ replay khi record còn hạn 24 giờ. Trạng thái mới nhất đọc từ order/payment REST; response replay giữ hình ảnh của mutation thành công.

## Database Constraints

| Invariant | PostgreSQL enforcement | Operational meaning |
| --- | --- | --- |
| Một order chờ mỗi user–suất | `ticket_order_one_pending_uk` trên `(user_id, showtime_id) WHERE status='PENDING'` | Qua terminal state mới có thể tạo hold khác. Advisory lock bổ sung để tuần tự hóa cooldown/replacement. |
| Ownership của ghế theo suất | PK `(showtime_id, seat_id)`, FK ghép đến showtime/layout, seat/zone/layout và order/showtime | `HELD`, `SOLD` phải có owner order; `held_until` chỉ có khi `HELD`. |
| Sức chứa khu đứng | PK `(showtime_id, zone_id)`, FK đến zone đứng, CHECK số không âm và `sold + held <= capacity` | Kiểm stock ở câu `UPDATE` và constraint. |
| Pricing snapshot | FK ghép liên kết order line với `sku`, `ticket_type` và `ticket_type_price`, gồm đơn giá dùng khi bán | Đổi giá có hiệu lực không thay giá dòng đơn trước. `order_seat` có một dòng/ghế, `order_standing` có một dòng/khu kèm quantity. |
| Một payment `OPEN` mỗi order | `payment_one_open_uk`; `txn_ref` unique | Có thể có nhiều lần thử, hoặc nhiều payment thành công dẫn tới review. |
| Một gateway log thành công mỗi payment | `payment_gateway_log_one_success_uk` | Một payment đã thành công được short-circuit ở lần xử lý sau. |
| Một vé active mỗi ghế/suất | `ticket_seat_active_uk` khi có `seat_id` và status khác `VOID` | Xác nhận sale ở inventory, constraint bổ sung ở bước issuance. |
| Một số thứ tự mỗi vé đứng của order/khu | `ticket_standing_seq_uk` trên `(order_id, zone_id, seq)` cho vé đứng | Phân biệt từng vé trong một dòng quantity. |
| Một lượt check-in thành công | `ticket_scan_one_ok_uk` khi `result='OK'` | Lần quét từ chối vẫn có thể được ghi log. |
| Một kết quả idempotent trong scope | PK/unique scope `(user_id, endpoint, key)` | Claim và response commit cùng mutation; rollback giải phóng claim. |

### Catalog and Historical References

- `event_zone.ticket_type_id` có thể null để lưu khu tắt bán chưa gán hạng trong event nháp. Khi khu được bán, kiểm publish và hold phải thấy hạng, giá/SKU phù hợp.
- SKU ngồi gắn seat và SKU đứng gắn zone theo điều kiện loại trừ nhau. Trigger hiện tại đồng bộ SKU khi event-zone hoặc seat đổi. Đổi cờ bán giữ SKU đã tồn tại; khi đổi hạng hoặc xóa mapping, nhánh xóa chỉ dọn SKU cũ chưa được order line tham chiếu.
- `showtime` dùng `cancelled_at` cùng trạng thái event và các mốc thời gian để suy ra state. Khi truy vấn vận hành, lấy điều kiện theo use case thay vì tìm cột trạng thái cố định trong bảng suất.

## Migration Decision Matrix

Chạy preflight trên bản sao PostgreSQL đúng baseline trước khi thay image. Flyway chạy ở API, worker chỉ validate schema. Khi triển khai chung với Agent, PostgreSQL có hai schema và hai lịch sử migration.

| Database situation | Decision |
| --- | --- |
| PostgreSQL mới, có thể khởi tạo | Kiểm PostgreSQL 18 và quyền tạo/đọc extension `unaccent`, `pg_trgm`. Chạy API migrate trước worker; xác nhận baseline đạt version đích. |
| DB v1 đã có dữ liệu, chưa áp v2 reset | Migration `V20261119_1400__shared_schema_v2.sql` mặc định từ chối bảng public còn dữ liệu, với ngoại lệ kỹ thuật cho Flyway/ShedLock và các seat type seed được công nhận. Nếu chạy tiếp, nó drop/rebuild đối tượng public, giữ lịch sử Flyway. Cần kế hoạch chuyển dữ liệu hoặc cutover DB v2 riêng đã kiểm chứng. |
| DB v2 trước pricing redesign | `V20261125_1200` tạo `ticket_type`, `ticket_type_price`, backfill mapping, SKU và dòng đơn. Nếu lịch sử giá xung đột khi gộp hạng, migration dừng. |
| DB đang qua cleanup legacy pricing | `V20261125_1300` kiểm `event_zone` và mọi dòng order đã có ref mới, đối chiếu cả lịch sử giá, rồi gỡ cột/bảng legacy `sku_price`. Các phiên bản cũ đọc mô hình legacy có thể không tương thích. |
| DB có tài khoản cũ | `V20261125_1700` sửa schema phiên, `V20261125_1710` thêm thiết bị. Identity cleanup `V20261125_1800` khóa `user_account` và `otp_verification` bằng `ACCESS EXCLUSIVE`, chặn nếu Google account chưa xác minh, Admin active thiếu mật khẩu hoặc tài khoản đã xóa còn dữ liệu cá nhân theo preflight. |
| DB đã chạy auth cleanup | `V20261125_1900` thêm attendee profile. `V20261127_1400` thêm visibility. `V20261201_1200` thêm sales flag theo zone, cho phép hạng null và cập nhật trigger đồng bộ SKU. |
| Nâng schema Agent trên cùng cụm | Schema `agent` do Alembic quản lý. Lần bootstrap revision đầu cần quyền `CREATE` cấp database ngoài quyền schema. Sau bootstrap quản lý quyền và revision theo [System Deployment](../system/SYSTEM_DEPLOYMENT.md#local-integration). |

`allowDestructiveReset=true` dành cho DB có thể bỏ. Backup và restore của DB có giao dịch thật phải đi cùng đối soát order/payment/outbox và Agent execution. Xem [Backup and Recovery](../system/SYSTEM_DEPLOYMENT.md#backup-and-recovery).

### Read-only Checks on a Database Copy

Ví dụ so lịch sử Flyway và kiểm constraint/index theo schema sau migrate. Dùng DB copy đã chọn trong inventory môi trường. Câu query chỉ đọc metadata, tránh in dữ liệu buyer hay gateway raw.

```sql
SELECT installed_rank, version, description, success
FROM public.flyway_schema_history
ORDER BY installed_rank DESC
LIMIT 12;

SELECT tablename, indexname, indexdef
FROM pg_indexes
WHERE schemaname = 'public'
  AND indexname IN (
    'ticket_order_one_pending_uk',
    'payment_one_open_uk',
    'payment_gateway_log_one_success_uk',
    'ticket_seat_active_uk',
    'ticket_standing_seq_uk',
    'ticket_scan_one_ok_uk'
  )
ORDER BY tablename, indexname;

SELECT is_nullable, column_default
FROM information_schema.columns
WHERE table_schema = 'public'
  AND table_name = 'event_zone'
  AND column_name IN ('sales_enabled', 'ticket_type_id')
ORDER BY column_name;
```

Đối chiếu metadata với danh sách migration của image đích và thử smoke của [Backend Deployment](../DEPLOYMENT.md#post-deployment-verification). Nếu preflight/migration dừng, ghi nhận version và nguyên nhân trên DB copy để xử lý dữ liệu hoặc tương thích trước rollout.
