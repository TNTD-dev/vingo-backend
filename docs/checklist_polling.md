# Checklist chuyển luồng thanh toán sang polling + jitter

Phạm vi gồm `/orders/:orderId/checkout` và `/payment/vnpay-return`. Hai màn này sẽ dùng polling để theo dõi trạng thái đơn. Chat AI và chuông thông báo tiếp tục dùng SSE cho các sự kiện của chúng.

Chu kỳ đề xuất ban đầu là **20 giây**. Bài đo local với 10.000 đơn giả duy trì gần 500 lượt đọc đơn thành công mỗi giây ở mức tải tương đương qua hai lượt chạy. Cần đo lại trên môi trường gần production trước giờ mở bán.

## Cơ chế polling

- [x] Dùng chung logic theo dõi đơn cho checkout và trang quay về từ VNPay. Gọi `GET /api/v1/orders/{orderId}` qua hook API hiện có (`useOrderPolling` gọi `useGetOrder`, kèm `useGetPayment` khi bật `trackPayment` ở màn VNPay return).
- [x] Đọc đơn ngay khi mở trang hoặc quay về từ VNPay. Nếu đơn còn `PENDING`, thêm độ lệch ngẫu nhiên để rải lượt polling đầu của các tab trong cửa sổ 20 giây. Sau đó, đọc lại khoảng mỗi 20 giây.
- [x] Dừng polling khi rời trang, đổi đơn hoặc đơn rời trạng thái `PENDING` (hoặc giao dịch chuyển sang `FAILED`/`EXPIRED` trên trang VNPay return). Mỗi đơn chỉ có một lượt đọc đang chạy trong cùng một tab; nếu trùng lượt đọc đang chạy khác của cùng đơn thì tái sử dụng chung promise đó và tiếp tục đặt lịch sau khi hoàn tất.
- [x] Giãn khoảng chờ khi gặp lỗi mạng hoặc HTTP `429`. Tôn trọng `Retry-After` nếu API trả header này (kể cả khi trình duyệt phát sự kiện `online` trong thời gian chờ).
- [x] Gỡ `useMeStream()` khỏi hai màn thanh toán. Kiểm tra chuông thông báo vì nó cũng mở SSE và làm mới các query `/orders`. Giữ thông báo hoạt động và điều chỉnh phạm vi làm mới (`orderInvalidation: 'list'`) để sự kiện từ chuông không kích hoạt lần đọc trạng thái ngoài lịch polling của hai màn này.

## Giao diện và trạng thái

- [x] Khi API trả `PAID`, chuyển sang `/orders/:orderId/success`. Khi trả `NEEDS_REVIEW`, chuyển sang chi tiết đơn.
- [x] Hiển thị đúng trạng thái khi giao dịch thất bại, đơn hết hạn hoặc đã huỷ. Chỉ cho thử thanh toán lại khi đơn còn đủ điều kiện (`PENDING` và còn thời gian giữ ghế).
- [x] Giữ màn **Đang xác nhận thanh toán** trong lúc chờ. Sau khi đơn được xác nhận, kiểm tra dòng **Vé QR đang được phát hành** và việc hiển thị thẻ vé khi API trả về.
- [x] Kiểm tra `VNPAY_FRONTEND_RETURN_URL` trên môi trường triển khai trỏ tới route `/payment/vnpay-return` của frontend (`application.yml`, `deploy/.env.example`, `README.md`, `application-test.yml`).

## Kiểm thử trước khi triển khai

- [x] Dùng đồng hồ giả để kiểm tra lần đọc đầu, khoảng jitter, nhịp polling và điều kiện dừng. Kiểm tra tình huống request trước vẫn đang chạy khi đến lượt tiếp theo (cả lượt polling nội bộ lẫn lượt đọc trùng từ bên ngoài).
- [x] Kiểm thử kịch bản VNPay khi backend xác nhận trước và sau lúc khách quay về (gồm cả trường hợp lần đầu `payment = OPEN` rồi sau đó chuyển sang `FAILED` nhưng đơn vẫn `PENDING`). Kiểm tra thêm trường hợp mất mạng rồi kết nối lại, thanh toán thất bại, đơn hết hạn và vé chưa có trong lần tải đầu. *(Lưu ý: chạy kiểm tra xác nhận cuối với tài khoản VNPay Sandbox thật trên staging trước giờ mở bán).*
- [x] Kiểm tra chuông thông báo và chat AI vẫn nhận sự kiện SSE như dự kiến.
- [x] Chạy lại bài tải với nhiều phiên checkout bắt đầu cùng lúc (`OrderPollingLoadTest`). Đo số request theo từng giây, p95 của API và thời gian từ lúc backend ghi `PAID` đến lúc giao diện hiển thị thành công. Dùng các số đo này để chốt chu kỳ trước giờ mở bán.

### Kết quả đo tải local (`OrderPollingLoadTest`, PostgreSQL 18 + Spring Boot Tomcat)

Lệnh chạy lại trên môi trường staging/gần production:

```bash
./mvnw test -Dtest=OrderPollingLoadTest -Dvingo.benchmark.polling=true -Dvingo.benchmark.sessions=1000
```

Số đo với **1.000 phiên checkout khởi chạy đồng thời tại `t = 0`** (chu kỳ `20s` + jitter đầu `(0, 20s]`, 100% HTTP `200`, `0` lỗi kết nối):

- **Tổng request**: `3.376` request (`s00 = 1.008` lượt đọc đầu lúc mở trang; chu kỳ ổn định `s01..s20` và `s21..s40` rải đều trung bình **`49,1 RPS`**, dao động `39–60 RPS`, triệt tiêu hiện tượng dồn đỉnh lặp lại).
- **Độ trễ API `GET /api/v1/orders/{orderId}`**:
  - Giai đoạn polling ổn định (`s01+`): `p50 = 7,87 ms`, **`p95 = 14,62 ms`**, `p99 = 163,51 ms`.
  - Tính gộp cả đợt mở trang đồng thời 1.000 phiên tại `t = 0`: `p50 = 9,26 ms`, `p95 = 1.393,77 ms`.
- **Thời gian từ lúc backend ghi `PAID` đến lúc giao diện nhận `PAID`**:
  - Trung bình: **`10,18 giây`** (`10.177,5 ms`)
  - `p50`: **`10,16 giây`** (`10.162,9 ms`)
  - `p95`: **`19,17 giây`** (`19.165,0 ms`)
  - Cực đại: **`19,99 giây`** (`19.990,9 ms`)
