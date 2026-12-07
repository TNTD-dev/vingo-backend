# Backend API Reference

Tra cứu 107 operation trong OpenAPI 3.1.0, contract version `1.0.0`. Các path dưới đây tương đối với base path `/api/v1`. Kiểu dữ liệu và cấu trúc response dùng chung nằm trong [API Schemas](API_SCHEMAS.md).

## Request Conventions

- `Public` không yêu cầu phiên. `Authenticated` yêu cầu phiên hợp lệ và rule sở hữu theo từng operation. `ADMIN` yêu cầu quyền quản trị. Gửi session qua `Authorization: Bearer <session-token>` hoặc cookie `__Host-vingo_session`, tên cookie local HTTP là `vingo_session`. Browser dùng cookie khi ghi phải gửi Origin hợp lệ.
- Tiền là số nguyên VND, ngoại trừ `vnp_Amount` dùng đơn vị của VNPay. Các endpoint phân trang khai báo riêng cursor, limit và filter.
- JSON lỗi chuẩn dùng Problem Detail. Bảng response ghi các HTTP status và ví dụ trong contract của operation. Security filter, gateway và dependency có thể trả thêm lỗi ở runtime.
- Các endpoint Agent nội bộ và payload chi tiết của Chat SSE được mô tả trong [Agent Internal API](https://github.com/TNTD-dev/vingo-agent/blob/develop/docs/appendix/INTERNAL_API.md).

## Runtime Differences

| Operation | Checked-in contract | Implementation |
| --- | --- | --- |
| [createChatConversation](#createchatconversation) | HTTP `200`. | Backend chuyển tiếp status `201` của Agent. |
| [uploadChatFile](#uploadchatfile) | Khai báo định dạng ảnh. | Backend chấp nhận SVG, PNG, JPEG, WebP ở bước kiểm tra MIME. Agent hiện chỉ nhận SVG, các định dạng còn lại bị từ chối. |
| [loginWithGoogle](#loginwithgoogle) | Khai báo `POST /auth/google` trả `200 LoginResult`. | Controller hiện dùng default implementation của interface sinh từ contract, trả `501`. Đăng nhập Google thực tế dùng browser redirect `GET /auth/google`. |
| [reconcileOrder](#reconcileorder) | Khai báo thao tác reconcile theo đơn. | Controller hiện dùng default implementation của interface sinh từ contract, trả `501`. Worker reconcile chạy theo cơ chế riêng. |

## Runtime Endpoints

| Endpoint | Behavior |
| --- | --- |
| `GET /actuator/health`, `/actuator/health/liveness`, `/actuator/health/readiness` | Spring Actuator. API readiness là healthcheck của Compose/Caddy. Redis health indicator bị tắt. |
| `GET /actuator/info` | Actuator info. Spring Security cho truy cập route trên API process. |
| `GET /v3/api-docs`, `/swagger-ui.html` | Springdoc cho API process khi được bật theo cấu hình môi trường. |

## Operation Index

- [Chat](#chat) · 7 operations
- [Auth](#auth) · 10 operations
- [Me](#me) · 5 operations
- [Attendees](#attendees) · 5 operations
- [Realtime](#realtime) · 1 operations
- [Search](#search) · 7 operations
- [Booking](#booking) · 4 operations
- [Payment](#payment) · 4 operations
- [Tickets](#tickets) · 4 operations
- [Check-in](#check-in) · 2 operations
- [Admin Accounts](#admin-accounts) · 5 operations
- [Venue Imports](#venue-imports) · 11 operations
- [Admin Catalog](#admin-catalog) · 28 operations
- [Admin Workspace](#admin-workspace) · 1 operations
- [Admin Operations](#admin-operations) · 9 operations
- [Admin Reports](#admin-reports) · 2 operations
- [Venue Setup](#venue-setup) · 2 operations

## Chat

| Operation | Method | Path |
| --- | --- | --- |
| [`createChatConversation`](#createchatconversation) | `POST` | `/chat/conversations` |
| [`getChatConversation`](#getchatconversation) | `GET` | `/chat/conversations/{id}` |
| [`sendChatMessage`](#sendchatmessage) | `POST` | `/chat/conversations/{id}/messages` |
| [`confirmChatAction`](#confirmchataction) | `POST` | `/chat/actions/{action_id}/confirm` |
| [`rejectChatAction`](#rejectchataction) | `POST` | `/chat/actions/{action_id}/reject` |
| [`uploadChatFile`](#uploadchatfile) | `POST` | `/chat/uploads` |
| [`getChatTurn`](#getchatturn) | `GET` | `/chat/turns/{turn_id}` |

### createChatConversation

`POST /chat/conversations` · **Authenticated**

Tạo hội thoại theo role của phiên; trả {conversation_id, role}.
BUYER hoặc ADMIN đã đăng nhập. Proxy sang agent; agent kiểm quyền sở hữu hội thoại và tài nguyên.
Trả dữ liệu đã lọc từ agent, không lưu token phiên.

**Responses**

| Status | Content Type | Schema | Description | Example Codes | Headers |
| --- | --- | --- | --- | --- | --- |
| `200` | `application/json` | `object` | Thành công | — | — |
| `401` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | UNAUTHORIZED | `UNAUTHORIZED` | — |
| `403` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | FORBIDDEN | — | — |
| `429` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | RATE_LIMITED (kèm header Retry-After) | `RATE_LIMITED` | `Retry-After` · `integer` |
| `503` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | Dịch vụ ngoài không khả dụng (SERVICE_UNAVAILABLE). | `SERVICE_UNAVAILABLE` | — |

**`200` · `application/json`** · `object` · Additional properties `true`

**Response 200 · Example**

```json
{
  "conversation_id": "019aaa00-0000-7000-8000-000000000001",
  "role": "BUYER"
}
```

- `401` · `UNAUTHORIZED` · Thiếu phiên hoặc phiên không hợp lệ
- `429` · `RATE_LIMITED` · Quá nhiều yêu cầu
- `503` · `SERVICE_UNAVAILABLE` · Dịch vụ không khả dụng

### getChatConversation

`GET /chat/conversations/{id}` · **Authenticated**

Lấy lịch sử tin nhắn, block đã lọc và đề xuất PENDING của hội thoại thuộc user.
BUYER hoặc ADMIN đã đăng nhập. Proxy sang agent; agent kiểm quyền sở hữu hội thoại và tài nguyên.
Trả dữ liệu đã lọc từ agent, không lưu token phiên.

| Parameter | Location | Type | Required | Constraints | Description |
| --- | --- | --- | --- | --- | --- |
| `id` | path | `string (uuid)` | Có | — | — |

**Responses**

| Status | Content Type | Schema | Description | Example Codes | Headers |
| --- | --- | --- | --- | --- | --- |
| `200` | `application/json` | `object` | Thành công | — | — |
| `400` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | VALIDATION_ERROR | `VALIDATION_ERROR` | — |
| `401` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | UNAUTHORIZED | `UNAUTHORIZED` | — |
| `404` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | NOT_FOUND | — | — |
| `429` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | RATE_LIMITED (kèm header Retry-After) | `RATE_LIMITED` | `Retry-After` · `integer` |
| `503` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | Dịch vụ ngoài không khả dụng (SERVICE_UNAVAILABLE). | `SERVICE_UNAVAILABLE` | — |

**`200` · `application/json`** · `object` · Additional properties `true`

**Response 200 · Example**

```json
{
  "messages": [],
  "blocks": [],
  "pending_actions": []
}
```

- `400` · `VALIDATION_ERROR` · Dữ liệu không hợp lệ
- `401` · `UNAUTHORIZED` · Thiếu phiên hoặc phiên không hợp lệ
- `429` · `RATE_LIMITED` · Quá nhiều yêu cầu
- `503` · `SERVICE_UNAVAILABLE` · Dịch vụ không khả dụng

### sendChatMessage

`POST /chat/conversations/{id}/messages` · **Authenticated**

Gửi tin nhắn (tối đa 4000 ký tự), lựa chọn Ref và visible_action đang hiện; command_id nhận diện lượt gửi trùng.
Người mua có thể gửi `selection_lines` để chọn ghế và vé đứng ở nhiều khu trên sơ đồ trong cùng tin nhắn.
BUYER hoặc ADMIN đã đăng nhập. Proxy sang agent; agent kiểm quyền sở hữu hội thoại và tài nguyên.
Stream nguyên sự kiện turn.started, progress, text.delta, text.reset, block, notice, turn.completed hoặc turn.failed; mỗi sự kiện có turn_id và seq. Lấy turn khi mất kết nối.

| Parameter | Location | Type | Required | Constraints | Description |
| --- | --- | --- | --- | --- | --- |
| `id` | path | `string (uuid)` | Có | — | — |

**Request Body**

Bắt buộc.

`application/json` · [`ChatMessageRequest`](API_SCHEMAS.md#chatmessagerequest)

**Responses**

| Status | Content Type | Schema | Description | Example Codes | Headers |
| --- | --- | --- | --- | --- | --- |
| `200` | `text/event-stream` | [`ChatStream`](API_SCHEMAS.md#chatstream) | Thành công | — | — |
| `400` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | VALIDATION_ERROR | `VALIDATION_ERROR` | — |
| `401` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | UNAUTHORIZED | `UNAUTHORIZED` | — |
| `404` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | NOT_FOUND | — | — |
| `429` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | RATE_LIMITED (kèm header Retry-After) | `RATE_LIMITED` | `Retry-After` · `integer` |
| `413` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | PAYLOAD_TOO_LARGE - vượt giới hạn file/request/session | `PAYLOAD_TOO_LARGE` | — |
| `503` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | Dịch vụ ngoài không khả dụng (SERVICE_UNAVAILABLE). | `SERVICE_UNAVAILABLE` | — |
| `409` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | Turn đang chạy hoặc đề xuất không còn chờ xác nhận | `TURN_IN_PROGRESS`<br>`ACTION_NOT_PENDING` | — |

- `400` · `VALIDATION_ERROR` · Dữ liệu không hợp lệ
- `401` · `UNAUTHORIZED` · Thiếu phiên hoặc phiên không hợp lệ
- `429` · `RATE_LIMITED` · Quá nhiều yêu cầu
- `413` · `PAYLOAD_TOO_LARGE` · Tổng file nguồn của phiên vượt 40 MiB.
- `503` · `SERVICE_UNAVAILABLE` · Dịch vụ không khả dụng
- `409` · `TURN_IN_PROGRESS` · Turn đang chạy
- `409` · `ACTION_NOT_PENDING` · Đề xuất đã thay đổi

### confirmChatAction

`POST /chat/actions/{action_id}/confirm` · **Authenticated**

Xác nhận đúng version của đề xuất đã lưu bằng command_id; buyer dành cho form thanh toán, confirm_phrase dành cho thao tác cần gõ lại tên.
BUYER hoặc ADMIN đã đăng nhập. Proxy sang agent; agent kiểm quyền sở hữu hội thoại và tài nguyên.
Stream nguyên sự kiện turn.started, progress, text.delta, text.reset, block, notice, turn.completed hoặc turn.failed; mỗi sự kiện có turn_id và seq. Lấy turn khi mất kết nối.

| Parameter | Location | Type | Required | Constraints | Description |
| --- | --- | --- | --- | --- | --- |
| `action_id` | path | `string (uuid)` | Có | — | — |

**Request Body**

Bắt buộc.

`application/json` · [`ChatConfirmRequest`](API_SCHEMAS.md#chatconfirmrequest)

**Responses**

| Status | Content Type | Schema | Description | Example Codes | Headers |
| --- | --- | --- | --- | --- | --- |
| `200` | `text/event-stream` | [`ChatStream`](API_SCHEMAS.md#chatstream) | Thành công | — | — |
| `400` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | VALIDATION_ERROR | `VALIDATION_ERROR` | — |
| `401` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | UNAUTHORIZED | `UNAUTHORIZED` | — |
| `403` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | FORBIDDEN | — | — |
| `404` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | NOT_FOUND | — | — |
| `429` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | RATE_LIMITED (kèm header Retry-After) | `RATE_LIMITED` | `Retry-After` · `integer` |
| `503` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | Dịch vụ ngoài không khả dụng (SERVICE_UNAVAILABLE). | `SERVICE_UNAVAILABLE` | — |
| `409` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | Turn đang chạy hoặc đề xuất không còn chờ xác nhận | `TURN_IN_PROGRESS`<br>`ACTION_NOT_PENDING` | — |

- `400` · `VALIDATION_ERROR` · Dữ liệu không hợp lệ
- `401` · `UNAUTHORIZED` · Thiếu phiên hoặc phiên không hợp lệ
- `429` · `RATE_LIMITED` · Quá nhiều yêu cầu
- `503` · `SERVICE_UNAVAILABLE` · Dịch vụ không khả dụng
- `409` · `TURN_IN_PROGRESS` · Turn đang chạy
- `409` · `ACTION_NOT_PENDING` · Đề xuất đã thay đổi

### rejectChatAction

`POST /chat/actions/{action_id}/reject` · **Authenticated**

Từ chối đúng version của đề xuất đang chờ; command_id chống thực thi trùng tại agent; trả {state}.
BUYER hoặc ADMIN đã đăng nhập. Proxy sang agent; agent kiểm quyền sở hữu hội thoại và tài nguyên.
Trả dữ liệu đã lọc từ agent, không lưu token phiên.

| Parameter | Location | Type | Required | Constraints | Description |
| --- | --- | --- | --- | --- | --- |
| `action_id` | path | `string (uuid)` | Có | — | — |

**Request Body**

Bắt buộc.

`application/json` · [`ChatRejectRequest`](API_SCHEMAS.md#chatrejectrequest)

**Responses**

| Status | Content Type | Schema | Description | Example Codes | Headers |
| --- | --- | --- | --- | --- | --- |
| `200` | `application/json` | `object` | Thành công | — | — |
| `400` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | VALIDATION_ERROR | `VALIDATION_ERROR` | — |
| `401` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | UNAUTHORIZED | `UNAUTHORIZED` | — |
| `404` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | NOT_FOUND | — | — |
| `429` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | RATE_LIMITED (kèm header Retry-After) | `RATE_LIMITED` | `Retry-After` · `integer` |
| `503` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | Dịch vụ ngoài không khả dụng (SERVICE_UNAVAILABLE). | `SERVICE_UNAVAILABLE` | — |
| `409` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | ACTION_NOT_PENDING - đề xuất đã bị thay, đã xử lý hoặc sai version | `ACTION_NOT_PENDING` | — |

**`200` · `application/json`** · `object` · Additional properties `true`

**Response 200 · Example**

```json
{
  "state": "REJECTED"
}
```

- `400` · `VALIDATION_ERROR` · Dữ liệu không hợp lệ
- `401` · `UNAUTHORIZED` · Thiếu phiên hoặc phiên không hợp lệ
- `429` · `RATE_LIMITED` · Quá nhiều yêu cầu
- `503` · `SERVICE_UNAVAILABLE` · Dịch vụ không khả dụng
- `409` · `ACTION_NOT_PENDING` · Đề xuất đã thay đổi

### uploadChatFile

`POST /chat/uploads` · **Authenticated**

Tải đúng một SVG hoặc ảnh poster PNG/JPEG/WebP tối đa 10 MiB; trả {upload_id, kind, size}.
BUYER hoặc ADMIN đã đăng nhập. Proxy sang agent; agent kiểm quyền sở hữu hội thoại và tài nguyên.
Trả dữ liệu đã lọc từ agent, không lưu token phiên.

**Request Body**

Bắt buộc.

`multipart/form-data` · `object`

| Field | Type | Required | Constraints | Description |
| --- | --- | --- | --- | --- |
| `file` | `string (binary)` | Có | — | Một SVG hoặc ảnh poster tối đa 10 MiB |

**Responses**

| Status | Content Type | Schema | Description | Example Codes | Headers |
| --- | --- | --- | --- | --- | --- |
| `200` | `application/json` | `object` | Thành công | — | — |
| `400` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | VALIDATION_ERROR | `VALIDATION_ERROR` | — |
| `401` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | UNAUTHORIZED | `UNAUTHORIZED` | — |
| `415` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | UNSUPPORTED_MEDIA_TYPE - chỉ nhận SVG, PNG, JPEG, WebP | `UNSUPPORTED_MEDIA_TYPE` | — |
| `429` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | RATE_LIMITED (kèm header Retry-After) | `RATE_LIMITED` | `Retry-After` · `integer` |
| `413` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | PAYLOAD_TOO_LARGE - vượt giới hạn file/request/session | `PAYLOAD_TOO_LARGE` | — |
| `503` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | Dịch vụ ngoài không khả dụng (SERVICE_UNAVAILABLE). | `SERVICE_UNAVAILABLE` | — |

**`200` · `application/json`** · `object` · Additional properties `true`

**Response 200 · Example**

```json
{
  "upload_id": "019aaa00-0000-7000-8000-000000000002",
  "kind": "SVG",
  "size": 1024
}
```

- `400` · `VALIDATION_ERROR` · Dữ liệu không hợp lệ
- `401` · `UNAUTHORIZED` · Thiếu phiên hoặc phiên không hợp lệ
- `415` · `UNSUPPORTED_MEDIA_TYPE` · Định dạng không hỗ trợ
- `429` · `RATE_LIMITED` · Quá nhiều yêu cầu
- `413` · `PAYLOAD_TOO_LARGE` · Tổng file nguồn của phiên vượt 40 MiB.
- `503` · `SERVICE_UNAVAILABLE` · Dịch vụ không khả dụng

### getChatTurn

`GET /chat/turns/{turn_id}` · **Authenticated**

Lấy {state, text, blocks} cuối cùng của turn thuộc user để khôi phục khi mất SSE.
BUYER hoặc ADMIN đã đăng nhập. Proxy sang agent; agent kiểm quyền sở hữu hội thoại và tài nguyên.
Trả dữ liệu đã lọc từ agent, không lưu token phiên.

| Parameter | Location | Type | Required | Constraints | Description |
| --- | --- | --- | --- | --- | --- |
| `turn_id` | path | `string (uuid)` | Có | — | — |

**Responses**

| Status | Content Type | Schema | Description | Example Codes | Headers |
| --- | --- | --- | --- | --- | --- |
| `200` | `application/json` | `object` | Thành công | — | — |
| `400` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | VALIDATION_ERROR | `VALIDATION_ERROR` | — |
| `401` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | UNAUTHORIZED | `UNAUTHORIZED` | — |
| `404` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | NOT_FOUND | — | — |
| `429` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | RATE_LIMITED (kèm header Retry-After) | `RATE_LIMITED` | `Retry-After` · `integer` |
| `503` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | Dịch vụ ngoài không khả dụng (SERVICE_UNAVAILABLE). | `SERVICE_UNAVAILABLE` | — |

**`200` · `application/json`** · `object` · Additional properties `true`

**Response 200 · Example**

```json
{
  "state": "COMPLETED",
  "text": "Xin chào",
  "blocks": []
}
```

- `400` · `VALIDATION_ERROR` · Dữ liệu không hợp lệ
- `401` · `UNAUTHORIZED` · Thiếu phiên hoặc phiên không hợp lệ
- `429` · `RATE_LIMITED` · Quá nhiều yêu cầu
- `503` · `SERVICE_UNAVAILABLE` · Dịch vụ không khả dụng

## Auth

| Operation | Method | Path |
| --- | --- | --- |
| [`register`](#register) | `POST` | `/auth/register` |
| [`verifyOtp`](#verifyotp) | `POST` | `/auth/otp/verify` |
| [`resendOtp`](#resendotp) | `POST` | `/auth/otp/resend` |
| [`login`](#login) | `POST` | `/auth/login` |
| [`loginWithGoogle`](#loginwithgoogle) | `POST` | `/auth/google` |
| [`startGoogleLogin`](#startgooglelogin) | `GET` | `/auth/google` |
| [`completeGoogleLogin`](#completegooglelogin) | `GET` | `/auth/oauth2/callback/google` |
| [`logout`](#logout) | `POST` | `/auth/logout` |
| [`forgotPassword`](#forgotpassword) | `POST` | `/auth/password/forgot` |
| [`resetPassword`](#resetpassword) | `POST` | `/auth/password/reset` |

### register

`POST /auth/register` · **Public**

**Đăng ký, tạo user UNVERIFIED và gửi OTP email**

Tạo tài khoản bằng email. Số điện thoại được lưu làm thông tin liên hệ và có thể dùng chung.

**Request Body**

Bắt buộc.

`application/json` · [`RegisterRequest`](API_SCHEMAS.md#registerrequest)

**Responses**

| Status | Content Type | Schema | Description | Example Codes | Headers |
| --- | --- | --- | --- | --- | --- |
| `201` | `application/json` | [`OtpSession`](API_SCHEMAS.md#otpsession) | Đã gửi OTP | — | — |
| `400` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | VALIDATION_ERROR | `VALIDATION_ERROR` | — |
| `409` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | Email đã tồn tại (EMAIL_TAKEN) | `EMAIL_TAKEN` | — |

- `400` · `VALIDATION_ERROR` · Dữ liệu không hợp lệ
- `409` · `EMAIL_TAKEN` · Email đã tồn tại

### verifyOtp

`POST /auth/otp/verify` · **Public**

**Xác thực OTP, kích hoạt tài khoản và mở phiên**

Đặt cookie phiên HttpOnly sau khi xác minh email.

**Request Body**

Bắt buộc.

`application/json` · `object`

| Field | Type | Required | Constraints | Description |
| --- | --- | --- | --- | --- |
| `otp_session_id` | `string (uuid)` | Có | — | — |
| `otp` | `string` | Có | Pattern `"^[0-9]{6}$"` | — |

**Responses**

| Status | Content Type | Schema | Description | Example Codes | Headers |
| --- | --- | --- | --- | --- | --- |
| `200` | `application/json` | [`LoginResult`](API_SCHEMAS.md#loginresult) | Thành công, trả cookie phiên HttpOnly | — | `Set-Cookie` · `string`<br>`Cache-Control` · `string` |
| `400` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | OTP sai hoặc hết hạn (OTP_INVALID, OTP_EXPIRED, OTP_TOO_MANY_ATTEMPTS) | — | — |

### resendOtp

`POST /auth/otp/resend` · **Public**

**Gửi lại OTP**

Gửi lại thành công trả phiên mới và vô hiệu phiên cũ. Dùng otp_session_id mới để xác minh. Phiên sai trả OTP_INVALID, vượt cooldown hoặc hạn mức trả RATE_LIMITED, gửi email lỗi trả SERVICE_UNAVAILABLE.

**Request Body**

Bắt buộc.

`application/json` · `object`

| Field | Type | Required | Constraints | Description |
| --- | --- | --- | --- | --- |
| `otp_session_id` | `string (uuid)` | Có | — | — |

**Responses**

| Status | Content Type | Schema | Description | Example Codes | Headers |
| --- | --- | --- | --- | --- | --- |
| `202` | `application/json` | [`OtpSession`](API_SCHEMAS.md#otpsession) | Đã gửi lại | — | — |
| `400` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | Phiên OTP không hợp lệ hoặc đã dùng. | `OTP_INVALID` | — |
| `503` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | Dịch vụ gửi email tạm thời không khả dụng. | `SERVICE_UNAVAILABLE` | — |
| `429` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | RATE_LIMITED (kèm header Retry-After) | `RATE_LIMITED` | `Retry-After` · `integer` |

- `400` · `OTP_INVALID` · Phiên OTP không hợp lệ
- `503` · `SERVICE_UNAVAILABLE` · Lỗi gửi email
- `429` · `RATE_LIMITED` · Quá nhiều yêu cầu

### login

`POST /auth/login` · **Public**

**Đăng nhập bằng email và mật khẩu**

Tra tài khoản theo email, không phân biệt hoa thường. Định danh không phải email hoặc sai mật khẩu đều trả 401 INVALID_CREDENTIALS.

**Request Body**

Bắt buộc.

`application/json` · `object`

| Field | Type | Required | Constraints | Description |
| --- | --- | --- | --- | --- |
| `identifier` | `string` | Có | — | Email đăng nhập |
| `password` | `string (password)` | Có | — | — |

**Responses**

| Status | Content Type | Schema | Description | Example Codes | Headers |
| --- | --- | --- | --- | --- | --- |
| `200` | `application/json` | [`LoginResult`](API_SCHEMAS.md#loginresult) | Thành công, trả cookie phiên HttpOnly | — | `Set-Cookie` · `string`<br>`Cache-Control` · `string` |
| `401` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | Sai thông tin (INVALID_CREDENTIALS) | `INVALID_CREDENTIALS` | — |
| `423` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | Tài khoản bị khoá tạm vì sai nhiều lần (ACCOUNT_LOCKED) | — | — |

- `401` · `INVALID_CREDENTIALS` · Email hoặc mật khẩu không đúng

### loginWithGoogle

`POST /auth/google` · **Public**

**Đăng nhập bằng Google id_token (tạo user ACTIVE nếu chưa có)**

**Request Body**

Bắt buộc.

`application/json` · `object`

| Field | Type | Required | Constraints | Description |
| --- | --- | --- | --- | --- |
| `id_token` | `string` | Có | — | — |

**Responses**

| Status | Content Type | Schema | Description | Example Codes | Headers |
| --- | --- | --- | --- | --- | --- |
| `200` | `application/json` | [`LoginResult`](API_SCHEMAS.md#loginresult) | Thành công, trả cookie phiên HttpOnly | — | `Set-Cookie` · `string`<br>`Cache-Control` · `string` |
| `401` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | UNAUTHORIZED | `UNAUTHORIZED` | — |

- `401` · `UNAUTHORIZED` · Thiếu phiên hoặc phiên không hợp lệ

### startGoogleLogin

`GET /auth/google` · **Public**

**Bắt đầu đăng nhập Google**

Mở đường dẫn bằng trình duyệt để chuyển tới Google. Google sẽ gọi callback đã đăng ký.

**Responses**

| Status | Content Type | Schema | Description | Example Codes | Headers |
| --- | --- | --- | --- | --- | --- |
| `302` | — | — | Chuyển hướng tới Google | — | — |
| `404` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | Đăng nhập Google chưa được bật | `NOT_FOUND` | — |
| `429` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | Vượt giới hạn bắt đầu đăng nhập Google theo IP | `RATE_LIMITED` | `Retry-After` · `integer` |
| `503` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | Kho giới hạn tần suất tạm thời không khả dụng | `SERVICE_UNAVAILABLE` | — |

- `404` · `NOT_FOUND` · Đăng nhập Google chưa được bật
- `429` · `RATE_LIMITED` · Thử lại sau 20 giây
- `503` · `SERVICE_UNAVAILABLE` · Tạm thời không thể bắt đầu đăng nhập Google

### completeGoogleLogin

`GET /auth/oauth2/callback/google` · **Public**

**Nhận callback từ Google**

Spring Security xử lý callback. Thành công đặt cookie phiên HttpOnly và chuyển về web với google_login=created hoặc google_login=success. Thất bại chuyển về web với google_login=failed hoặc google_login=email_taken.

**Responses**

| Status | Content Type | Schema | Description | Example Codes | Headers |
| --- | --- | --- | --- | --- | --- |
| `302` | — | — | Chuyển hướng về web | — | — |
| `404` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | Đăng nhập Google chưa được bật | `NOT_FOUND` | — |

- `404` · `NOT_FOUND` · Đăng nhập Google chưa được bật

### logout

`POST /auth/logout` · **Authenticated**

**Đăng xuất phiên hiện tại hoặc tất cả thiết bị**

Thu hồi phiên hiện tại hoặc mọi phiên của mình và xoá cookie.

**Request Body**

Tùy chọn.

`application/json` · `object`

| Field | Type | Required | Constraints | Description |
| --- | --- | --- | --- | --- |
| `all_devices` | `boolean` | Không | Mặc định `false` | — |

**Responses**

| Status | Content Type | Schema | Description | Example Codes | Headers |
| --- | --- | --- | --- | --- | --- |
| `204` | — | — | Đã thu hồi phiên | — | — |
| `401` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | Thiếu phiên hoặc phiên không hợp lệ | `UNAUTHORIZED` | — |

- `401` · `UNAUTHORIZED` · Thiếu phiên hoặc phiên không hợp lệ

### forgotPassword

`POST /auth/password/forgot` · **Public**

**Yêu cầu OTP đặt lại mật khẩu (luôn trả 202 để không lộ email tồn tại)**

**Request Body**

Bắt buộc.

`application/json` · `object`

| Field | Type | Required | Constraints | Description |
| --- | --- | --- | --- | --- |
| `email` | `string (email)` | Có | — | — |

**Responses**

| Status | Content Type | Schema | Description | Example Codes | Headers |
| --- | --- | --- | --- | --- | --- |
| `202` | `application/json` | [`OtpSession`](API_SCHEMAS.md#otpsession) | Nếu email tồn tại, OTP đã được gửi | — | — |

### resetPassword

`POST /auth/password/reset` · **Public**

**Đặt mật khẩu mới bằng OTP, thu hồi mọi phiên**

**Request Body**

Bắt buộc.

`application/json` · `object`

| Field | Type | Required | Constraints | Description |
| --- | --- | --- | --- | --- |
| `otp_session_id` | `string (uuid)` | Có | — | — |
| `otp` | `string` | Có | Pattern `"^[0-9]{6}$"` | — |
| `new_password` | `string` | Có | Min length `8` | — |

**Responses**

| Status | Content Type | Schema | Description | Example Codes | Headers |
| --- | --- | --- | --- | --- | --- |
| `204` | — | — | Đã đổi mật khẩu | — | — |
| `400` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | VALIDATION_ERROR | `VALIDATION_ERROR` | — |

- `400` · `VALIDATION_ERROR` · Dữ liệu không hợp lệ

## Me

| Operation | Method | Path |
| --- | --- | --- |
| [`getMe`](#getme) | `GET` | `/me` |
| [`updateMe`](#updateme) | `PATCH` | `/me` |
| [`deleteMe`](#deleteme) | `DELETE` | `/me` |
| [`listSessions`](#listsessions) | `GET` | `/me/sessions` |
| [`deleteSession`](#deletesession) | `DELETE` | `/me/sessions/{session_id}` |

### getMe

`GET /me` · **Authenticated**

**Thông tin tài khoản hiện tại**

**Responses**

| Status | Content Type | Schema | Description | Example Codes | Headers |
| --- | --- | --- | --- | --- | --- |
| `200` | `application/json` | [`User`](API_SCHEMAS.md#user) | OK | — | — |

### updateMe

`PATCH /me` · **Authenticated**

**Sửa tên, số điện thoại hoặc đổi mật khẩu**

Cập nhật hồ sơ của tài khoản hiện tại. Số điện thoại liên hệ có thể trùng với tài khoản khác. Đổi mật khẩu thay token trong cookie hiện tại, giữ nguyên hạn phiên ban đầu và thu hồi các phiên khác.

**Request Body**

Bắt buộc.

`application/json` · `object`

| Field | Type | Required | Constraints | Description |
| --- | --- | --- | --- | --- |
| `full_name` | `string` | Không | — | — |
| `phone` | `string` | Không | — | — |
| `current_password` | `string` | Không | — | — |
| `new_password` | `string` | Không | Min length `8` | — |

**Responses**

| Status | Content Type | Schema | Description | Example Codes | Headers |
| --- | --- | --- | --- | --- | --- |
| `200` | `application/json` | [`User`](API_SCHEMAS.md#user) | OK | — | — |
| `400` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | VALIDATION_ERROR | `VALIDATION_ERROR` | — |

- `400` · `VALIDATION_ERROR` · Dữ liệu không hợp lệ

### deleteMe

`DELETE /me` · **Authenticated**

**Xoá tài khoản (soft-delete) và thu hồi mọi phiên**

**Responses**

| Status | Content Type | Schema | Description | Example Codes | Headers |
| --- | --- | --- | --- | --- | --- |
| `204` | — | — | Đã xoá | — | — |
| `409` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | Không thể xóa ADMIN hoạt động cuối cùng (ACTION_STATE_INVALID). | `ACTION_STATE_INVALID` | — |

- `409` · `ACTION_STATE_INVALID` · Không thể xóa ADMIN hoạt động cuối cùng.

### listSessions

`GET /me/sessions` · **Authenticated**

Liệt kê các phiên còn hiệu lực của mình, theo lần hoạt động gần nhất.

**Responses**

| Status | Content Type | Schema | Description | Example Codes | Headers |
| --- | --- | --- | --- | --- | --- |
| `200` | `application/json` | `array` · [`SessionInfo`](API_SCHEMAS.md#sessioninfo) | Các thiết bị đang đăng nhập | — | — |
| `401` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | UNAUTHORIZED | `UNAUTHORIZED` | — |

**`200` · `application/json`** · `array` · [`SessionInfo`](API_SCHEMAS.md#sessioninfo)

- `401` · `UNAUTHORIZED` · Thiếu phiên hoặc phiên không hợp lệ

### deleteSession

`DELETE /me/sessions/{session_id}` · **Authenticated**

Thu hồi một phiên của mình. Xóa cookie khi thu hồi phiên hiện tại.

| Parameter | Location | Type | Required | Constraints | Description |
| --- | --- | --- | --- | --- | --- |
| `session_id` | path | `string (uuid)` | Có | — | — |

**Responses**

| Status | Content Type | Schema | Description | Example Codes | Headers |
| --- | --- | --- | --- | --- | --- |
| `204` | — | — | Đã thu hồi phiên | — | — |
| `401` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | UNAUTHORIZED | `UNAUTHORIZED` | — |
| `403` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | FORBIDDEN | — | — |
| `404` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | NOT_FOUND | — | — |

- `401` · `UNAUTHORIZED` · Thiếu phiên hoặc phiên không hợp lệ

## Attendees

| Operation | Method | Path |
| --- | --- | --- |
| [`listAttendees`](#listattendees) | `GET` | `/me/attendees` |
| [`createAttendee`](#createattendee) | `POST` | `/me/attendees` |
| [`getAttendee`](#getattendee) | `GET` | `/me/attendees/{id}` |
| [`replaceAttendee`](#replaceattendee) | `PUT` | `/me/attendees/{id}` |
| [`deleteAttendee`](#deleteattendee) | `DELETE` | `/me/attendees/{id}` |

### listAttendees

`GET /me/attendees` · **Authenticated**

Liệt kê hồ sơ người đi xem của tài khoản đang đăng nhập, từ cũ đến mới.

**Responses**

| Status | Content Type | Schema | Description | Example Codes | Headers |
| --- | --- | --- | --- | --- | --- |
| `200` | `application/json` | `array` · [`AttendeeProfile`](API_SCHEMAS.md#attendeeprofile) | Tối đa 20 hồ sơ của mình. | — | `Cache-Control` · `string` |
| `401` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | UNAUTHORIZED | `UNAUTHORIZED` | — |

**`200` · `application/json`** · `array` · [`AttendeeProfile`](API_SCHEMAS.md#attendeeprofile)

- `401` · `UNAUTHORIZED` · Thiếu phiên hoặc phiên không hợp lệ

### createAttendee

`POST /me/attendees` · **Authenticated**

Lưu hồ sơ người đi xem vào sổ của mình để điền sẵn thông tin người nhận vé.

**Request Body**

Bắt buộc.

`application/json` · [`AttendeeRequest`](API_SCHEMAS.md#attendeerequest)

**Responses**

| Status | Content Type | Schema | Description | Example Codes | Headers |
| --- | --- | --- | --- | --- | --- |
| `201` | `application/json` | [`AttendeeProfile`](API_SCHEMAS.md#attendeeprofile) | Đã tạo hồ sơ. | — | `Cache-Control` · `string` |
| `400` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | VALIDATION_ERROR | `VALIDATION_ERROR` | — |
| `401` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | UNAUTHORIZED | `UNAUTHORIZED` | — |
| `403` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | FORBIDDEN | — | — |
| `409` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | Tài khoản đã có 20 hồ sơ. | `ACTION_STATE_INVALID` | — |

- `400` · `VALIDATION_ERROR` · Dữ liệu không hợp lệ
- `401` · `UNAUTHORIZED` · Thiếu phiên hoặc phiên không hợp lệ
- `409` · `ACTION_STATE_INVALID` · Mỗi tài khoản được lưu tối đa 20 hồ sơ người đi xem.

### getAttendee

`GET /me/attendees/{id}` · **Authenticated**

Đọc một hồ sơ của mình. Trả 404 khi hồ sơ không tồn tại hoặc thuộc tài khoản khác.

| Parameter | Location | Type | Required | Constraints | Description |
| --- | --- | --- | --- | --- | --- |
| `id` | path | `string (uuid)` | Có | — | — |

**Responses**

| Status | Content Type | Schema | Description | Example Codes | Headers |
| --- | --- | --- | --- | --- | --- |
| `200` | `application/json` | [`AttendeeProfile`](API_SCHEMAS.md#attendeeprofile) | Hồ sơ người đi xem. | — | `Cache-Control` · `string` |
| `400` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | VALIDATION_ERROR | `VALIDATION_ERROR` | — |
| `401` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | UNAUTHORIZED | `UNAUTHORIZED` | — |
| `404` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | NOT_FOUND | — | — |

- `400` · `VALIDATION_ERROR` · Dữ liệu không hợp lệ
- `401` · `UNAUTHORIZED` · Thiếu phiên hoặc phiên không hợp lệ

### replaceAttendee

`PUT /me/attendees/{id}` · **Authenticated**

Thay toàn bộ thông tin hồ sơ của mình. Bỏ qua email hoặc phone sẽ xoá giá trị cũ.

| Parameter | Location | Type | Required | Constraints | Description |
| --- | --- | --- | --- | --- | --- |
| `id` | path | `string (uuid)` | Có | — | — |

**Request Body**

Bắt buộc.

`application/json` · [`AttendeeRequest`](API_SCHEMAS.md#attendeerequest)

**Responses**

| Status | Content Type | Schema | Description | Example Codes | Headers |
| --- | --- | --- | --- | --- | --- |
| `200` | `application/json` | [`AttendeeProfile`](API_SCHEMAS.md#attendeeprofile) | Hồ sơ người đi xem. | — | `Cache-Control` · `string` |
| `400` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | VALIDATION_ERROR | `VALIDATION_ERROR` | — |
| `401` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | UNAUTHORIZED | `UNAUTHORIZED` | — |
| `403` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | FORBIDDEN | — | — |
| `404` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | NOT_FOUND | — | — |

- `400` · `VALIDATION_ERROR` · Dữ liệu không hợp lệ
- `401` · `UNAUTHORIZED` · Thiếu phiên hoặc phiên không hợp lệ

### deleteAttendee

`DELETE /me/attendees/{id}` · **Authenticated**

Xoá vĩnh viễn một hồ sơ người đi xem khỏi sổ của mình.

| Parameter | Location | Type | Required | Constraints | Description |
| --- | --- | --- | --- | --- | --- |
| `id` | path | `string (uuid)` | Có | — | — |

**Responses**

| Status | Content Type | Schema | Description | Example Codes | Headers |
| --- | --- | --- | --- | --- | --- |
| `204` | — | — | Đã xoá hồ sơ. | — | `Cache-Control` · `string` |
| `400` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | VALIDATION_ERROR | `VALIDATION_ERROR` | — |
| `401` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | UNAUTHORIZED | `UNAUTHORIZED` | — |
| `403` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | FORBIDDEN | — | — |
| `404` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | NOT_FOUND | — | — |

- `400` · `VALIDATION_ERROR` · Dữ liệu không hợp lệ
- `401` · `UNAUTHORIZED` · Thiếu phiên hoặc phiên không hợp lệ

## Realtime

| Operation | Method | Path |
| --- | --- | --- |
| [`streamMyEvents`](#streammyevents) | `GET` | `/me/stream` |

### streamMyEvents

`GET /me/stream` · **Authenticated**

**Server-Sent Events cho người dùng hiện tại**

Sự kiện: order.held, order.paid, order.expired, order.needs_review, payment.failed,
ticket.issued. Chỉ nhận sự kiện của chính người dùng đang đăng nhập.
Trình duyệt dùng cookie phiên, client khác có thể gửi Bearer. Không đưa token lên query string.
Nối lại kèm header Last-Event-ID để phát lại sự kiện trong cửa sổ 5 phút, có độ lùi 10 giây:
sự kiện có thể trùng, client tự khử trùng theo id; không phát lại chính id đã gửi trong header.
Last-Event-ID hỏng, không phải UUID, không tồn tại, của người khác hoặc quá 5 phút
đều không gây lỗi: phát lại toàn bộ cửa sổ 5 phút của chính người dùng.
Không gửi Last-Event-ID thì không phát lại (sự kiện commit sát lúc kết nối vẫn có thể tới);
client mở stream trước rồi mới tải trạng thái hiện tại bằng REST.
Server gửi SSE comment ping khoảng mỗi 20 giây để giữ kết nối.
Stream đóng sau tối đa 15 phút, khi phiên hết hạn hoặc khi mở quá 5 kết nối cùng user (đóng kết nối cũ nhất);
client nối lại, dùng token mới nếu token đã hết hạn.

| Parameter | Location | Type | Required | Constraints | Description |
| --- | --- | --- | --- | --- | --- |
| `Last-Event-ID` | header | `string` | Không | — | Id sự kiện cuối client đã nhận. |

**Responses**

| Status | Content Type | Schema | Description | Example Codes | Headers |
| --- | --- | --- | --- | --- | --- |
| `200` | `text/event-stream` | [`StreamEvent`](API_SCHEMAS.md#streamevent) | Luồng SSE | — | — |
| `401` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | UNAUTHORIZED | `UNAUTHORIZED` | — |

- `401` · `UNAUTHORIZED` · Thiếu phiên hoặc phiên không hợp lệ

**Runtime Event Data**

Agent Chat SSE có envelope riêng. Business SSE ghi `id: <UUID>`, `event: <name>` và `data: <JSON>`. `data` là object trong bảng, với `order_id` là UUID. Ping dùng SSE comment `:ping`.

| Event | JSON Data |
| --- | --- |
| `order.held` | `{order_id, expires_at: date-time}` |
| `order.paid` | `{order_id}` |
| `order.expired` | `{order_id}` |
| `order.needs_review` | `{order_id, reason}`, với `reason` thuộc `PAID_AFTER_EXPIRY`, `PAID_AFTER_CANCEL`, `AMOUNT_MISMATCH`, `PAYMENT_SUSPECTED`. |
| `payment.failed` | `{order_id, txn_ref: string, response_code: string}`. `response_code` có thể là chuỗi rỗng. |
| `ticket.issued` | `{order_id, ticket_ids: uuid[]}` |

## Search

| Operation | Method | Path |
| --- | --- | --- |
| [`searchEvents`](#searchevents) | `GET` | `/events` |
| [`getEvent`](#getevent) | `GET` | `/events/{event_id}` |
| [`listEventShowtimes`](#listeventshowtimes) | `GET` | `/events/{event_id}/showtimes` |
| [`getSeatmap`](#getseatmap) | `GET` | `/showtimes/{showtime_id}/seatmap` |
| [`suggestSeats`](#suggestseats) | `GET` | `/showtimes/{showtime_id}/seat-suggestions` |
| [`getSeatmapSvg`](#getseatmapsvg) | `GET` | `/showtimes/{showtime_id}/seatmap.svg` |
| [`getAvailability`](#getavailability) | `GET` | `/showtimes/{showtime_id}/availability` |

### searchEvents

`GET /events` · **Public**

**Tìm kiếm sự kiện đã PUBLISHED**

Gọi khi người dùng muốn tìm sự kiện theo từ khoá, loại, thành phố, khoảng thời gian hoặc khoảng giá. Trả danh sách `EventSummary` phân trang bằng cursor.

Phạm vi kết quả: chỉ sự kiện PUBLISHED còn ít nhất một suất SCHEDULED chưa diễn ra. Tìm theo `q` chịu được gõ không dấu và gõ sai chính tả. Nếu không sự kiện nào khớp đủ mọi từ trong `q`, trả các sự kiện khớp một phần, xếp theo độ khớp.
`venue_name`, `city`, `first_starts_at` lấy từ suất sớm nhất thoả bộ lọc. `price_from` là giá thấp nhất trong các hạng vé đã gán khu.

Sắp xếp (`sort`): không truyền thì có `q` dùng `relevance`, không có `q` dùng `starts_at`. `relevance` mà không có `q` trả 400.
`popularity` = tổng vé đã bán của các suất sắp tới.

Cursor gắn với bộ lọc và `sort` đã dùng khi sinh ra nó. Dùng cursor với bộ lọc hoặc sort khác trả 400 `VALIDATION_ERROR`.

`city` nhận mã hoặc tên tỉnh/thành trong dữ liệu sân. `HN`, `HCM`, `DN` và tên tương ứng được lọc chung với dữ liệu cũ.

Ví dụ lỗi 400:
```json
{ "title": "Tham số không hợp lệ", "status": 400, "code": "VALIDATION_ERROR",
  "detail": "sort=relevance cần có tham số q",
  "errors": [ { "field": "sort", "message": "relevance chỉ dùng khi có q" } ] }
```
Ví dụ lỗi 429 (kèm header `Retry-After`):
```json
{ "title": "Gọi quá nhanh", "status": 429, "code": "RATE_LIMITED", "detail": "Thử lại sau 10 giây" }
```

| Parameter | Location | Type | Required | Constraints | Description |
| --- | --- | --- | --- | --- | --- |
| `q` | query | `string` | Không | — | Từ khoá tìm trên tên sự kiện, nghệ sĩ hoặc đội, mô tả, tên sân và tên thành phố của các suất còn bán (suất đã huỷ, đã qua và sân ngừng dùng không tính). Có dấu hay không dấu đều khớp ('Mỹ Đình' = 'my dinh', 'Hà Nội' = 'ha noi'), gõ dở một đoạn đầu từ vẫn ra, gõ sai nhẹ tên sự kiện vẫn ra. Thứ tự xếp: khớp tên sự kiện trên khớp sân/thành phố, khớp sân/thành phố trên khớp mô tả. Từ khoá chỉ 1 đến 2 ký tự chỉ khớp đầu từ (ví dụ 'sk' ra 'Sky'), không dò gần đúng nên 'x' không ra sự kiện nào chỉ vì giống chữ. Muốn lọc chính xác theo loại sự kiện, thành phố hay thời gian thì dùng `category`, `city`, `from`/`to` thay vì đưa vào `q`. Ví dụ: người dùng nói 'concert Sơn Tùng ở Sài Gòn' → `q=Sơn Tùng`, `category=CONCERT`, `city=HCM`; người dùng nói 'sự kiện ở sân Mỹ Đình' → `q=Mỹ Đình`. |
| `category` | query | [`EventCategory`](API_SCHEMAS.md#eventcategory) | Không | — | — |
| `city` | query | `string` | Không | Max length `100` | — |
| `from` | query | `string (date-time)` | Không | — | — |
| `to` | query | `string (date-time)` | Không | — | — |
| `price_min` | query | `integer (int64)` | Không | — | — |
| `price_max` | query | `integer (int64)` | Không | — | — |
| `sort` | query | `string` | Không | Giá trị `["relevance", "starts_at", "price", "popularity"]` | — |
| `cursor` | query | `string` | Không | — | — |
| `limit` | query | `integer` | Không | Mặc định `20`<br>Min `1`<br>Max `100` | — |

**Responses**

| Status | Content Type | Schema | Description | Example Codes | Headers |
| --- | --- | --- | --- | --- | --- |
| `200` | `application/json` | [`Page`](API_SCHEMAS.md#page) + `object` | OK | — | — |
| `400` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | VALIDATION_ERROR | `VALIDATION_ERROR` | — |
| `429` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | RATE_LIMITED (kèm header Retry-After) | `RATE_LIMITED` | `Retry-After` · `integer` |

**`200` · `application/json`** · [`Page`](API_SCHEMAS.md#page) + `object`

**allOf #2** · `object`

| Field | Type | Required | Constraints | Description |
| --- | --- | --- | --- | --- |
| `data` | `array` · [`EventSummary`](API_SCHEMAS.md#eventsummary) | Không | — | — |

- `400` · `VALIDATION_ERROR` · Dữ liệu không hợp lệ
- `429` · `RATE_LIMITED` · Quá nhiều yêu cầu

### getEvent

`GET /events/{event_id}` · **Public**

**Chi tiết sự kiện, địa điểm và bảng giá**

Gọi khi đã biết `event_id` (lấy từ `searchEvents`) và cần mô tả, địa điểm, bảng giá các hạng vé và các suất. Trả `EventDetail`.
Sự kiện không tồn tại hoặc chưa PUBLISHED trả 404.

Ví dụ lỗi 404:
```json
{ "title": "Không tìm thấy sự kiện", "status": 404, "code": "NOT_FOUND", "detail": "Sự kiện không tồn tại" }
```
Ví dụ lỗi 429 (kèm header `Retry-After`):
```json
{ "title": "Gọi quá nhanh", "status": 429, "code": "RATE_LIMITED", "detail": "Thử lại sau 10 giây" }
```

| Parameter | Location | Type | Required | Constraints | Description |
| --- | --- | --- | --- | --- | --- |
| `event_id` | path | `string (uuid)` | Có | — | — |

**Responses**

| Status | Content Type | Schema | Description | Example Codes | Headers |
| --- | --- | --- | --- | --- | --- |
| `200` | `application/json` | [`EventDetail`](API_SCHEMAS.md#eventdetail) | OK | — | — |
| `404` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | NOT_FOUND | — | — |
| `429` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | RATE_LIMITED (kèm header Retry-After) | `RATE_LIMITED` | `Retry-After` · `integer` |

- `429` · `RATE_LIMITED` · Quá nhiều yêu cầu

### listEventShowtimes

`GET /events/{event_id}/showtimes` · **Public**

**Danh sách suất của sự kiện**

Gọi khi cần liệt kê các suất của một sự kiện để người dùng chọn ngày giờ. Trả `data` là danh sách `Showtime` kèm `status` tính theo thời điểm gọi.
Sự kiện không tồn tại trả 404.

Ví dụ lỗi 404:
```json
{ "title": "Không tìm thấy sự kiện", "status": 404, "code": "NOT_FOUND", "detail": "Sự kiện không tồn tại" }
```
Ví dụ lỗi 429 (kèm header `Retry-After`):
```json
{ "title": "Gọi quá nhanh", "status": 429, "code": "RATE_LIMITED", "detail": "Thử lại sau 10 giây" }
```

| Parameter | Location | Type | Required | Constraints | Description |
| --- | --- | --- | --- | --- | --- |
| `event_id` | path | `string (uuid)` | Có | — | — |

**Responses**

| Status | Content Type | Schema | Description | Example Codes | Headers |
| --- | --- | --- | --- | --- | --- |
| `200` | `application/json` | `object` | OK | — | — |
| `404` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | NOT_FOUND | — | — |
| `429` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | RATE_LIMITED (kèm header Retry-After) | `RATE_LIMITED` | `Retry-After` · `integer` |

**`200` · `application/json`** · `object`

| Field | Type | Required | Constraints | Description |
| --- | --- | --- | --- | --- |
| `data` | `array` · [`Showtime`](API_SCHEMAS.md#showtime) | Không | — | — |

- `429` · `RATE_LIMITED` · Quá nhiều yêu cầu

### getSeatmap

`GET /showtimes/{showtime_id}/seatmap` · **Public**

**Sơ đồ ghế theo suất kèm hạng, giá và trạng thái**

Gọi khi người dùng cần chọn ghế cụ thể. Trả sơ đồ ghế của suất kèm hạng vé, giá và trạng thái từng ghế. Có thể cache vài giây.

Không truyền `zone_id` thì trả mọi khu; truyền `zone_id` thì chỉ trả khu đó. `zone_id` không thuộc sơ đồ của suất trả 404.
Ghế HELD đã quá `held_until` được trả là AVAILABLE. Ghế thiếu dữ liệu trạng thái được trả là BLOCKED.

Gợi ý cho agent: gọi `getAvailability` trước để biết khu nào còn chỗ, rồi gọi seatmap theo từng khu bằng `zone_id` để giảm dữ liệu.

Ví dụ lỗi 404 (suất hoặc khu không tồn tại):
```json
{ "title": "Không tìm thấy khu", "status": 404, "code": "NOT_FOUND", "detail": "zone_id không thuộc sơ đồ của suất" }
```
Ví dụ lỗi 429 (kèm header `Retry-After`):
```json
{ "title": "Gọi quá nhanh", "status": 429, "code": "RATE_LIMITED", "detail": "Thử lại sau 10 giây" }
```

| Parameter | Location | Type | Required | Constraints | Description |
| --- | --- | --- | --- | --- | --- |
| `showtime_id` | path | `string (uuid)` | Có | — | — |
| `zone_id` | query | `string (uuid)` | Không | — | Chỉ trả khu này; bỏ trống để trả mọi khu |

**Responses**

| Status | Content Type | Schema | Description | Example Codes | Headers |
| --- | --- | --- | --- | --- | --- |
| `200` | `application/json` | [`SeatMap`](API_SCHEMAS.md#seatmap) | OK | — | — |
| `404` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | NOT_FOUND | — | — |
| `429` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | RATE_LIMITED (kèm header Retry-After) | `RATE_LIMITED` | `Retry-After` · `integer` |

- `429` · `RATE_LIMITED` · Quá nhiều yêu cầu

### suggestSeats

`GET /showtimes/{showtime_id}/seat-suggestions` · **Public**

**Gợi ý một nhóm ghế trống trong khu ngồi**

Gọi khi người mua muốn chọn một nhóm ghế trong cùng khu. Ưu tiên ghế cùng hàng có số liên tiếp.
Trong mỗi khu, hàng có số nhỏ nhất nằm sát sân. FRONT ưu tiên hàng gần sân, BACK ưu tiên hàng xa sân,
MIDDLE ưu tiên hàng gần giữa khu; nếu cách giữa khu bằng nhau thì chọn hàng gần sân trước.
Nếu phải tách, ưu tiên ít hàng nhất rồi tổng khoảng số ghế trong từng hàng hẹp nhất.
Khi hai nhóm ngang nhau theo các tiêu chí này, ưu tiên hàng theo position.
Vị trí chỉ xếp hạng hàng trong khu đã chọn. Muốn chọn khu gần sân khấu hơn, hãy đổi zone_id.
Nếu còn ít hơn `quantity` ghế trống, trả `seats: []`. Ghế HELD quá hạn được tính là trống.
Gợi ý phản ánh tồn kho tại `observed_at`. Muốn giữ các ghế này, hãy gọi `holdSeats`.

Gợi ý cho agent: gọi `getAvailability` trước để chọn khu SEATED còn chỗ.
“gần sân khấu/hàng đầu” → FRONT, “phía sau/xa” → BACK, “giữa” → MIDDLE.

Ví dụ lỗi 400 khi chọn khu STANDING:
```json
{ "status": 400, "code": "VALIDATION_ERROR", "detail": "Khu đứng không chọn ghế" }
```
Giá trị position ngoài FRONT, MIDDLE, BACK trả 400 VALIDATION_ERROR.
Suất không tồn tại, không hiển thị hoặc khu ngoài sơ đồ trả 404 NOT_FOUND.
Gọi quá nhanh trả 429 RATE_LIMITED kèm header `Retry-After`.

| Parameter | Location | Type | Required | Constraints | Description |
| --- | --- | --- | --- | --- | --- |
| `showtime_id` | path | `string (uuid)` | Có | — | — |
| `zone_id` | query | `string (uuid)` | Có | — | — |
| `quantity` | query | `integer` | Có | Min `1`<br>Max `10` | — |
| `position` | query | `string` | Không | Giá trị `["FRONT", "MIDDLE", "BACK"]`<br>Mặc định `"FRONT"` | — |

**Responses**

| Status | Content Type | Schema | Description | Example Codes | Headers |
| --- | --- | --- | --- | --- | --- |
| `200` | `application/json` | [`SeatSuggestion`](API_SCHEMAS.md#seatsuggestion) | Nhóm ghế gợi ý và số ghế còn trống trong khu | — | — |
| `400` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | VALIDATION_ERROR | `VALIDATION_ERROR` | — |
| `404` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | NOT_FOUND | — | — |
| `429` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | RATE_LIMITED (kèm header Retry-After) | `RATE_LIMITED` | `Retry-After` · `integer` |

- `400` · `VALIDATION_ERROR` · Dữ liệu không hợp lệ
- `429` · `RATE_LIMITED` · Quá nhiều yêu cầu

### getSeatmapSvg

`GET /showtimes/{showtime_id}/seatmap.svg` · **Public**

**Ảnh SVG sơ đồ sân của suất**

Gọi khi giao diện cần vẽ sơ đồ sân cho trang chọn ghế. Trả SVG đã chuẩn hóa của sơ đồ sân gắn với suất, dùng cùng dữ liệu ghế và trạng thái của `getSeatmap`/`getAvailability`: nhóm khu trong SVG mang mã khu, ghép với `zones[].name`; ghế trong khu ghép theo `row` và `number`.
Chỉ trả khi suất không phải DRAFT, sự kiện đang PUBLISHED và sơ đồ đã PUBLISHED. Admin có thể đổi sơ đồ của suất trước giờ mở bán, nên phản hồi có `Cache-Control: no-cache` kèm `ETag`: trình duyệt dùng lại bản đã tải sau khi hỏi lại bằng `If-None-Match` (server trả 304 nếu SVG không đổi).

Ví dụ lỗi 404 (suất không tồn tại, suất DRAFT, sự kiện chưa PUBLISHED, hoặc sơ đồ không có SVG):
```json
{ "title": "Không tìm thấy suất", "status": 404, "code": "NOT_FOUND", "detail": "Suất không tồn tại" }
```
Ví dụ lỗi 429 (kèm header `Retry-After`):
```json
{ "title": "Gọi quá nhanh", "status": 429, "code": "RATE_LIMITED", "detail": "Thử lại sau 10 giây" }
```

| Parameter | Location | Type | Required | Constraints | Description |
| --- | --- | --- | --- | --- | --- |
| `showtime_id` | path | `string (uuid)` | Có | — | — |

**Responses**

| Status | Content Type | Schema | Description | Example Codes | Headers |
| --- | --- | --- | --- | --- | --- |
| `200` | `image/svg+xml` | `string (binary)` | Nội dung SVG | — | — |
| `404` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | NOT_FOUND | — | — |
| `429` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | RATE_LIMITED (kèm header Retry-After) | `RATE_LIMITED` | `Retry-After` · `integer` |

- `429` · `RATE_LIMITED` · Quá nhiều yêu cầu

### getAvailability

`GET /showtimes/{showtime_id}/availability` · **Public**

**Số chỗ còn theo khu và hạng vé**

Gọi khi cần biết suất còn chỗ không và khu/hạng nào còn bao nhiêu chỗ, trước khi chọn ghế hoặc tạo hold. Nhẹ hơn `getSeatmap`.
Trả `sold_out` và danh sách khu kèm loại khu và hạng vé. Với khu SEATED, chọn ghế qua `getSeatmap` hoặc `suggestSeats`. Với khu STANDING, giữ chỗ bằng `zone_id` + `quantity`. Suất không tồn tại trả 404.

Ví dụ lỗi 404:
```json
{ "title": "Không tìm thấy suất", "status": 404, "code": "NOT_FOUND", "detail": "Suất không tồn tại" }
```
Ví dụ lỗi 429 (kèm header `Retry-After`):
```json
{ "title": "Gọi quá nhanh", "status": 429, "code": "RATE_LIMITED", "detail": "Thử lại sau 10 giây" }
```

| Parameter | Location | Type | Required | Constraints | Description |
| --- | --- | --- | --- | --- | --- |
| `showtime_id` | path | `string (uuid)` | Có | — | — |

**Responses**

| Status | Content Type | Schema | Description | Example Codes | Headers |
| --- | --- | --- | --- | --- | --- |
| `200` | `application/json` | `object` | OK | — | — |
| `404` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | NOT_FOUND | — | — |
| `429` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | RATE_LIMITED (kèm header Retry-After) | `RATE_LIMITED` | `Retry-After` · `integer` |

**`200` · `application/json`** · `object`

| Field | Type | Required | Constraints | Description |
| --- | --- | --- | --- | --- |
| `showtime_id` | `string (uuid)` | Không | — | — |
| `status` | [`ShowtimeStatus`](API_SCHEMAS.md#showtimestatus) | Không | — | — |
| `sold_out` | `boolean` | Không | — | — |
| `zones` | `array` · `object` | Không | — | — |

**`zones`[]** · `object`

| Field | Type | Required | Constraints | Description |
| --- | --- | --- | --- | --- |
| `zone_id` | `string (uuid)` | Không | — | — |
| `kind` | [`ZoneKind`](API_SCHEMAS.md#zonekind) | Có | — | — |
| `code` | `string` | Không | — | Mã khu để liên kết với SVG. |
| `name` | `string` | Không | — | Tên khu hiển thị theo sự kiện. |
| `sku_id` | `string` hoặc `null` | Không | — | ID lựa chọn bán (sku) của khu đối với khu đứng; null đối với khu ngồi (sku nằm trên từng ghế). |
| `tier` | [`PriceTier`](API_SCHEMAS.md#pricetier) | Không | — | — |
| `ticket_type` | [`TicketType`](API_SCHEMAS.md#tickettype) | Không | — | — |
| `seats_left` | `integer` | Không | — | — |

- `429` · `RATE_LIMITED` · Quá nhiều yêu cầu

## Booking

| Operation | Method | Path |
| --- | --- | --- |
| [`holdSeats`](#holdseats) | `POST` | `/showtimes/{showtime_id}/holds` |
| [`listMyOrders`](#listmyorders) | `GET` | `/orders` |
| [`getOrder`](#getorder) | `GET` | `/orders/{order_id}` |
| [`cancelOrder`](#cancelorder) | `POST` | `/orders/{order_id}/cancel` |

### holdSeats

`POST /showtimes/{showtime_id}/holds` · **Authenticated**

**Giữ ghế 10 phút và tạo đơn PENDING (tất cả hoặc không)**

Khu ngồi gửi seat_ids, khu đứng gửi standing (hoặc dạng cũ zone_id + quantity); có thể gửi cả hai trong một đơn.
Phiên yêu cầu tài khoản đã xác minh email.
Đơn PENDING cũ đã quá hạn của khách cho suất này sẽ được đóng trước.
Nếu khách đã có đơn PENDING còn hạn cho suất này → 409 ORDER_STATE_INVALID; muốn đổi ghế thì huỷ rồi giữ lại.
Vượt max_tickets_per_order của sự kiện → 422 MAX_TICKETS_EXCEEDED.
Suất không tồn tại hoặc DRAFT → 404 NOT_FOUND.
Một đơn có thể gồm nhiều khu: seat_ids thuộc nhiều khu ngồi khác nhau và/hoặc standing gồm nhiều khu đứng.
Tổng số vé của mọi dòng không vượt max_tickets_per_order. Một dòng thiếu chỗ thì cả đơn không được giữ (tất cả hoặc không gì).
Cooldown giữ lại tính theo suất: khách đã giữ rồi nhả không thanh toán (đơn EXPIRED hoặc CANCELLED) từ rehold-max lần
trong rehold-window trên cùng một suất thì mọi lần giữ tiếp theo của suất đó, ghế hay khu nào cũng vậy,
bị 429 RATE_LIMITED kèm Retry-After cho tới khi hết rehold-cooldown kể từ lần nhả gần nhất.

| Parameter | Location | Type | Required | Constraints | Description |
| --- | --- | --- | --- | --- | --- |
| `showtime_id` | path | `string (uuid)` | Có | — | — |
| `Idempotency-Key` | header | `string (uuid)` | Có | — | UUID do client sinh; lưu 24 giờ |

**Request Body**

Bắt buộc.

`application/json` · [`HoldRequest`](API_SCHEMAS.md#holdrequest)

**Responses**

| Status | Content Type | Schema | Description | Example Codes | Headers |
| --- | --- | --- | --- | --- | --- |
| `201` | `application/json` | [`Order`](API_SCHEMAS.md#order) | Đã giữ chỗ | — | — |
| `400` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | VALIDATION_ERROR | `VALIDATION_ERROR` | — |
| `401` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | UNAUTHORIZED | `UNAUTHORIZED` | — |
| `404` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | NOT_FOUND | — | — |
| `409` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | SEAT_TAKEN, NOT_ENOUGH_STOCK, SHOWTIME_NOT_ON_SALE, ORDER_STATE_INVALID, IDEMPOTENCY_CONFLICT.<br>taken_seat_ids: ghế vừa bị giữ/bán.<br>suggested_seat_ids: gợi ý ghế cùng khu, cùng số lượng, đang trống.<br>seats_left: số chỗ còn lại của khu đứng (integer). | `SEAT_TAKEN`<br>`NOT_ENOUGH_STOCK` | — |
| `422` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | Vượt số vé tối đa mỗi đơn (MAX_TICKETS_EXCEEDED) | `MAX_TICKETS_EXCEEDED` | — |
| `429` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | RATE_LIMITED (kèm header Retry-After) | `RATE_LIMITED` | `Retry-After` · `integer` |

- `400` · `VALIDATION_ERROR` · Dữ liệu không hợp lệ
- `401` · `UNAUTHORIZED` · Thiếu phiên hoặc phiên không hợp lệ
- `409` · `SEAT_TAKEN` · Ghế vừa có người giữ · Trường bổ sung `{"suggested_seat_ids": ["9a1c...", "9a1d..."], "taken_seat_ids": ["5b0d..."]}`
- `409` · `NOT_ENOUGH_STOCK` · Khu đứng không đủ chỗ · Trường bổ sung `{"seats_left": 2}`
- `422` · `MAX_TICKETS_EXCEEDED` · Vượt số vé tối đa mỗi đơn
- `429` · `RATE_LIMITED` · Quá nhiều yêu cầu

### listMyOrders

`GET /orders` · **Authenticated**

**Danh sách đơn của tôi**

| Parameter | Location | Type | Required | Constraints | Description |
| --- | --- | --- | --- | --- | --- |
| `status` | query | [`OrderStatus`](API_SCHEMAS.md#orderstatus) | Không | — | — |
| `cursor` | query | `string` | Không | — | — |
| `limit` | query | `integer` | Không | Mặc định `20`<br>Min `1`<br>Max `100` | — |

**Responses**

| Status | Content Type | Schema | Description | Example Codes | Headers |
| --- | --- | --- | --- | --- | --- |
| `200` | `application/json` | [`Page`](API_SCHEMAS.md#page) + `object` | OK | — | — |

**`200` · `application/json`** · [`Page`](API_SCHEMAS.md#page) + `object`

**allOf #2** · `object`

| Field | Type | Required | Constraints | Description |
| --- | --- | --- | --- | --- |
| `data` | `array` · [`Order`](API_SCHEMAS.md#order) | Không | — | — |

### getOrder

`GET /orders/{order_id}` · **Authenticated**

**Chi tiết đơn (chỉ chủ đơn)**

| Parameter | Location | Type | Required | Constraints | Description |
| --- | --- | --- | --- | --- | --- |
| `order_id` | path | `string (uuid)` | Có | — | — |

**Responses**

| Status | Content Type | Schema | Description | Example Codes | Headers |
| --- | --- | --- | --- | --- | --- |
| `200` | `application/json` | [`Order`](API_SCHEMAS.md#order) | OK | — | — |
| `403` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | FORBIDDEN | — | — |
| `404` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | NOT_FOUND | — | — |

### cancelOrder

`POST /orders/{order_id}/cancel` · **Authenticated**

**Huỷ đơn PENDING và nhả ghế (đổi ghế = huỷ + giữ lại)**

Đơn không tồn tại hoặc của người khác → 404 NOT_FOUND.

| Parameter | Location | Type | Required | Constraints | Description |
| --- | --- | --- | --- | --- | --- |
| `order_id` | path | `string (uuid)` | Có | — | — |

**Responses**

| Status | Content Type | Schema | Description | Example Codes | Headers |
| --- | --- | --- | --- | --- | --- |
| `200` | `application/json` | [`Order`](API_SCHEMAS.md#order) | Đơn đã chuyển CANCELLED | — | — |
| `404` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | NOT_FOUND | — | — |
| `409` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | ORDER_STATE_INVALID (đơn đã PAID hoặc EXPIRED) | — | — |

## Payment

| Operation | Method | Path |
| --- | --- | --- |
| [`createPayment`](#createpayment) | `POST` | `/orders/{order_id}/payments` |
| [`getPayment`](#getpayment) | `GET` | `/orders/{order_id}/payment` |
| [`handleVnpayIpn`](#handlevnpayipn) | `GET` | `/payments/vnpay/ipn` |
| [`handleVnpayReturn`](#handlevnpayreturn) | `GET` | `/payments/vnpay/return` |

### createPayment

`POST /orders/{order_id}/payments` · **Authenticated**

**Tạo hoặc tái dùng payment_intent OPEN và trả link VNPay**

Điều kiện: order PENDING, expires_at > now. Body cần có buyer (họ tên, email, SĐT) nếu đơn chưa có; thiếu thì 422 PROFILE_REQUIRED.
Thông tin người mua ghi lên đơn (ticket_order.buyer_*); ghi đè được khi đơn còn PENDING.
payment_url ký HMAC-SHA512, vnp_Amount = amount × 100, hết hạn cùng order.expires_at.

| Parameter | Location | Type | Required | Constraints | Description |
| --- | --- | --- | --- | --- | --- |
| `order_id` | path | `string (uuid)` | Có | — | — |
| `Idempotency-Key` | header | `string (uuid)` | Có | — | UUID do client sinh; lưu 24 giờ |

**Request Body**

Tùy chọn.

`application/json` · `object`

| Field | Type | Required | Constraints | Description |
| --- | --- | --- | --- | --- |
| `method` | `string` | Không | Giá trị `["VNPAYQR", "ATM", "INTCARD"]` | Gợi ý phương thức, có thể bỏ trống |
| `buyer` | [`Buyer`](API_SCHEMAS.md#buyer) | Không | — | — |

**Responses**

| Status | Content Type | Schema | Description | Example Codes | Headers |
| --- | --- | --- | --- | --- | --- |
| `201` | `application/json` | [`PaymentIntent`](API_SCHEMAS.md#paymentintent) | OK | — | — |
| `409` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | HOLD_EXPIRED, ORDER_STATE_INVALID, IDEMPOTENCY_CONFLICT | — | — |
| `422` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | PROFILE_REQUIRED | — | — |

### getPayment

`GET /orders/{order_id}/payment` · **Authenticated**

**Trạng thái lần thanh toán gần nhất của đơn**

| Parameter | Location | Type | Required | Constraints | Description |
| --- | --- | --- | --- | --- | --- |
| `order_id` | path | `string (uuid)` | Có | — | — |

**Responses**

| Status | Content Type | Schema | Description | Example Codes | Headers |
| --- | --- | --- | --- | --- | --- |
| `200` | `application/json` | [`PaymentIntent`](API_SCHEMAS.md#paymentintent) | OK | — | — |
| `404` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | NOT_FOUND | — | — |

### handleVnpayIpn

`GET /payments/vnpay/ipn` · **Public**

**Webhook IPN của VNPay để xác nhận thanh toán**

Kiểm vnp_SecureHash trước mọi xử lý. Lưu payment_gateway_log (append-only, raw).
Xử lý idempotent theo payment. Luôn trả HTTP 200 với RspCode:
00 thành công · 01 không tìm thấy giao dịch · 02 đã xử lý · 04 sai số tiền · 97 sai chữ ký · 99 lỗi hệ thống (VNPay gọi lại).

| Parameter | Location | Type | Required | Constraints | Description |
| --- | --- | --- | --- | --- | --- |
| `vnp_TxnRef` | query | `string` | Có | — | — |
| `vnp_Amount` | query | `string` | Không | — | — |
| `vnp_ResponseCode` | query | `string` | Có | — | — |
| `vnp_TransactionStatus` | query | `string` | Có | — | — |
| `vnp_TransactionNo` | query | `string` | Không | — | — |
| `vnp_SecureHash` | query | `string` | Có | — | — |

**Responses**

| Status | Content Type | Schema | Description | Example Codes | Headers |
| --- | --- | --- | --- | --- | --- |
| `200` | `application/json` | `object` | Phản hồi cho VNPay | — | — |

**`200` · `application/json`** · `object`

| Field | Type | Required | Constraints | Description |
| --- | --- | --- | --- | --- |
| `RspCode` | `string` | Có | Giá trị `["00", "01", "02", "04", "97", "99"]` | — |
| `Message` | `string` | Có | — | — |

### handleVnpayReturn

`GET /payments/vnpay/return` · **Public**

**Trang VNPay chuyển khách về; chỉ để hiển thị, không chốt bán**

Khi chưa có IPN, trang return kích hoạt querydr và chuyển hướng về đơn hàng. IPN và kết quả querydr đều có thể xác nhận thanh toán; trang return không tự chốt bán.

**Responses**

| Status | Content Type | Schema | Description | Example Codes | Headers |
| --- | --- | --- | --- | --- | --- |
| `302` | — | — | Chuyển về web Vingo | — | — |

## Tickets

| Operation | Method | Path |
| --- | --- | --- |
| [`listMyTickets`](#listmytickets) | `GET` | `/tickets` |
| [`getTicket`](#getticket) | `GET` | `/tickets/{ticket_id}` |
| [`getTicketQr`](#getticketqr) | `GET` | `/tickets/{ticket_id}/qr.png` |
| [`resendMyTicket`](#resendmyticket) | `POST` | `/tickets/{ticket_id}/resend` |

### listMyTickets

`GET /tickets` · **Authenticated**

**Vé của tôi**

| Parameter | Location | Type | Required | Constraints | Description |
| --- | --- | --- | --- | --- | --- |
| `when` | query | `string` | Không | Giá trị `["upcoming", "past"]`<br>Mặc định `"upcoming"` | — |
| `status` | query | [`TicketStatus`](API_SCHEMAS.md#ticketstatus) | Không | — | — |
| `cursor` | query | `string` | Không | — | — |
| `limit` | query | `integer` | Không | Mặc định `20`<br>Min `1`<br>Max `100` | — |

**Responses**

| Status | Content Type | Schema | Description | Example Codes | Headers |
| --- | --- | --- | --- | --- | --- |
| `200` | `application/json` | [`Page`](API_SCHEMAS.md#page) + `object` | OK | — | — |

**`200` · `application/json`** · [`Page`](API_SCHEMAS.md#page) + `object`

**allOf #2** · `object`

| Field | Type | Required | Constraints | Description |
| --- | --- | --- | --- | --- |
| `data` | `array` · [`Ticket`](API_SCHEMAS.md#ticket) | Không | — | — |

### getTicket

`GET /tickets/{ticket_id}` · **Authenticated**

**Chi tiết vé; qr_token chỉ có khi status = ISSUED**

| Parameter | Location | Type | Required | Constraints | Description |
| --- | --- | --- | --- | --- | --- |
| `ticket_id` | path | `string (uuid)` | Có | — | — |

**Responses**

| Status | Content Type | Schema | Description | Example Codes | Headers |
| --- | --- | --- | --- | --- | --- |
| `200` | `application/json` | [`Ticket`](API_SCHEMAS.md#ticket) | OK | — | — |
| `403` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | FORBIDDEN | — | — |
| `404` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | NOT_FOUND | — | — |

### getTicketQr

`GET /tickets/{ticket_id}/qr.png` · **Authenticated**

**Ảnh mã QR vào cổng**

Chỉ chủ vé ISSUED được lấy ảnh PNG 320x320, nội dung là qr_token hiện tại.
Trả Cache-Control: no-store vì ảnh chứa token vào cổng; reissue-qr làm token trong ảnh cũ mất hiệu lực.
QR có lề 2 module và mức sửa lỗi M.
Vé không tồn tại hoặc không thuộc người gọi trả 404 NOT_FOUND, kể cả ADMIN không phải chủ vé.
Vé USED trả 409 TICKET_USED; vé VOID trả 409 TICKET_NOT_VALID. Chưa đăng nhập trả 401 UNAUTHORIZED.

| Parameter | Location | Type | Required | Constraints | Description |
| --- | --- | --- | --- | --- | --- |
| `ticket_id` | path | `string (uuid)` | Có | — | — |

**Responses**

| Status | Content Type | Schema | Description | Example Codes | Headers |
| --- | --- | --- | --- | --- | --- |
| `200` | `image/png` | `string (binary)` | PNG | — | — |
| `401` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | UNAUTHORIZED | `UNAUTHORIZED` | — |
| `404` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | NOT_FOUND | — | — |
| `409` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | Vé đã dùng (TICKET_USED) hoặc đã vô hiệu (TICKET_NOT_VALID) | — | — |

- `401` · `UNAUTHORIZED` · Thiếu phiên hoặc phiên không hợp lệ

### resendMyTicket

`POST /tickets/{ticket_id}/resend` · **Authenticated**

**Gửi lại vé tới email trên đơn (rate limit 3 lần / giờ)**

Chỉ chủ vé được gửi lại; vé không tồn tại hoặc khác chủ đều trả 404.
Khoá vé trước khi kiểm trạng thái; chỉ vé ISSUED được gửi. USED → TICKET_USED,
VOID → TICKET_NOT_VALID; đơn không có buyer_email → ORDER_STATE_INVALID.
Giới hạn 3 lần/giờ/user (RATE_LIMITED); ghi email vé qua outbox, không ghi audit_log.

| Parameter | Location | Type | Required | Constraints | Description |
| --- | --- | --- | --- | --- | --- |
| `ticket_id` | path | `string (uuid)` | Có | — | — |

**Responses**

| Status | Content Type | Schema | Description | Example Codes | Headers |
| --- | --- | --- | --- | --- | --- |
| `202` | — | — | Đã đưa vào hàng đợi gửi | — | — |
| `401` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | UNAUTHORIZED | `UNAUTHORIZED` | — |
| `404` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | NOT_FOUND | — | — |
| `409` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | TICKET_USED, TICKET_NOT_VALID hoặc ORDER_STATE_INVALID khi đơn không có email. | `TICKET_USED`<br>`TICKET_NOT_VALID`<br>`ORDER_STATE_INVALID` | — |
| `429` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | RATE_LIMITED (kèm header Retry-After) | `RATE_LIMITED` | `Retry-After` · `integer` |

- `401` · `UNAUTHORIZED` · Thiếu phiên hoặc phiên không hợp lệ
- `409` · `TICKET_USED` · Chỉ gửi lại vé ISSUED.
- `409` · `TICKET_NOT_VALID` · Vé đã bị vô hiệu.
- `409` · `ORDER_STATE_INVALID` · Đơn không có buyer_email để gửi vé.
- `429` · `RATE_LIMITED` · Quá nhiều yêu cầu

## Check-in

| Operation | Method | Path |
| --- | --- | --- |
| [`checkIn`](#checkin) | `POST` | `/checkins` |
| [`listShowtimeCheckins`](#listshowtimecheckins) | `GET` | `/admin/showtimes/{showtime_id}/checkins` |

### checkIn

`POST /checkins` · **ADMIN**

**Quét QR tại cổng**

Chỉ ADMIN (sau này có thể thêm vai trò nhân viên soát vé). Xác minh QR và khóa vé theo ID; ISSUED và đúng suất → USED. Mọi lần quét đều ghi checkin; QR không tồn tại → 409 INVALID_QR, ghi nhận lần quét.

**Request Body**

Bắt buộc.

`application/json` · `object`

| Field | Type | Required | Constraints | Description |
| --- | --- | --- | --- | --- |
| `qr_token` | `string` | Có | — | — |
| `showtime_id` | `string (uuid)` | Có | — | — |
| `gate` | `string` | Không | — | — |

**Responses**

| Status | Content Type | Schema | Description | Example Codes | Headers |
| --- | --- | --- | --- | --- | --- |
| `200` | `application/json` | [`CheckinResult`](API_SCHEMAS.md#checkinresult) | Hợp lệ | — | — |
| `409` | `application/json` | [`CheckinResult`](API_SCHEMAS.md#checkinresult) | Từ chối quét, body là CheckinResult (không phải Problem):<br>ALREADY_USED: vé đã quét trước đó, first_used_at là lần quét đầu.<br>TICKET_VOID: vé đã huỷ.<br>WRONG_SHOWTIME: vé thuộc suất khác, trạng thái vé không đổi.<br>INVALID_QR: QR sai định dạng, sai chữ ký HMAC hoặc không tồn tại. | — | — |
| `403` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | FORBIDDEN | — | — |
| `404` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | NOT_FOUND | — | — |

**Response 409 · alreadyUsed**

```json
{
  "result": "ALREADY_USED",
  "ticket_code": "K7M2QX9P",
  "zone": "VIP",
  "row": "B",
  "number": 12,
  "scanned_at": "2026-12-20T12:31:05Z",
  "first_used_at": "2026-12-20T12:05:41Z"
}
```

**Response 409 · ticketVoid**

```json
{
  "result": "TICKET_VOID",
  "ticket_code": "H3WR8TNA",
  "zone": "GA",
  "row": null,
  "number": null,
  "scanned_at": "2026-12-20T12:31:05Z",
  "first_used_at": null
}
```

**Response 409 · wrongShowtime**

```json
{
  "result": "WRONG_SHOWTIME",
  "ticket_code": "P9DXE4LC",
  "zone": "VIP",
  "row": "C",
  "number": 3,
  "scanned_at": "2026-12-20T12:31:05Z",
  "first_used_at": null
}
```

**Response 409 · invalidQr**

```json
{
  "result": "INVALID_QR",
  "ticket_code": null,
  "zone": null,
  "row": null,
  "number": null,
  "scanned_at": "2026-12-20T12:31:05Z",
  "first_used_at": null
}
```

### listShowtimeCheckins

`GET /admin/showtimes/{showtime_id}/checkins` · **ADMIN**

**Lịch sử quét theo suất**

| Parameter | Location | Type | Required | Constraints | Description |
| --- | --- | --- | --- | --- | --- |
| `showtime_id` | path | `string (uuid)` | Có | — | — |
| `cursor` | query | `string` | Không | — | — |
| `limit` | query | `integer` | Không | Mặc định `20`<br>Min `1`<br>Max `100` | — |

**Responses**

| Status | Content Type | Schema | Description | Example Codes | Headers |
| --- | --- | --- | --- | --- | --- |
| `200` | `application/json` | [`Page`](API_SCHEMAS.md#page) + `object` | OK | — | — |

**`200` · `application/json`** · [`Page`](API_SCHEMAS.md#page) + `object`

**allOf #2** · `object`

| Field | Type | Required | Constraints | Description |
| --- | --- | --- | --- | --- |
| `data` | `array` · [`CheckinResult`](API_SCHEMAS.md#checkinresult) | Không | — | — |

## Admin Accounts

| Operation | Method | Path |
| --- | --- | --- |
| [`adminUserStatistics`](#adminuserstatistics) | `GET` | `/admin/users/statistics` |
| [`exportAdminUsers`](#exportadminusers) | `GET` | `/admin/users/export` |
| [`adminListUsers`](#adminlistusers) | `GET` | `/admin/users` |
| [`adminGetUser`](#admingetuser) | `GET` | `/admin/users/{user_id}` |
| [`adminUpdateUser`](#adminupdateuser) | `PATCH` | `/admin/users/{user_id}` |

### adminUserStatistics

`GET /admin/users/statistics` · **ADMIN**

**Thống kê trạng thái người dùng**

Chỉ ADMIN. Đếm trên toàn bộ tài khoản, không phụ thuộc trang danh sách. ACTIVE/LOCKED/UNVERIFIED/DELETED được tính từ thông tin xác minh, khoá và xoá; không suy số người online từ ACTIVE.

**Responses**

| Status | Content Type | Schema | Description | Example Codes | Headers |
| --- | --- | --- | --- | --- | --- |
| `200` | `application/json` | [`AdminUserStatistics`](API_SCHEMAS.md#adminuserstatistics) | Số tài khoản theo trạng thái | — | — |
| `401` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | UNAUTHORIZED | `UNAUTHORIZED` | — |
| `403` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | FORBIDDEN | — | — |

**Response 200 · Example**

```json
{
  "total": 10,
  "active": 8,
  "locked": 1,
  "unverified": 1,
  "deleted": 0
}
```

- `401` · `UNAUTHORIZED` · Thiếu phiên hoặc phiên không hợp lệ

### exportAdminUsers

`GET /admin/users/export` · **ADMIN**

**Xuất danh sách người dùng**

Chỉ ADMIN. CSV UTF-8 theo bộ lọc, tối đa 10000 tài khoản; vượt giới hạn trả 413 PAYLOAD_TOO_LARGE, cần thu hẹp bộ lọc. Không xuất token, hash, OTP. Các ô được chống CSV formula injection.

| Parameter | Location | Type | Required | Constraints | Description |
| --- | --- | --- | --- | --- | --- |
| `q` | query | `string` | Không | Max length `200` | — |
| `role` | query | `string` | Không | Giá trị `["BUYER", "ADMIN"]` | — |
| `status` | query | `string` | Không | Giá trị `["ACTIVE", "LOCKED", "UNVERIFIED", "DELETED"]` | — |

**Responses**

| Status | Content Type | Schema | Description | Example Codes | Headers |
| --- | --- | --- | --- | --- | --- |
| `200` | `text/csv` | `string` | Tệp CSV | — | — |
| `400` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | VALIDATION_ERROR | `VALIDATION_ERROR` | — |
| `401` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | UNAUTHORIZED | `UNAUTHORIZED` | — |
| `403` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | FORBIDDEN | — | — |
| `413` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | Quá giới hạn xuất dữ liệu | — | — |

- `400` · `VALIDATION_ERROR` · Dữ liệu không hợp lệ
- `401` · `UNAUTHORIZED` · Thiếu phiên hoặc phiên không hợp lệ

### adminListUsers

`GET /admin/users` · **ADMIN**

**Tìm và lọc tài khoản**

Chỉ ADMIN. Phân trang theo ID giảm dần; không trả mật khẩu, token hoặc Google subject. Lỗi: 400 VALIDATION_ERROR khi cursor sai; 401 UNAUTHORIZED; 403 FORBIDDEN.

| Parameter | Location | Type | Required | Constraints | Description |
| --- | --- | --- | --- | --- | --- |
| `q` | query | `string` | Không | Max length `200` | — |
| `role` | query | `string` | Không | Giá trị `["BUYER", "ADMIN"]` | — |
| `status` | query | `string` | Không | Giá trị `["UNVERIFIED", "ACTIVE", "LOCKED", "DELETED"]` | — |
| `cursor` | query | `string` | Không | — | — |
| `limit` | query | `integer` | Không | Mặc định `20`<br>Min `1`<br>Max `100` | — |
| `sort` | query | `string` | Không | Giá trị `["newest", "oldest", "name"]`<br>Mặc định `"newest"` | — |

**Responses**

| Status | Content Type | Schema | Description | Example Codes | Headers |
| --- | --- | --- | --- | --- | --- |
| `200` | `application/json` | [`AdminAccountPage`](API_SCHEMAS.md#adminaccountpage) | Trang tài khoản | — | — |
| `400` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | VALIDATION_ERROR | `VALIDATION_ERROR` | — |
| `401` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | UNAUTHORIZED | `UNAUTHORIZED` | — |
| `403` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | FORBIDDEN | — | — |

- `400` · `VALIDATION_ERROR` · Dữ liệu không hợp lệ
- `401` · `UNAUTHORIZED` · Thiếu phiên hoặc phiên không hợp lệ

### adminGetUser

`GET /admin/users/{user_id}` · **ADMIN**

**Xem tài khoản**

Chỉ ADMIN. Trả thông tin tài khoản không có bí mật xác thực. Lỗi: 404 NOT_FOUND khi ID không tồn tại; 401 UNAUTHORIZED; 403 FORBIDDEN.

| Parameter | Location | Type | Required | Constraints | Description |
| --- | --- | --- | --- | --- | --- |
| `user_id` | path | `string (uuid)` | Có | — | — |

**Responses**

| Status | Content Type | Schema | Description | Example Codes | Headers |
| --- | --- | --- | --- | --- | --- |
| `200` | `application/json` | [`AdminAccount`](API_SCHEMAS.md#adminaccount) | Tài khoản | — | — |
| `401` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | UNAUTHORIZED | `UNAUTHORIZED` | — |
| `403` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | FORBIDDEN | — | — |
| `404` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | NOT_FOUND | — | — |

- `401` · `UNAUTHORIZED` · Thiếu phiên hoặc phiên không hợp lệ

### adminUpdateUser

`PATCH /admin/users/{user_id}` · **ADMIN**

**Đổi quyền hoặc khóa/mở khóa tài khoản**

Chỉ ADMIN. Gửi role và/hoặc locked, kèm reason bắt buộc. locked=true là khóa quản trị không tự hết hạn;
locked=false chỉ mở tài khoản đã ACTIVE trước khi bị khóa, không xác minh tài khoản UNVERIFIED.
Đổi quyền chỉ áp dụng tài khoản ACTIVE hoặc LOCKED. Không tự hạ quyền/tự khóa và không làm mất ADMIN ACTIVE cuối cùng.
Tài khoản DELETED không được sửa. Cấp ADMIN yêu cầu tài khoản đã có mật khẩu vì Google login chỉ hỗ trợ BUYER.
Khi có thay đổi, thu hồi mọi phiên và ghi audit trong cùng transaction; người dùng đăng nhập lại.
Gọi lại cùng trạng thái không tạo thêm thay đổi/audit. Không hỗ trợ xóa user hay sửa thông tin cá nhân qua API này.
Lỗi: 400 VALIDATION_ERROR khi body/ràng buộc trạng thái không hợp lệ; 403 FORBIDDEN khi tự hạ quyền/tự khóa;
404 NOT_FOUND; 409 ACTION_STATE_INVALID khi ảnh hưởng ADMIN cuối cùng; 401 UNAUTHORIZED.

| Parameter | Location | Type | Required | Constraints | Description |
| --- | --- | --- | --- | --- | --- |
| `user_id` | path | `string (uuid)` | Có | — | — |

**Request Body**

Bắt buộc.

`application/json` · [`AdminAccountUpdate`](API_SCHEMAS.md#adminaccountupdate)

**Responses**

| Status | Content Type | Schema | Description | Example Codes | Headers |
| --- | --- | --- | --- | --- | --- |
| `200` | `application/json` | [`AdminAccount`](API_SCHEMAS.md#adminaccount) | Tài khoản sau cập nhật | — | — |
| `400` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | VALIDATION_ERROR | `VALIDATION_ERROR` | — |
| `401` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | UNAUTHORIZED | `UNAUTHORIZED` | — |
| `403` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | FORBIDDEN | — | — |
| `404` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | NOT_FOUND | — | — |
| `409` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | ACTION_STATE_INVALID - cần giữ một ADMIN hoạt động | `ACTION_STATE_INVALID` | — |

- `400` · `VALIDATION_ERROR` · Dữ liệu không hợp lệ
- `401` · `UNAUTHORIZED` · Thiếu phiên hoặc phiên không hợp lệ
- `409` · `ACTION_STATE_INVALID` · Cần giữ ít nhất một ADMIN hoạt động

## Venue Imports

| Operation | Method | Path |
| --- | --- | --- |
| [`listVenueImports`](#listvenueimports) | `GET` | `/admin/venue-imports` |
| [`createVenueImport`](#createvenueimport) | `POST` | `/admin/venue-imports` |
| [`getVenueImport`](#getvenueimport) | `GET` | `/admin/venue-imports/{session_id}` |
| [`updateVenueImport`](#updatevenueimport) | `PATCH` | `/admin/venue-imports/{session_id}` |
| [`uploadVenueImportFiles`](#uploadvenueimportfiles) | `POST` | `/admin/venue-imports/{session_id}/files` |
| [`deleteVenueImportFile`](#deletevenueimportfile) | `DELETE` | `/admin/venue-imports/{session_id}/files/{file_id}` |
| [`previewVenueImport`](#previewvenueimport) | `POST` | `/admin/venue-imports/{session_id}/preview` |
| [`completeVenueImport`](#completevenueimport) | `POST` | `/admin/venue-imports/{session_id}/complete` |
| [`cancelVenueImport`](#cancelvenueimport) | `POST` | `/admin/venue-imports/{session_id}/cancel` |
| [`listVenueOverviews`](#listvenueoverviews) | `GET` | `/admin/venues/{venue_id}/overviews` |
| [`getVenueOverview`](#getvenueoverview) | `GET` | `/admin/venue-overviews/{overview_id}` |

### listVenueImports

`GET /admin/venue-imports` · **ADMIN**

**Danh sách nháp của admin hiện tại**

Chỉ ADMIN; chỉ phiên thuộc mình, chưa hết hạn. Cursor UUID giảm dần. Lỗi 400 VALIDATION_ERROR, 401 UNAUTHORIZED, 403 FORBIDDEN.

| Parameter | Location | Type | Required | Constraints | Description |
| --- | --- | --- | --- | --- | --- |
| `cursor` | query | `string` | Không | — | — |
| `limit` | query | `integer` | Không | Mặc định `20`<br>Min `1`<br>Max `100` | — |

**Responses**

| Status | Content Type | Schema | Description | Example Codes | Headers |
| --- | --- | --- | --- | --- | --- |
| `200` | `application/json` | [`VenueImportPage`](API_SCHEMAS.md#venueimportpage) | Danh sách nháp DRAFT còn hạn | — | — |
| `400` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | VALIDATION_ERROR | `VALIDATION_ERROR` | — |
| `401` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | UNAUTHORIZED | `UNAUTHORIZED` | — |
| `403` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | FORBIDDEN | — | — |

- `400` · `VALIDATION_ERROR` · Dữ liệu không hợp lệ
- `401` · `UNAUTHORIZED` · Thiếu phiên hoặc phiên không hợp lệ

### createVenueImport

`POST /admin/venue-imports` · **ADMIN**

**Tạo nháp sân hoặc layout mới**

Chỉ ADMIN. Có target_venue_id để thêm layout vào sân đang hoạt động; có overview_id để dùng nền PUBLISHED cùng sân. Nền được sao chép vào manifest nháp để preview; không được thay file nền khi vẫn dùng overview_id đó. Không tạo venue rỗng. Lỗi 400 VALIDATION_ERROR, 404 NOT_FOUND, 401 UNAUTHORIZED, 403 FORBIDDEN.

**Request Body**

Bắt buộc.

`application/json` · [`VenueImportCreate`](API_SCHEMAS.md#venueimportcreate)

**Responses**

| Status | Content Type | Schema | Description | Example Codes | Headers |
| --- | --- | --- | --- | --- | --- |
| `401` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | UNAUTHORIZED | `UNAUTHORIZED` | — |
| `403` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | FORBIDDEN | — | — |
| `201` | `application/json` | [`VenueImportSession`](API_SCHEMAS.md#venueimportsession) | Phiên DRAFT, revision hiện hành và hạn lưu | — | — |
| `400` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | VALIDATION_ERROR | `VALIDATION_ERROR` | — |
| `404` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | NOT_FOUND | — | — |

- `401` · `UNAUTHORIZED` · Thiếu phiên hoặc phiên không hợp lệ
- `400` · `VALIDATION_ERROR` · Dữ liệu không hợp lệ

### getVenueImport

`GET /admin/venue-imports/{session_id}` · **ADMIN**

**Mở lại nháp hoặc kết quả đã hoàn tất**

Chỉ ADMIN sở hữu phiên. Hết hạn hoặc khác chủ trả 404 NOT_FOUND; 401 UNAUTHORIZED, 403 FORBIDDEN nếu không có quyền quản trị.

| Parameter | Location | Type | Required | Constraints | Description |
| --- | --- | --- | --- | --- | --- |
| `session_id` | path | `string (uuid)` | Có | — | — |

**Responses**

| Status | Content Type | Schema | Description | Example Codes | Headers |
| --- | --- | --- | --- | --- | --- |
| `400` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | VALIDATION_ERROR | `VALIDATION_ERROR` | — |
| `401` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | UNAUTHORIZED | `UNAUTHORIZED` | — |
| `403` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | FORBIDDEN | — | — |
| `200` | `application/json` | [`VenueImportSession`](API_SCHEMAS.md#venueimportsession) | Metadata, manifest file và kết quả; không trả bytes nguồn | — | — |
| `404` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | NOT_FOUND | — | — |

- `400` · `VALIDATION_ERROR` · Dữ liệu không hợp lệ
- `401` · `UNAUTHORIZED` · Thiếu phiên hoặc phiên không hợp lệ

### updateVenueImport

`PATCH /admin/venue-imports/{session_id}` · **ADMIN**

**Lưu dữ liệu wizard với revision**

Chỉ ADMIN sở hữu phiên. draft_data thay thế toàn bộ cấu hình do client quản lý; overview_id chọn khi tạo không đổi. Mỗi thay đổi tăng revision. Lỗi 409 ACTION_STATE_INVALID khi revision cũ/phiên đóng; 400 VALIDATION_ERROR; 404 NOT_FOUND.

| Parameter | Location | Type | Required | Constraints | Description |
| --- | --- | --- | --- | --- | --- |
| `session_id` | path | `string (uuid)` | Có | — | — |

**Request Body**

Bắt buộc.

`application/json` · [`VenueImportPatch`](API_SCHEMAS.md#venueimportpatch)

**Responses**

| Status | Content Type | Schema | Description | Example Codes | Headers |
| --- | --- | --- | --- | --- | --- |
| `401` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | UNAUTHORIZED | `UNAUTHORIZED` | — |
| `403` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | FORBIDDEN | — | — |
| `200` | `application/json` | [`VenueImportSession`](API_SCHEMAS.md#venueimportsession) | Nháp đã cập nhật | — | — |
| `400` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | VALIDATION_ERROR | `VALIDATION_ERROR` | — |
| `404` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | NOT_FOUND | — | — |
| `409` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | ACTION_STATE_INVALID - phiên đã đổi, đóng hoặc hết hạn | `ACTION_STATE_INVALID` | — |

- `401` · `UNAUTHORIZED` · Thiếu phiên hoặc phiên không hợp lệ
- `400` · `VALIDATION_ERROR` · Dữ liệu không hợp lệ
- `409` · `ACTION_STATE_INVALID` · Nháp đã thay đổi. Hãy tải lại revision hiện tại.

### uploadVenueImportFiles

`POST /admin/venue-imports/{session_id}/files` · **ADMIN**

**Upload và tự phân loại SVG**

Chỉ ADMIN sở hữu nháp. Tối đa 10 MiB mỗi request/file nguồn, 32 file và 40 MiB nguồn mỗi phiên;
chọn nhiều file có thể upload nhiều request. Nguồn trùng checksum không ghi trùng.
Backend nhận OVERVIEW hoặc SEAT_LAYOUT theo DOM. SVG sai hoặc không nhận diện được trả
422 INVALID_SEAT_LAYOUT kèm issues; toàn bộ request bị từ chối. File gộp phải xuất tách lớp.
Lỗi 413 PAYLOAD_TOO_LARGE, 415 UNSUPPORTED_MEDIA_TYPE, 409 ACTION_STATE_INVALID,
400 VALIDATION_ERROR cho manifest/nhóm file sai; 404 NOT_FOUND.

| Parameter | Location | Type | Required | Constraints | Description |
| --- | --- | --- | --- | --- | --- |
| `session_id` | path | `string (uuid)` | Có | — | — |

**Request Body**

Bắt buộc.

`multipart/form-data` · `object`

| Field | Type | Required | Constraints | Description |
| --- | --- | --- | --- | --- |
| `revision` | `integer (int64)` | Có | Min `0` | — |
| `files` | `array` · `string (binary)` | Có | Min items `1`<br>Max items `32` | — |

**Responses**

| Status | Content Type | Schema | Description | Example Codes | Headers |
| --- | --- | --- | --- | --- | --- |
| `401` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | UNAUTHORIZED | `UNAUTHORIZED` | — |
| `403` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | FORBIDDEN | — | — |
| `200` | `application/json` | [`VenueImportSession`](API_SCHEMAS.md#venueimportsession) | Nháp với các file đã kiểm tra và revision hiện hành | — | — |
| `400` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | VALIDATION_ERROR | `VALIDATION_ERROR` | — |
| `404` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | NOT_FOUND | — | — |
| `409` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | ACTION_STATE_INVALID - phiên đã đổi, đóng hoặc hết hạn | `ACTION_STATE_INVALID` | — |
| `413` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | PAYLOAD_TOO_LARGE - vượt giới hạn file/request/session | `PAYLOAD_TOO_LARGE` | — |
| `415` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | UNSUPPORTED_MEDIA_TYPE - chỉ nhận image/svg+xml | `UNSUPPORTED_MEDIA_TYPE` | — |
| `422` | `application/problem+json` | [`SeatLayoutImportProblem`](API_SCHEMAS.md#seatlayoutimportproblem) | SVG không hợp lệ hoặc không nhận diện được vai trò (INVALID_SEAT_LAYOUT). | — | — |

- `401` · `UNAUTHORIZED` · Thiếu phiên hoặc phiên không hợp lệ
- `400` · `VALIDATION_ERROR` · Dữ liệu không hợp lệ
- `409` · `ACTION_STATE_INVALID` · Nháp đã thay đổi. Hãy tải lại revision hiện tại.
- `413` · `PAYLOAD_TOO_LARGE` · Tổng file nguồn của phiên vượt 40 MiB.
- `415` · `UNSUPPORTED_MEDIA_TYPE` · Chỉ nhận image/svg+xml

### deleteVenueImportFile

`DELETE /admin/venue-imports/{session_id}/files/{file_id}` · **ADMIN**

**Bỏ file khỏi nháp**

Chỉ ADMIN sở hữu phiên; file phải thuộc phiên. Lỗi 409 ACTION_STATE_INVALID khi revision cũ/đã đóng; 404 NOT_FOUND.

| Parameter | Location | Type | Required | Constraints | Description |
| --- | --- | --- | --- | --- | --- |
| `session_id` | path | `string (uuid)` | Có | — | — |
| `file_id` | path | `string (uuid)` | Có | — | — |
| `revision` | query | `integer (int64)` | Có | Min `0` | — |

**Responses**

| Status | Content Type | Schema | Description | Example Codes | Headers |
| --- | --- | --- | --- | --- | --- |
| `400` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | VALIDATION_ERROR | `VALIDATION_ERROR` | — |
| `401` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | UNAUTHORIZED | `UNAUTHORIZED` | — |
| `403` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | FORBIDDEN | — | — |
| `200` | `application/json` | [`VenueImportSession`](API_SCHEMAS.md#venueimportsession) | Manifest và revision mới | — | — |
| `404` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | NOT_FOUND | — | — |
| `409` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | ACTION_STATE_INVALID - phiên đã đổi, đóng hoặc hết hạn | `ACTION_STATE_INVALID` | — |

- `400` · `VALIDATION_ERROR` · Dữ liệu không hợp lệ
- `401` · `UNAUTHORIZED` · Thiếu phiên hoặc phiên không hợp lệ
- `409` · `ACTION_STATE_INVALID` · Nháp đã thay đổi. Hãy tải lại revision hiện tại.

### previewVenueImport

`POST /admin/venue-imports/{session_id}/preview` · **ADMIN**

**Ghép nhiều SVG và kiểm tra hình học**

Chỉ ADMIN sở hữu nháp. Một overview, ít nhất một detail, cùng viewBox; kiểm tra ID trùng, tọa độ, mapping AREA, zone/ghế và cổng. Zone lấy hợp fill của tất cả path/use sau transform, winding và mask; kiểm tra tâm ghế trên vùng hợp được khép khe bằng phép giãn/co bán kính 0.005 đơn vị viewBox. Diện tích ghế ngoài hình zone gốc vẫn phải đạt min(0.025 đơn vị viewBox², 1% diện tích ghế). Không nới collision ghế–cổng hoặc ghế–ghế. Trả valid=false cùng issues để sửa, không tạo venue/layout; revision không đổi. Lỗi 409 ACTION_STATE_INVALID nếu dữ liệu đổi; 404 NOT_FOUND.

| Parameter | Location | Type | Required | Constraints | Description |
| --- | --- | --- | --- | --- | --- |
| `session_id` | path | `string (uuid)` | Có | — | — |

**Request Body**

Bắt buộc.

`application/json` · [`ImportRevision`](API_SCHEMAS.md#importrevision)

**Responses**

| Status | Content Type | Schema | Description | Example Codes | Headers |
| --- | --- | --- | --- | --- | --- |
| `400` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | VALIDATION_ERROR | `VALIDATION_ERROR` | — |
| `401` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | UNAUTHORIZED | `UNAUTHORIZED` | — |
| `403` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | FORBIDDEN | — | — |
| `200` | `application/json` | [`VenueImportPreview`](API_SCHEMAS.md#venueimportpreview) | Preview an toàn và kết quả kiểm tra | — | — |
| `404` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | NOT_FOUND | — | — |
| `409` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | ACTION_STATE_INVALID - phiên đã đổi, đóng hoặc hết hạn | `ACTION_STATE_INVALID` | — |

- `400` · `VALIDATION_ERROR` · Dữ liệu không hợp lệ
- `401` · `UNAUTHORIZED` · Thiếu phiên hoặc phiên không hợp lệ
- `409` · `ACTION_STATE_INVALID` · Nháp đã thay đổi. Hãy tải lại revision hiện tại.

### completeVenueImport

`POST /admin/venue-imports/{session_id}/complete` · **ADMIN**

**Lưu nguyên tử sân/nền/layout DRAFT**

Chỉ ADMIN sở hữu nháp. Kiểm tra lại SVG/mapping, tên/loại layout và thông tin sân. Tạo tất cả dữ liệu và ghi kết quả session trong một transaction. Retry phiên COMPLETED trả cùng IDs, không tạo lại dù revision cũ. Không nhận validation_hash từ client. Lỗi 422 INVALID_SEAT_LAYOUT kèm issues; 400 VALIDATION_ERROR thiếu metadata; 409 ACTION_STATE_INVALID revision cũ/đã hủy; 404 NOT_FOUND.

| Parameter | Location | Type | Required | Constraints | Description |
| --- | --- | --- | --- | --- | --- |
| `session_id` | path | `string (uuid)` | Có | — | — |

**Request Body**

Bắt buộc.

`application/json` · [`ImportRevision`](API_SCHEMAS.md#importrevision)

**Responses**

| Status | Content Type | Schema | Description | Example Codes | Headers |
| --- | --- | --- | --- | --- | --- |
| `401` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | UNAUTHORIZED | `UNAUTHORIZED` | — |
| `403` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | FORBIDDEN | — | — |
| `200` | `application/json` | [`VenueImportResult`](API_SCHEMAS.md#venueimportresult) | Cùng kết quả hoàn tất, idempotent theo session | — | — |
| `400` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | VALIDATION_ERROR | `VALIDATION_ERROR` | — |
| `404` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | NOT_FOUND | — | — |
| `409` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | ACTION_STATE_INVALID - phiên đã đổi, đóng hoặc hết hạn | `ACTION_STATE_INVALID` | — |
| `422` | `application/problem+json` | [`SeatLayoutImportProblem`](API_SCHEMAS.md#seatlayoutimportproblem) | INVALID_SEAT_LAYOUT - sửa theo issues của preview | — | — |

- `401` · `UNAUTHORIZED` · Thiếu phiên hoặc phiên không hợp lệ
- `400` · `VALIDATION_ERROR` · Dữ liệu không hợp lệ
- `409` · `ACTION_STATE_INVALID` · Nháp đã thay đổi. Hãy tải lại revision hiện tại.

### cancelVenueImport

`POST /admin/venue-imports/{session_id}/cancel` · **ADMIN**

**Hủy nháp**

Chỉ ADMIN sở hữu phiên; giữ 7 ngày để cleanup. Retry CANCELLED trả trạng thái cũ. Lỗi 409 ACTION_STATE_INVALID khi revision cũ/đã hoàn tất; 404 NOT_FOUND.

| Parameter | Location | Type | Required | Constraints | Description |
| --- | --- | --- | --- | --- | --- |
| `session_id` | path | `string (uuid)` | Có | — | — |

**Request Body**

Bắt buộc.

`application/json` · [`ImportRevision`](API_SCHEMAS.md#importrevision)

**Responses**

| Status | Content Type | Schema | Description | Example Codes | Headers |
| --- | --- | --- | --- | --- | --- |
| `400` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | VALIDATION_ERROR | `VALIDATION_ERROR` | — |
| `401` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | UNAUTHORIZED | `UNAUTHORIZED` | — |
| `403` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | FORBIDDEN | — | — |
| `200` | `application/json` | [`VenueImportSession`](API_SCHEMAS.md#venueimportsession) | Phiên CANCELLED | — | — |
| `404` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | NOT_FOUND | — | — |
| `409` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | ACTION_STATE_INVALID - phiên đã đổi, đóng hoặc hết hạn | `ACTION_STATE_INVALID` | — |

- `400` · `VALIDATION_ERROR` · Dữ liệu không hợp lệ
- `401` · `UNAUTHORIZED` · Thiếu phiên hoặc phiên không hợp lệ
- `409` · `ACTION_STATE_INVALID` · Nháp đã thay đổi. Hãy tải lại revision hiện tại.

### listVenueOverviews

`GET /admin/venues/{venue_id}/overviews` · **ADMIN**

**Danh sách phiên bản nền của sân**

Chỉ ADMIN; sân phải hoạt động. Phân trang ID giảm dần; lỗi 400 VALIDATION_ERROR hoặc 404 NOT_FOUND.

| Parameter | Location | Type | Required | Constraints | Description |
| --- | --- | --- | --- | --- | --- |
| `venue_id` | path | `string (uuid)` | Có | — | — |
| `cursor` | query | `string` | Không | — | — |
| `limit` | query | `integer` | Không | Mặc định `20`<br>Min `1`<br>Max `100` | — |

**Responses**

| Status | Content Type | Schema | Description | Example Codes | Headers |
| --- | --- | --- | --- | --- | --- |
| `400` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | VALIDATION_ERROR | `VALIDATION_ERROR` | — |
| `401` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | UNAUTHORIZED | `UNAUTHORIZED` | — |
| `403` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | FORBIDDEN | — | — |
| `200` | `application/json` | [`VenueOverviewPage`](API_SCHEMAS.md#venueoverviewpage) | Các phiên bản nền | — | — |
| `404` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | NOT_FOUND | — | — |

- `400` · `VALIDATION_ERROR` · Dữ liệu không hợp lệ
- `401` · `UNAUTHORIZED` · Thiếu phiên hoặc phiên không hợp lệ

### getVenueOverview

`GET /admin/venue-overviews/{overview_id}` · **ADMIN**

**Chi tiết nền và cổng/vùng**

Chỉ ADMIN. Trả SVG đã kiểm tra cùng cổng/vùng; lỗi 404 NOT_FOUND nếu sân/nền không tồn tại hoặc sân đã ngừng dùng.

| Parameter | Location | Type | Required | Constraints | Description |
| --- | --- | --- | --- | --- | --- |
| `overview_id` | path | `string (uuid)` | Có | — | — |

**Responses**

| Status | Content Type | Schema | Description | Example Codes | Headers |
| --- | --- | --- | --- | --- | --- |
| `400` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | VALIDATION_ERROR | `VALIDATION_ERROR` | — |
| `401` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | UNAUTHORIZED | `UNAUTHORIZED` | — |
| `403` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | FORBIDDEN | — | — |
| `200` | `application/json` | [`VenueOverview`](API_SCHEMAS.md#venueoverview) | Chi tiết nền | — | — |
| `404` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | NOT_FOUND | — | — |

- `400` · `VALIDATION_ERROR` · Dữ liệu không hợp lệ
- `401` · `UNAUTHORIZED` · Thiếu phiên hoặc phiên không hợp lệ

## Admin Catalog

| Operation | Method | Path |
| --- | --- | --- |
| [`listVenues`](#listvenues) | `GET` | `/admin/venues` |
| [`createVenue`](#createvenue) | `POST` | `/admin/venues` |
| [`getAdminVenue`](#getadminvenue) | `GET` | `/admin/venues/{venue_id}` |
| [`updateVenue`](#updatevenue) | `PATCH` | `/admin/venues/{venue_id}` |
| [`deleteVenue`](#deletevenue) | `DELETE` | `/admin/venues/{venue_id}` |
| [`listSeatLayouts`](#listseatlayouts) | `GET` | `/admin/venues/{venue_id}/seat-layouts` |
| [`getSeatLayout`](#getseatlayout) | `GET` | `/admin/seat-layouts/{layout_id}` |
| [`getSeatLayoutSvg`](#getseatlayoutsvg) | `GET` | `/admin/seat-layouts/{layout_id}/svg` |
| [`getSeatLayoutZone`](#getseatlayoutzone) | `GET` | `/admin/seat-layouts/{layout_id}/zones/{zone_id}` |
| [`exportSeatLayoutZones`](#exportseatlayoutzones) | `GET` | `/admin/seat-layouts/{layout_id}/zones.csv` |
| [`exportSeatLayoutSeats`](#exportseatlayoutseats) | `GET` | `/admin/seat-layouts/{layout_id}/seats.csv` |
| [`listAdminEvents`](#listadminevents) | `GET` | `/admin/events` |
| [`createEvent`](#createevent) | `POST` | `/admin/events` |
| [`getAdminEvent`](#getadminevent) | `GET` | `/admin/events/{event_id}` |
| [`updateEvent`](#updateevent) | `PATCH` | `/admin/events/{event_id}` |
| [`putPriceTiers`](#putpricetiers) | `PUT` | `/admin/events/{event_id}/price-tiers` |
| [`addSkuPrice`](#addskuprice) | `POST` | `/admin/events/{event_id}/price-tiers/{tier_id}/prices` |
| [`putZonePrices`](#putzoneprices) | `PUT` | `/admin/events/{event_id}/zone-prices` |
| [`previewZonePrices`](#previewzoneprices) | `POST` | `/admin/events/{event_id}/zone-prices/preview` |
| [`updateZoneSales`](#updatezonesales) | `PATCH` | `/admin/events/{event_id}/zones/sales` |
| [`publishEvent`](#publishevent) | `POST` | `/admin/events/{event_id}/publish` |
| [`cancelEvent`](#cancelevent) | `POST` | `/admin/events/{event_id}/cancel` |
| [`updateEventVisibility`](#updateeventvisibility) | `PUT` | `/admin/events/{event_id}/visibility` |
| [`createShowtime`](#createshowtime) | `POST` | `/admin/events/{event_id}/showtimes` |
| [`updateShowtime`](#updateshowtime) | `PATCH` | `/admin/showtimes/{showtime_id}` |
| [`cancelShowtime`](#cancelshowtime) | `POST` | `/admin/showtimes/{showtime_id}/cancel` |
| [`blockSeats`](#blockseats) | `POST` | `/admin/showtimes/{showtime_id}/seats/block` |
| [`unblockSeats`](#unblockseats) | `POST` | `/admin/showtimes/{showtime_id}/seats/unblock` |

### listVenues

`GET /admin/venues` · **ADMIN**

**Tìm / lọc sân**

| Parameter | Location | Type | Required | Constraints | Description |
| --- | --- | --- | --- | --- | --- |
| `q` | query | `string` | Không | — | — |
| `city` | query | `string` | Không | — | — |
| `cursor` | query | `string` | Không | — | — |
| `limit` | query | `integer` | Không | Mặc định `20`<br>Min `1`<br>Max `100` | — |

**Responses**

| Status | Content Type | Schema | Description | Example Codes | Headers |
| --- | --- | --- | --- | --- | --- |
| `200` | `application/json` | [`Page`](API_SCHEMAS.md#page) + `object` | OK | — | — |
| `400` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | VALIDATION_ERROR | `VALIDATION_ERROR` | — |

**`200` · `application/json`** · [`Page`](API_SCHEMAS.md#page) + `object`

**allOf #2** · `object`

| Field | Type | Required | Constraints | Description |
| --- | --- | --- | --- | --- |
| `data` | `array` · [`Venue`](API_SCHEMAS.md#venue) | Không | — | — |

- `400` · `VALIDATION_ERROR` · Dữ liệu không hợp lệ

### createVenue

`POST /admin/venues` · **ADMIN**

**Tạo sân**

Admin cung cấp name, address và city để tạo sân.

**Request Body**

Bắt buộc.

`application/json` · [`VenueCreateInput`](API_SCHEMAS.md#venuecreateinput)

**Responses**

| Status | Content Type | Schema | Description | Example Codes | Headers |
| --- | --- | --- | --- | --- | --- |
| `201` | `application/json` | [`Venue`](API_SCHEMAS.md#venue) | OK | — | — |
| `400` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | VALIDATION_ERROR | `VALIDATION_ERROR` | — |

- `400` · `VALIDATION_ERROR` · Dữ liệu không hợp lệ

### getAdminVenue

`GET /admin/venues/{venue_id}` · **ADMIN**

**Chi tiết sân dành cho quản trị**

Chỉ ADMIN. Trả địa chỉ và tọa độ, ngày tạo/cập nhật và số sơ đồ. Lỗi 404 NOT_FOUND khi sân đã ngừng dùng hoặc không tồn tại.

| Parameter | Location | Type | Required | Constraints | Description |
| --- | --- | --- | --- | --- | --- |
| `venue_id` | path | `string (uuid)` | Có | — | — |

**Responses**

| Status | Content Type | Schema | Description | Example Codes | Headers |
| --- | --- | --- | --- | --- | --- |
| `200` | `application/json` | [`Venue`](API_SCHEMAS.md#venue) | Thông tin sân | — | — |
| `401` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | UNAUTHORIZED | `UNAUTHORIZED` | — |
| `403` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | FORBIDDEN | — | — |
| `404` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | NOT_FOUND | — | — |

- `401` · `UNAUTHORIZED` · Thiếu phiên hoặc phiên không hợp lệ

### updateVenue

`PATCH /admin/venues/{venue_id}` · **ADMIN**

**Sửa sân**

Cập nhật các trường được gửi của sân đang hoạt động. Trả 400 VALIDATION_ERROR khi dữ liệu không hợp lệ, 404 NOT_FOUND khi sân không tồn tại hoặc đã ngừng sử dụng.

| Parameter | Location | Type | Required | Constraints | Description |
| --- | --- | --- | --- | --- | --- |
| `venue_id` | path | `string (uuid)` | Có | — | — |

**Request Body**

Bắt buộc.

`application/json` · [`VenueInput`](API_SCHEMAS.md#venueinput)

**Responses**

| Status | Content Type | Schema | Description | Example Codes | Headers |
| --- | --- | --- | --- | --- | --- |
| `200` | `application/json` | [`Venue`](API_SCHEMAS.md#venue) | OK | — | — |
| `400` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | VALIDATION_ERROR | `VALIDATION_ERROR` | — |
| `404` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | NOT_FOUND | — | — |

- `400` · `VALIDATION_ERROR` · Dữ liệu không hợp lệ

### deleteVenue

`DELETE /admin/venues/{venue_id}` · **ADMIN**

**Ngừng sử dụng sân (soft-delete)**

Ngừng sử dụng sân bằng xóa mềm. Trả 404 NOT_FOUND nếu sân không tồn tại hoặc đã bị xóa; trả 409 VENUE_IN_USE nếu còn suất DRAFT hoặc SCHEDULED chưa kết thúc.

| Parameter | Location | Type | Required | Constraints | Description |
| --- | --- | --- | --- | --- | --- |
| `venue_id` | path | `string (uuid)` | Có | — | — |

**Responses**

| Status | Content Type | Schema | Description | Example Codes | Headers |
| --- | --- | --- | --- | --- | --- |
| `204` | — | — | Đã ẩn | — | — |
| `404` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | NOT_FOUND | — | — |
| `409` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | Sân còn suất chưa kết thúc (VENUE_IN_USE) | `VENUE_IN_USE` | — |

- `409` · `VENUE_IN_USE` · Sân còn suất diễn DRAFT hoặc SCHEDULED chưa kết thúc.

### listSeatLayouts

`GET /admin/venues/{venue_id}/seat-layouts` · **ADMIN**

**Liệt kê phiên bản sơ đồ của sân**

Trả tên và phiên bản sơ đồ của sân, mới nhất trước. Chọn bằng id cụ thể khi tạo suất, không tự lấy bản mới nhất.

| Parameter | Location | Type | Required | Constraints | Description |
| --- | --- | --- | --- | --- | --- |
| `venue_id` | path | `string (uuid)` | Có | — | — |
| `layout_type` | query | [`LayoutType`](API_SCHEMAS.md#layouttype) | Không | — | — |
| `cursor` | query | `string` | Không | — | — |
| `limit` | query | `integer` | Không | Mặc định `20`<br>Min `1`<br>Max `100` | — |

**Responses**

| Status | Content Type | Schema | Description | Example Codes | Headers |
| --- | --- | --- | --- | --- | --- |
| `200` | `application/json` | [`SeatLayoutPage`](API_SCHEMAS.md#seatlayoutpage) | Danh sách phiên bản | — | — |
| `400` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | Dữ liệu không hợp lệ | `VALIDATION_ERROR` | — |
| `404` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | Không tìm thấy dữ liệu | `NOT_FOUND` | — |

- `400` · `VALIDATION_ERROR` · Cursor sơ đồ không hợp lệ. Hãy tải lại trang đầu và dùng next_cursor do API trả về.
- `404` · `NOT_FOUND` · Không tìm thấy sân đang hoạt động. Hãy chọn lại sân.

### getSeatLayout

`GET /admin/seat-layouts/{layout_id}` · **ADMIN**

**Đọc tổng quan sơ đồ sân**

Trả tên cấu hình, thông tin phiên bản, hệ tọa độ và danh sách khu để dựng bản đồ và mini map.

| Parameter | Location | Type | Required | Constraints | Description |
| --- | --- | --- | --- | --- | --- |
| `layout_id` | path | `string (uuid)` | Có | — | — |

**Responses**

| Status | Content Type | Schema | Description | Example Codes | Headers |
| --- | --- | --- | --- | --- | --- |
| `200` | `application/json` | [`SeatLayoutOverview`](API_SCHEMAS.md#seatlayoutoverview) | Tổng quan sơ đồ | — | — |
| `404` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | Không tìm thấy dữ liệu | `NOT_FOUND` | — |

- `404` · `NOT_FOUND` · Không tìm thấy phiên bản sơ đồ sân. Hãy tải lại danh sách sơ đồ của sân.

### getSeatLayoutSvg

`GET /admin/seat-layouts/{layout_id}/svg` · **ADMIN**

**Đọc SVG toàn sân**

Trả SVG đã chuẩn hóa của phiên bản. Layout không có SVG trả 404.

| Parameter | Location | Type | Required | Constraints | Description |
| --- | --- | --- | --- | --- | --- |
| `layout_id` | path | `string (uuid)` | Có | — | — |

**Responses**

| Status | Content Type | Schema | Description | Example Codes | Headers |
| --- | --- | --- | --- | --- | --- |
| `200` | `image/svg+xml` | `string (binary)` | Nội dung SVG | — | — |
| `404` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | Không tìm thấy dữ liệu | `NOT_FOUND` | — |

- `404` · `NOT_FOUND` · Không tìm thấy SVG của phiên bản sơ đồ. Hãy chọn phiên bản đã nhập từ SVG.

### getSeatLayoutZone

`GET /admin/seat-layouts/{layout_id}/zones/{zone_id}` · **ADMIN**

**Đọc chi tiết khu**

Trả hàng ghế hoặc sức chứa. Khu phải thuộc đúng phiên bản trong URL.

| Parameter | Location | Type | Required | Constraints | Description |
| --- | --- | --- | --- | --- | --- |
| `layout_id` | path | `string (uuid)` | Có | — | — |
| `zone_id` | path | `string (uuid)` | Có | — | — |

**Responses**

| Status | Content Type | Schema | Description | Example Codes | Headers |
| --- | --- | --- | --- | --- | --- |
| `200` | `application/json` | [`SeatLayoutZoneDetail`](API_SCHEMAS.md#seatlayoutzonedetail) | Chi tiết khu | — | — |
| `404` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | Không tìm thấy dữ liệu | `NOT_FOUND` | — |

- `404` · `NOT_FOUND` · Không tìm thấy khu trong phiên bản sơ đồ đã chọn. Hãy lấy zone_id từ tổng quan của layout này.

### exportSeatLayoutZones

`GET /admin/seat-layouts/{layout_id}/zones.csv` · **ADMIN**

**Tải danh sách khu dưới dạng CSV**

Xuất CSV UTF-8 với các cột zone_code, label, stand_code, level, kind, capacity, svg_id.

| Parameter | Location | Type | Required | Constraints | Description |
| --- | --- | --- | --- | --- | --- |
| `layout_id` | path | `string (uuid)` | Có | — | — |

**Responses**

| Status | Content Type | Schema | Description | Example Codes | Headers |
| --- | --- | --- | --- | --- | --- |
| `200` | `text/csv` | `string` | Danh sách khu | — | — |
| `404` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | Không tìm thấy dữ liệu | `NOT_FOUND` | — |

- `404` · `NOT_FOUND` · Không tìm thấy sơ đồ để xuất danh sách khu. Hãy chọn lại layout_id từ danh sách phiên bản.

### exportSeatLayoutSeats

`GET /admin/seat-layouts/{layout_id}/seats.csv` · **ADMIN**

**Tải danh sách ghế dưới dạng CSV**

Xuất CSV UTF-8 với các cột zone_code, row_label, seat_number, x, y. Chỉ khu SEATED có dòng ghế.

| Parameter | Location | Type | Required | Constraints | Description |
| --- | --- | --- | --- | --- | --- |
| `layout_id` | path | `string (uuid)` | Có | — | — |

**Responses**

| Status | Content Type | Schema | Description | Example Codes | Headers |
| --- | --- | --- | --- | --- | --- |
| `200` | `text/csv` | `string` | Danh sách ghế | — | — |
| `404` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | Không tìm thấy dữ liệu | `NOT_FOUND` | — |

- `404` · `NOT_FOUND` · Không tìm thấy sơ đồ để xuất danh sách ghế. Hãy chọn lại layout_id từ danh sách phiên bản.

### listAdminEvents

`GET /admin/events` · **ADMIN**

**Liệt kê sự kiện cho admin**

Admin liệt kê sự kiện ở mọi trạng thái, gồm DRAFT. Có thể lọc theo tên, trạng thái và loại sự kiện. q tìm chuỗi con trong title, không phân biệt hoa thường. Sắp xếp created_at giảm dần, sau đó id giảm dần. Dùng next_cursor để đọc trang tiếp theo với cùng bộ lọc. Không thay đổi dữ liệu.

| Parameter | Location | Type | Required | Constraints | Description |
| --- | --- | --- | --- | --- | --- |
| `q` | query | `string` | Không | — | — |
| `status` | query | [`EventStatus`](API_SCHEMAS.md#eventstatus) | Không | — | — |
| `category` | query | [`EventCategory`](API_SCHEMAS.md#eventcategory) | Không | — | — |
| `cursor` | query | `string` | Không | — | — |
| `limit` | query | `integer` | Không | Mặc định `20`<br>Min `1`<br>Max `100` | — |

**Responses**

| Status | Content Type | Schema | Description | Example Codes | Headers |
| --- | --- | --- | --- | --- | --- |
| `200` | `application/json` | [`AdminEventPage`](API_SCHEMAS.md#admineventpage) | Danh sách sự kiện. | — | — |
| `400` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | Bộ lọc, cursor hoặc limit không hợp lệ. | `VALIDATION_ERROR` | — |
| `401` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | UNAUTHORIZED | `UNAUTHORIZED` | — |
| `403` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | FORBIDDEN | — | — |

- `400` · `VALIDATION_ERROR` · Cursor sự kiện không hợp lệ.
- `401` · `UNAUTHORIZED` · Thiếu phiên hoặc phiên không hợp lệ

### createEvent

`POST /admin/events` · **ADMIN**

**Tạo sự kiện nháp**

Admin tạo sự kiện ở trạng thái DRAFT. Bắt buộc title không trắng và category hợp lệ. Nếu không gửi max_tickets_per_order thì mặc định 10. Hai poster được lưu độc lập và phải là URL tuyệt đối dùng HTTP hoặc HTTPS khi được cung cấp. Thao tác này chưa tạo suất, giá hoặc tồn kho.

**Request Body**

Bắt buộc.

`application/json` · [`EventCreateInput`](API_SCHEMAS.md#eventcreateinput)

**Responses**

| Status | Content Type | Schema | Description | Example Codes | Headers |
| --- | --- | --- | --- | --- | --- |
| `201` | `application/json` | [`EventDetail`](API_SCHEMAS.md#eventdetail) | Đã tạo sự kiện DRAFT. | — | — |
| `400` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | Thiếu trường bắt buộc hoặc dữ liệu không hợp lệ. | `VALIDATION_ERROR` | — |
| `401` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | UNAUTHORIZED | `UNAUTHORIZED` | — |
| `403` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | FORBIDDEN | — | — |
| `422` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | Sơ đồ sân không hợp lệ (INVALID_SEAT_LAYOUT). | `INVALID_SEAT_LAYOUT` | — |

- `400` · `VALIDATION_ERROR` · Tên sự kiện không được để trống.
- `401` · `UNAUTHORIZED` · Thiếu phiên hoặc phiên không hợp lệ
- `422` · `INVALID_SEAT_LAYOUT` · Chọn layout đã phát hành · Trường bổ sung `{"đúng sân đang hoạt động và đúng loại sự kiện.": null}`

### getAdminEvent

`GET /admin/events/{event_id}` · **ADMIN**

**Đọc chi tiết sự kiện cho admin**

Admin đọc thông tin sự kiện để xem và tiếp tục chỉnh sửa. Trả cả sự kiện DRAFT, PUBLISHED và CANCELLED. Dùng ends_at của các suất chưa hủy để xác định khi sự kiện đã kết thúc. Bao gồm thông tin chung, hai poster, hạng giá và các suất, kể cả suất DRAFT. Không thay đổi trạng thái hoặc dữ liệu sự kiện.

| Parameter | Location | Type | Required | Constraints | Description |
| --- | --- | --- | --- | --- | --- |
| `event_id` | path | `string (uuid)` | Có | — | — |

**Responses**

| Status | Content Type | Schema | Description | Example Codes | Headers |
| --- | --- | --- | --- | --- | --- |
| `200` | `application/json` | [`EventDetail`](API_SCHEMAS.md#eventdetail) | Chi tiết sự kiện. | — | — |
| `401` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | UNAUTHORIZED | `UNAUTHORIZED` | — |
| `403` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | FORBIDDEN | — | — |
| `404` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | Không tìm thấy sự kiện. | `NOT_FOUND` | — |

- `401` · `UNAUTHORIZED` · Thiếu phiên hoặc phiên không hợp lệ
- `404` · `NOT_FOUND` · Không tìm thấy sự kiện.

### updateEvent

`PATCH /admin/events/{event_id}` · **ADMIN**

**Sửa thông tin chung của sự kiện**

Admin sửa thông tin chung của sự kiện DRAFT hoặc PUBLISHED. Chỉ cập nhật trường có giá trị khác null; trường không gửi hoặc null giữ nguyên. attributes khác null thay thế toàn bộ object thuộc tính. Body rỗng là thao tác không thay đổi dữ liệu. Để đổi sơ đồ của sự kiện DRAFT, gửi seat_layout_id. Sân được xác định từ sơ đồ đã lưu. Sơ đồ phải thuộc sân đang hoạt động và cùng loại với sự kiện sau cập nhật. Nếu còn suất tham chiếu sơ đồ cũ, kể cả suất đã hủy, trả 400 VALIDATION_ERROR. Layout không đáp ứng điều kiện trả 422 INVALID_SEAT_LAYOUT. Sự kiện CANCELLED, hoặc yêu cầu đổi sân/layout hay đổi loại của sự kiện đã chọn layout sau công bố, trả 409 EVENT_LOCKED. Sau khi cập nhật thành công, Search làm mới cache sau commit.

| Parameter | Location | Type | Required | Constraints | Description |
| --- | --- | --- | --- | --- | --- |
| `event_id` | path | `string (uuid)` | Có | — | — |

**Request Body**

Bắt buộc.

`application/json` · [`EventPatchInput`](API_SCHEMAS.md#eventpatchinput)

**Responses**

| Status | Content Type | Schema | Description | Example Codes | Headers |
| --- | --- | --- | --- | --- | --- |
| `200` | `application/json` | [`EventDetail`](API_SCHEMAS.md#eventdetail) | OK | — | — |
| `400` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | Thông tin sự kiện hoặc yêu cầu đổi layout không hợp lệ (VALIDATION_ERROR). | `VALIDATION_ERROR` | — |
| `401` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | UNAUTHORIZED | `UNAUTHORIZED` | — |
| `403` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | FORBIDDEN | — | — |
| `404` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | NOT_FOUND | — | — |
| `409` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | Sự kiện hoặc cấu hình layout đã bị khóa (EVENT_LOCKED). | `EVENT_LOCKED` | — |
| `422` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | Sơ đồ sân không hợp lệ (INVALID_SEAT_LAYOUT). | `INVALID_SEAT_LAYOUT` | — |

- `400` · `VALIDATION_ERROR` · Còn suất tham chiếu sơ đồ cũ nên không thể đổi seat_layout_id.
- `401` · `UNAUTHORIZED` · Thiếu phiên hoặc phiên không hợp lệ
- `409` · `EVENT_LOCKED` · Không thể đổi sơ đồ của sự kiện đã công bố.
- `422` · `INVALID_SEAT_LAYOUT` · Chọn layout đã phát hành · Trường bổ sung `{"đúng sân đang hoạt động và đúng loại sự kiện.": null}`

### putPriceTiers

`PUT /admin/events/{event_id}/price-tiers` · **ADMIN**

**Đặt toàn bộ hạng vé (ticket_type) của sự kiện**

Admin đặt toàn bộ danh sách hạng vé (ticket_type). Event phải là DRAFT hoặc PUBLISHED, không có đơn và không có suất đã công bố (SCHEDULED) đã tới giờ mở bán. Suất DRAFT chưa bán được nên không khóa, kể cả khi đã qua sale_opens_at. Nếu có id, hạng phải thuộc đúng sự kiện. Nếu không có id, dùng lại hạng cùng tên đã bỏ khoảng trắng, hoặc tạo mới nếu chưa có. Không chấp nhận trùng id hoặc tên. Hạng bị bỏ khỏi danh sách chỉ được xóa nếu không còn được gán khu hoặc tham chiếu bởi dòng đơn hàng. Mọi thay đổi trong cùng transaction; lỗi thì rollback toàn bộ. Search làm mới cache sau commit.

| Parameter | Location | Type | Required | Constraints | Description |
| --- | --- | --- | --- | --- | --- |
| `event_id` | path | `string (uuid)` | Có | — | — |

**Request Body**

Bắt buộc.

`application/json` · `array` · [`PriceTierInput`](API_SCHEMAS.md#pricetierinput)

**Responses**

| Status | Content Type | Schema | Description | Example Codes | Headers |
| --- | --- | --- | --- | --- | --- |
| `200` | — | — | Đã lưu danh sách hạng vé (ticket_type). | — | — |
| `400` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | Dữ liệu hạng vé hoặc tham chiếu không hợp lệ. | `VALIDATION_ERROR` | — |
| `401` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | UNAUTHORIZED | `UNAUTHORIZED` | — |
| `403` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | FORBIDDEN | — | — |
| `404` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | NOT_FOUND | — | — |
| `409` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | Cấu hình giá đã bị khóa. | `EVENT_LOCKED` | — |

- `400` · `VALIDATION_ERROR` · Hạng giá không thuộc sự kiện hoặc tên bị trùng.
- `401` · `UNAUTHORIZED` · Thiếu phiên hoặc phiên không hợp lệ
- `409` · `EVENT_LOCKED` · Sự kiện đã bắt đầu bán, có đơn hoặc không còn cho chỉnh sửa.

### addSkuPrice

`POST /admin/events/{event_id}/price-tiers/{tier_id}/prices` · **ADMIN**

**Đổi giá hoặc hẹn giờ đổi giá cho hạng vé (chỉ INSERT ticket_type_price)**

Thêm phiên bản giá mới cho hạng vé (ticket_type). Cho phép cả sau khi mở bán; event đã huỷ trả 409 EVENT_LOCKED. effective_from mặc định là now(); đặt ở tương lai để hẹn giờ đổi giá. Giá chốt theo thời điểm giữ chỗ.

| Parameter | Location | Type | Required | Constraints | Description |
| --- | --- | --- | --- | --- | --- |
| `event_id` | path | `string (uuid)` | Có | — | — |
| `tier_id` | path | `string (uuid)` | Có | — | — |

**Request Body**

Bắt buộc.

`application/json` · [`SkuPriceInput`](API_SCHEMAS.md#skupriceinput)

**Responses**

| Status | Content Type | Schema | Description | Example Codes | Headers |
| --- | --- | --- | --- | --- | --- |
| `201` | `application/json` | [`SkuPrice`](API_SCHEMAS.md#skuprice) | Đã thêm phiên bản giá của hạng vé. | — | — |
| `400` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | VALIDATION_ERROR | `VALIDATION_ERROR` | — |
| `401` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | UNAUTHORIZED | `UNAUTHORIZED` | — |
| `403` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | FORBIDDEN | — | — |
| `404` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | NOT_FOUND | — | — |
| `409` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | Sự kiện đã huỷ (EVENT_LOCKED). | — | — |

- `400` · `VALIDATION_ERROR` · Dữ liệu không hợp lệ
- `401` · `UNAUTHORIZED` · Thiếu phiên hoặc phiên không hợp lệ

### putZonePrices

`PUT /admin/events/{event_id}/zone-prices` · **ADMIN**

**Gán hạng vé (ticket_type) cho từng khu và sinh lựa chọn bán (sku)**

Admin thay toàn bộ danh sách gán hạng vé (ticket_type) cho khu và sinh các lựa chọn bán (sku: 1 SKU cho mỗi cặp ghế + hạng ở khu ngồi, 1 SKU cho mỗi cặp khu + hạng ở khu đứng) trong cùng giao dịch. Gửi lại cùng cấu hình cho ra cùng tập SKU. Áp dụng cùng quy tắc khóa như PUT price-tiers: event DRAFT hoặc PUBLISHED, chưa có đơn và không có suất đã công bố (SCHEDULED) đã tới giờ mở bán. Mỗi zone_id chỉ xuất hiện một lần. Khu phải thuộc layout đã chọn của sự kiện. Hạng vé (ticket_type_id / price_tier_id) phải thuộc đúng sự kiện. Cho phép cấu hình chưa đủ khu trước bước công bố. Các khu đang tắt bán (sales_enabled = false) bị bỏ khỏi danh sách gửi lên vẫn giữ nguyên cấu hình hạng vé, display_name, SKU và trạng thái tắt bán đã lưu. Toàn bộ thay đổi trong cùng transaction; lỗi thì rollback. Search làm mới cache sau commit.

| Parameter | Location | Type | Required | Constraints | Description |
| --- | --- | --- | --- | --- | --- |
| `event_id` | path | `string (uuid)` | Có | — | — |

**Request Body**

Bắt buộc.

`application/json` · `array` · [`ZonePriceInput`](API_SCHEMAS.md#zonepriceinput)

**Responses**

| Status | Content Type | Schema | Description | Example Codes | Headers |
| --- | --- | --- | --- | --- | --- |
| `200` | `application/json` | [`ZoneSkuPreview`](API_SCHEMAS.md#zoneskupreview) | Đã lưu cấu hình khu và sinh SKU; trả về thông tin xem trước số SKU. | — | — |
| `400` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | Dữ liệu khu hoặc tham chiếu hạng giá không hợp lệ. | `VALIDATION_ERROR` | — |
| `401` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | UNAUTHORIZED | `UNAUTHORIZED` | — |
| `403` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | FORBIDDEN | — | — |
| `404` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | NOT_FOUND | — | — |
| `409` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | Cấu hình giá đã bị khóa. | `EVENT_LOCKED` | — |

- `400` · `VALIDATION_ERROR` · Khu hoặc hạng giá không thuộc cấu hình của sự kiện.
- `401` · `UNAUTHORIZED` · Thiếu phiên hoặc phiên không hợp lệ
- `409` · `EVENT_LOCKED` · Sự kiện đã bắt đầu bán, có đơn hoặc không còn cho chỉnh sửa.

### previewZonePrices

`POST /admin/events/{event_id}/zone-prices/preview` · **ADMIN**

**Xem trước số lựa chọn bán (sku) sẽ được tạo khi gán hạng vé cho khu**

Tính trước tổng số SKU (ghế ngồi và khu đứng) và chi tiết theo từng khu khi áp dụng cấu hình gán hạng vé (ticket_type) cho khu mà không ghi vào DB. Kiểm tra khu thuộc sơ đồ đã chọn của sự kiện và hạng vé thuộc đúng sự kiện. Ví dụ: khu A có 10 ghế VIP và khu B có 15 ghế Standard → trả tổng 25 SKU.

| Parameter | Location | Type | Required | Constraints | Description |
| --- | --- | --- | --- | --- | --- |
| `event_id` | path | `string (uuid)` | Có | — | — |

**Request Body**

Bắt buộc.

`application/json` · `array` · [`ZonePriceInput`](API_SCHEMAS.md#zonepriceinput)

**Responses**

| Status | Content Type | Schema | Description | Example Codes | Headers |
| --- | --- | --- | --- | --- | --- |
| `200` | `application/json` | [`ZoneSkuPreview`](API_SCHEMAS.md#zoneskupreview) | Kết quả xem trước số SKU được tạo. | — | — |
| `400` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | VALIDATION_ERROR | `VALIDATION_ERROR` | — |
| `401` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | UNAUTHORIZED | `UNAUTHORIZED` | — |
| `403` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | FORBIDDEN | — | — |
| `404` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | NOT_FOUND | — | — |

- `400` · `VALIDATION_ERROR` · Dữ liệu không hợp lệ
- `401` · `UNAUTHORIZED` · Thiếu phiên hoặc phiên không hợp lệ

### updateZoneSales

`PATCH /admin/events/{event_id}/zones/sales` · **ADMIN**

**Bật hoặc tắt bán một hay nhiều khu của sự kiện DRAFT**

Admin bật hoặc tắt mở bán (sales_enabled) cho một hay nhiều khu thuộc sơ đồ đã chọn khi sự kiện còn ở trạng thái DRAFT, kể cả các khu chưa được gán hạng vé (ticket_type). Trạng thái áp dụng độc lập theo từng sự kiện (event_zone.sales_enabled), không ảnh hưởng sự kiện khác dùng chung layout. Kiểm tra toàn bộ danh sách zone_ids trước khi ghi: từ chối toàn bộ lô với 400 VALIDATION_ERROR nếu danh sách rỗng, có phần tử trùng lặp, sự kiện chưa chọn seat_layout_id, hoặc có bất kỳ khu nào nằm ngoài layout đã chọn. Sự kiện đã PUBLISHED hoặc CANCELLED trả 409 EVENT_LOCKED. Khi đổi trạng thái bán, hệ thống giữ nguyên tồn kho, SKU và cấu hình giá đã lưu của khu; khi bật bán lại một khu, cấu hình hạng vé và display_name đã lưu trước đó (nếu có) được dùng lại tự động.

| Parameter | Location | Type | Required | Constraints | Description |
| --- | --- | --- | --- | --- | --- |
| `event_id` | path | `string (uuid)` | Có | — | — |

**Request Body**

Bắt buộc.

`application/json` · [`ZoneSalesInput`](API_SCHEMAS.md#zonesalesinput)

**Responses**

| Status | Content Type | Schema | Description | Example Codes | Headers |
| --- | --- | --- | --- | --- | --- |
| `200` | `application/json` | [`EventDetail`](API_SCHEMAS.md#eventdetail) | Đã cập nhật trạng thái bán của các khu; trả về chi tiết sự kiện mới nhất. | — | — |
| `400` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | Danh sách khu rỗng, trùng lặp, sự kiện chưa chọn sơ đồ hoặc có khu ngoài sơ đồ đã chọn (VALIDATION_ERROR). | `VALIDATION_ERROR` | — |
| `401` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | UNAUTHORIZED | `UNAUTHORIZED` | — |
| `403` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | FORBIDDEN | — | — |
| `404` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | NOT_FOUND | — | — |
| `409` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | Sự kiện không còn ở trạng thái DRAFT (EVENT_LOCKED). | `EVENT_LOCKED` | — |

- `400` · `VALIDATION_ERROR` · Khu không thuộc sơ đồ đã chọn của sự kiện hoặc bị trùng lặp.
- `401` · `UNAUTHORIZED` · Thiếu phiên hoặc phiên không hợp lệ
- `409` · `EVENT_LOCKED` · Chỉ có thể bật hoặc tắt bán khu khi sự kiện còn DRAFT.

### publishEvent

`POST /admin/events/{event_id}/publish` · **ADMIN**

**DRAFT → PUBLISHED; các suất chuyển SCHEDULED**

Công bố nguyên tử sự kiện DRAFT khi có ít nhất một suất chưa hủy, layout đã công bố, sân còn hoạt động, thời gian suất hợp lệ (chưa qua giờ đóng bán), có ít nhất một khu bật bán (sales_enabled = true) và mọi khu bật bán đều có hạng vé và mức giá hợp lệ thuộc sự kiện. Các khu đã tắt bán (sales_enabled = false) không bắt buộc có hạng vé và được loại khỏi kênh bán công khai. Thiếu cấu hình trả 422 EVENT_INCOMPLETE. Suất DRAFT chuyển SCHEDULED; giữ nguyên tồn kho hiện có, kể cả BLOCKED, chỉ bổ sung dòng thiếu. Gửi lại sự kiện PUBLISHED trả dữ liệu hiện tại. CANCELLED trả EVENT_LOCKED. Cache làm mới sau commit. Hệ thống tính ON_SALE khi tới giờ, không lưu trạng thái đó.

| Parameter | Location | Type | Required | Constraints | Description |
| --- | --- | --- | --- | --- | --- |
| `event_id` | path | `string (uuid)` | Có | — | — |

**Responses**

| Status | Content Type | Schema | Description | Example Codes | Headers |
| --- | --- | --- | --- | --- | --- |
| `200` | `application/json` | [`EventDetail`](API_SCHEMAS.md#eventdetail) | OK | — | — |
| `401` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | UNAUTHORIZED | `UNAUTHORIZED` | — |
| `403` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | FORBIDDEN | — | — |
| `404` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | NOT_FOUND | — | — |
| `409` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | EVENT_LOCKED | `EVENT_LOCKED` | — |
| `422` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | Thiếu suất, thiếu giá hoặc khu chưa có hạng (EVENT_INCOMPLETE) | — | — |

- `401` · `UNAUTHORIZED` · Thiếu phiên hoặc phiên không hợp lệ
- `409` · `EVENT_LOCKED` · Sự kiện đã kết thúc hoặc hủy.

### cancelEvent

`POST /admin/events/{event_id}/cancel` · **ADMIN**

**Huỷ sự kiện (chỉ khi chưa suất nào ON_SALE)**

| Parameter | Location | Type | Required | Constraints | Description |
| --- | --- | --- | --- | --- | --- |
| `event_id` | path | `string (uuid)` | Có | — | — |

**Request Body**

Bắt buộc.

`application/json` · `object`

| Field | Type | Required | Constraints | Description |
| --- | --- | --- | --- | --- |
| `reason` | `string` | Có | Min length `3` | — |

**Responses**

| Status | Content Type | Schema | Description | Example Codes | Headers |
| --- | --- | --- | --- | --- | --- |
| `200` | — | — | OK | — | — |
| `409` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | EVENT_LOCKED | — | — |

### updateEventVisibility

`PUT /admin/events/{event_id}/visibility` · **ADMIN**

**Ẩn hoặc hiển thị lại sự kiện đã công bố**

Đổi trạng thái hiển thị công khai (visible) của sự kiện đang PUBLISHED. Chỉ áp dụng cho sự kiện PUBLISHED; DRAFT hoặc CANCELLED trả 409 EVENT_LOCKED. Khi visible = false, sự kiện bị ẩn khỏi tìm kiếm công khai, truy cập trực tiếp bằng ID trả 404 NOT_FOUND và yêu cầu giữ chỗ mới bị từ chối với 409 SHOWTIME_NOT_ON_SALE (các đơn đang giữ và vé đã phát giữ nguyên). Gửi cùng giá trị visible hiện tại là idempotent: trả 200 với trạng thái hiện tại, không ghi thêm dòng audit_log.

| Parameter | Location | Type | Required | Constraints | Description |
| --- | --- | --- | --- | --- | --- |
| `event_id` | path | `string (uuid)` | Có | — | — |

**Request Body**

Bắt buộc.

`application/json` · [`EventVisibilityInput`](API_SCHEMAS.md#eventvisibilityinput)

**Responses**

| Status | Content Type | Schema | Description | Example Codes | Headers |
| --- | --- | --- | --- | --- | --- |
| `200` | `application/json` | [`EventDetail`](API_SCHEMAS.md#eventdetail) | Trạng thái hiển thị hiện tại của sự kiện. | — | — |
| `400` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | VALIDATION_ERROR | `VALIDATION_ERROR` | — |
| `401` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | UNAUTHORIZED | `UNAUTHORIZED` | — |
| `403` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | FORBIDDEN | — | — |
| `404` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | NOT_FOUND | — | — |
| `409` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | EVENT_LOCKED (sự kiện chưa công bố hoặc đã hủy) | `EVENT_LOCKED` | — |

- `400` · `VALIDATION_ERROR` · Dữ liệu không hợp lệ
- `401` · `UNAUTHORIZED` · Thiếu phiên hoặc phiên không hợp lệ
- `409` · `EVENT_LOCKED` · Chỉ có thể ẩn hoặc hiển thị lại sự kiện đã công bố.

### createShowtime

`POST /admin/events/{event_id}/showtimes` · **ADMIN**

**Tạo suất**

Tạo suất diễn gắn với seat_layout_id đã PUBLISHED thuộc đúng sân đó. Mỗi sự kiện Bóng đá có tối đa một suất chưa hủy; tạo suất thứ hai trả VALIDATION_ERROR. Mọi suất của sự kiện đã chọn layout phải dùng cùng layout đó. Sự kiện cũ chưa chọn layout vẫn có thể dùng địa điểm riêng cho từng suất. Sự kiện phải là DRAFT hoặc PUBLISHED; trạng thái CANCELLED trả EVENT_LOCKED. Tạo tồn kho của phiên bản đã chọn trong cùng transaction và làm mới cache sau commit.

| Parameter | Location | Type | Required | Constraints | Description |
| --- | --- | --- | --- | --- | --- |
| `event_id` | path | `string (uuid)` | Có | — | — |

**Request Body**

Bắt buộc.

`application/json` · [`ShowtimeInput`](API_SCHEMAS.md#showtimeinput)

**Responses**

| Status | Content Type | Schema | Description | Example Codes | Headers |
| --- | --- | --- | --- | --- | --- |
| `201` | `application/json` | [`Showtime`](API_SCHEMAS.md#showtime) | OK | — | — |
| `400` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | VALIDATION_ERROR | `VALIDATION_ERROR` | — |
| `404` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | NOT_FOUND | — | — |
| `409` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | Sự kiện đã kết thúc hoặc hủy (EVENT_LOCKED). | `EVENT_LOCKED` | — |
| `422` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | Sơ đồ sân chưa công bố hoặc không thuộc sân được chọn (INVALID_SEAT_LAYOUT) | `INVALID_SEAT_LAYOUT` | — |

- `400` · `VALIDATION_ERROR` · Dữ liệu không hợp lệ
- `409` · `EVENT_LOCKED` · Không thể thêm suất vào sự kiện đã kết thúc hoặc hủy.
- `422` · `INVALID_SEAT_LAYOUT` · Sơ đồ sân phải ở trạng thái PUBLISHED và thuộc đúng sân đã chọn.

### updateShowtime

`PATCH /admin/showtimes/{showtime_id}` · **ADMIN**

**Sửa suất (suất DRAFT, hoặc suất SCHEDULED trước sale_opens_at)**

Cập nhật thông tin suất diễn trước thời điểm mở bán hiện tại, không áp default cho trường không gửi hoặc null. Sự kiện CANCELLED trả EVENT_LOCKED; suất đã hủy hoặc đã tới giờ mở bán trả SHOWTIME_LOCKED. Nếu đổi seat_layout_id thì sơ đồ phải đã PUBLISHED và thuộc đúng sân. Đổi sơ đồ chỉ được khi chưa có đơn hoặc tồn kho HELD/SOLD/BLOCKED. Metadata, tồn kho và sự kiện làm mới cache được xử lý trong cùng transaction.

| Parameter | Location | Type | Required | Constraints | Description |
| --- | --- | --- | --- | --- | --- |
| `showtime_id` | path | `string (uuid)` | Có | — | — |

**Request Body**

Bắt buộc.

`application/json` · [`ShowtimeInput`](API_SCHEMAS.md#showtimeinput)

**Responses**

| Status | Content Type | Schema | Description | Example Codes | Headers |
| --- | --- | --- | --- | --- | --- |
| `200` | `application/json` | [`Showtime`](API_SCHEMAS.md#showtime) | OK | — | — |
| `400` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | VALIDATION_ERROR | `VALIDATION_ERROR` | — |
| `404` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | NOT_FOUND | — | — |
| `409` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | SHOWTIME_LOCKED hoặc EVENT_LOCKED | `SHOWTIME_LOCKED` | — |
| `422` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | Sơ đồ sân chưa công bố hoặc không thuộc sân được chọn (INVALID_SEAT_LAYOUT) | `INVALID_SEAT_LAYOUT` | — |

- `400` · `VALIDATION_ERROR` · Dữ liệu không hợp lệ
- `409` · `SHOWTIME_LOCKED` · Suất diễn đã mở bán, không thể chỉnh sửa.
- `422` · `INVALID_SEAT_LAYOUT` · Sơ đồ sân phải ở trạng thái PUBLISHED và thuộc đúng sân đã chọn.

### cancelShowtime

`POST /admin/showtimes/{showtime_id}/cancel` · **ADMIN**

**Huỷ suất chưa mở bán**

| Parameter | Location | Type | Required | Constraints | Description |
| --- | --- | --- | --- | --- | --- |
| `showtime_id` | path | `string (uuid)` | Có | — | — |

**Request Body**

Bắt buộc.

`application/json` · `object`

| Field | Type | Required | Constraints | Description |
| --- | --- | --- | --- | --- |
| `reason` | `string` | Có | Min length `3` | — |

**Responses**

| Status | Content Type | Schema | Description | Example Codes | Headers |
| --- | --- | --- | --- | --- | --- |
| `200` | — | — | OK | — | — |
| `409` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | SHOWTIME_LOCKED | — | — |

### blockSeats

`POST /admin/showtimes/{showtime_id}/seats/block` · **ADMIN**

**block seats**

ADMIN thay đổi ghế theo suất, nguyên tử toàn bộ danh sách; hỗ trợ suất DRAFT. AVAILABLE hoặc HELD có held_until < giờ hiện tại được khóa; HELD còn hạn và SOLD trả SEAT_TAKEN. Mở khóa chỉ chấp nhận BLOCKED hoặc AVAILABLE. Gửi lại trạng thái đích thành công, không ghi thêm lịch sử. Ghế ngoài sơ đồ, danh sách rỗng/trùng/null trả VALIDATION_ERROR. Event CANCELLED trả EVENT_LOCKED; suất CANCELLED hoặc đã kết thúc trả SHOWTIME_LOCKED. Lý do khóa được lưu; dữ liệu và sự kiện làm mới cache cùng transaction.

| Parameter | Location | Type | Required | Constraints | Description |
| --- | --- | --- | --- | --- | --- |
| `showtime_id` | path | `string (uuid)` | Có | — | — |

**Request Body**

Bắt buộc.

`application/json` · `object`

| Field | Type | Required | Constraints | Description |
| --- | --- | --- | --- | --- |
| `seat_ids` | `array` · `string (uuid)` | Có | Min items `1`<br>Max items `200` | — |
| `reason` | `string` | Có | Min length `1`<br>Max length `1000`<br>Pattern `"[\\s\\S]*\\S[\\s\\S]*"` | — |

**Responses**

| Status | Content Type | Schema | Description | Example Codes | Headers |
| --- | --- | --- | --- | --- | --- |
| `200` | — | — | OK | — | — |
| `400` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | VALIDATION_ERROR | `VALIDATION_ERROR` | — |
| `401` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | UNAUTHORIZED | `UNAUTHORIZED` | — |
| `403` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | FORBIDDEN | — | — |
| `404` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | NOT_FOUND | — | — |
| `409` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | SEAT_TAKEN, EVENT_LOCKED hoặc SHOWTIME_LOCKED. | `SEAT_TAKEN` | — |

- `400` · `VALIDATION_ERROR` · Dữ liệu không hợp lệ
- `401` · `UNAUTHORIZED` · Thiếu phiên hoặc phiên không hợp lệ
- `409` · `SEAT_TAKEN` · Danh sách chưa được thay đổi.

### unblockSeats

`POST /admin/showtimes/{showtime_id}/seats/unblock` · **ADMIN**

**unblock seats**

ADMIN thay đổi ghế theo suất, nguyên tử toàn bộ danh sách; hỗ trợ suất DRAFT. AVAILABLE hoặc HELD có held_until < giờ hiện tại được khóa; HELD còn hạn và SOLD trả SEAT_TAKEN. Mở khóa chỉ chấp nhận BLOCKED hoặc AVAILABLE. Gửi lại trạng thái đích thành công, không ghi thêm lịch sử. Ghế ngoài sơ đồ, danh sách rỗng/trùng/null trả VALIDATION_ERROR. Event CANCELLED trả EVENT_LOCKED; suất CANCELLED hoặc đã kết thúc trả SHOWTIME_LOCKED. Lý do khóa được lưu; dữ liệu và sự kiện làm mới cache cùng transaction.

| Parameter | Location | Type | Required | Constraints | Description |
| --- | --- | --- | --- | --- | --- |
| `showtime_id` | path | `string (uuid)` | Có | — | — |

**Request Body**

Bắt buộc.

`application/json` · `object`

| Field | Type | Required | Constraints | Description |
| --- | --- | --- | --- | --- |
| `seat_ids` | `array` · `string (uuid)` | Có | Min items `1`<br>Max items `200` | — |

**Responses**

| Status | Content Type | Schema | Description | Example Codes | Headers |
| --- | --- | --- | --- | --- | --- |
| `200` | — | — | OK | — | — |
| `400` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | VALIDATION_ERROR | `VALIDATION_ERROR` | — |
| `401` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | UNAUTHORIZED | `UNAUTHORIZED` | — |
| `403` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | FORBIDDEN | — | — |
| `404` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | NOT_FOUND | — | — |
| `409` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | SEAT_TAKEN, EVENT_LOCKED hoặc SHOWTIME_LOCKED. | `SEAT_TAKEN` | — |

- `400` · `VALIDATION_ERROR` · Dữ liệu không hợp lệ
- `401` · `UNAUTHORIZED` · Thiếu phiên hoặc phiên không hợp lệ
- `409` · `SEAT_TAKEN` · Danh sách chưa được thay đổi.

## Admin Workspace

| Operation | Method | Path |
| --- | --- | --- |
| [`getAdminLayoutTree`](#getadminlayouttree) | `GET` | `/admin/venues/{venue_id}/layout-tree` |

### getAdminLayoutTree

`GET /admin/venues/{venue_id}/layout-tree` · **ADMIN**

**Cây phiên bản sơ đồ theo loại**

Chỉ ADMIN. Chọn FOOTBALL hoặc CONCERT để lấy đúng loại layout của sân, theo phiên bản giảm dần. Cây không phụ thuộc file nhập tạm; tải ghế qua API chi tiết zone hiện có. Không cho sửa hình học. Lỗi 400 VALIDATION_ERROR hoặc 404 NOT_FOUND.

| Parameter | Location | Type | Required | Constraints | Description |
| --- | --- | --- | --- | --- | --- |
| `venue_id` | path | `string (uuid)` | Có | — | — |
| `layout_type` | query | [`LayoutType`](API_SCHEMAS.md#layouttype) | Có | — | — |
| `cursor` | query | `string` | Không | — | — |
| `limit` | query | `integer` | Không | Mặc định `20`<br>Min `1`<br>Max `100` | — |

**Responses**

| Status | Content Type | Schema | Description | Example Codes | Headers |
| --- | --- | --- | --- | --- | --- |
| `200` | `application/json` | [`AdminLayoutTree`](API_SCHEMAS.md#adminlayouttree) | Cây phiên bản của loại layout được chọn | — | — |
| `400` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | VALIDATION_ERROR | `VALIDATION_ERROR` | — |
| `401` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | UNAUTHORIZED | `UNAUTHORIZED` | — |
| `403` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | FORBIDDEN | — | — |
| `404` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | NOT_FOUND | — | — |

**Response 200 · Example**

```json
{
  "venue_id": "019a0000-0000-7000-8000-000000000001",
  "layout_type": "FOOTBALL",
  "data": [],
  "next_cursor": null
}
```

- `400` · `VALIDATION_ERROR` · Dữ liệu không hợp lệ
- `401` · `UNAUTHORIZED` · Thiếu phiên hoặc phiên không hợp lệ

## Admin Operations

| Operation | Method | Path |
| --- | --- | --- |
| [`adminListOrders`](#adminlistorders) | `GET` | `/admin/orders` |
| [`adminGetOrder`](#admingetorder) | `GET` | `/admin/orders/{order_id}` |
| [`resolveReview`](#resolvereview) | `POST` | `/admin/orders/{order_id}/resolve-review` |
| [`reconcileOrder`](#reconcileorder) | `POST` | `/admin/orders/{order_id}/reconcile` |
| [`adminListTickets`](#adminlisttickets) | `GET` | `/admin/tickets` |
| [`voidTicket`](#voidticket) | `POST` | `/admin/tickets/{ticket_id}/void` |
| [`reissueTicketQr`](#reissueticketqr) | `POST` | `/admin/tickets/{ticket_id}/reissue-qr` |
| [`adminResendTicket`](#adminresendticket) | `POST` | `/admin/tickets/{ticket_id}/resend` |
| [`listAuditLogs`](#listauditlogs) | `GET` | `/admin/audit-logs` |

### adminListOrders

`GET /admin/orders` · **ADMIN**

**Tra cứu đơn**

Chỉ ADMIN; đọc đơn của mọi buyer, không thay đổi dữ liệu. Các bộ lọc kết hợp bằng AND;
event_id lọc theo showtime.event_id. Sắp xếp created_at DESC, id DESC;
phân trang keyset như GET /orders, next_cursor null ở trang cuối, limit từ 1 đến 100.
q sau trim phải dài 3–254 ký tự và khớp CHÍNH XÁC một trong: mã đơn
(upper(code) = upper(q)), email (lower(buyer_email) = lower(q)),
hoặc SĐT (buyer_phone = q, giữ nguyên định dạng). Không dùng LIKE; % và _ là ký tự thường.
Không log q. q sai độ dài, cursor hỏng hoặc limit ngoài khoảng → 400 VALIDATION_ERROR.
Ví dụ lỗi q: {"status":400,"code":"VALIDATION_ERROR","detail":"q sau trim phải dài 3–254 ký tự"}.
Ví dụ cursor hỏng: {"status":400,"code":"VALIDATION_ERROR","detail":"Cursor không hợp lệ"}.
Ví dụ limit sai: {"status":400,"code":"VALIDATION_ERROR","detail":"limit phải từ 1 đến 100"}.
Thiếu token: {"status":401,"code":"UNAUTHORIZED"}; BUYER: {"status":403,"code":"FORBIDDEN"}.

| Parameter | Location | Type | Required | Constraints | Description |
| --- | --- | --- | --- | --- | --- |
| `status` | query | [`OrderStatus`](API_SCHEMAS.md#orderstatus) | Không | — | — |
| `event_id` | query | `string (uuid)` | Không | — | — |
| `showtime_id` | query | `string (uuid)` | Không | — | — |
| `q` | query | `string` | Không | — | Khớp chính xác mã đơn/email không phân biệt hoa thường hoặc SĐT nguyên văn; trim rồi kiểm tra 3–254 ký tự |
| `cursor` | query | `string` | Không | — | — |
| `limit` | query | `integer` | Không | Mặc định `20`<br>Min `1`<br>Max `100` | — |

**Responses**

| Status | Content Type | Schema | Description | Example Codes | Headers |
| --- | --- | --- | --- | --- | --- |
| `200` | `application/json` | [`Page`](API_SCHEMAS.md#page) + `object` | OK | — | — |
| `400` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | VALIDATION_ERROR | `VALIDATION_ERROR` | — |
| `401` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | UNAUTHORIZED | `UNAUTHORIZED` | — |
| `403` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | FORBIDDEN | — | — |

**`200` · `application/json`** · [`Page`](API_SCHEMAS.md#page) + `object`

**allOf #2** · `object`

| Field | Type | Required | Constraints | Description |
| --- | --- | --- | --- | --- |
| `data` | `array` · [`Order`](API_SCHEMAS.md#order) | Không | — | — |

- `400` · `VALIDATION_ERROR` · Dữ liệu không hợp lệ
- `401` · `UNAUTHORIZED` · Thiếu phiên hoặc phiên không hợp lệ

### adminGetOrder

`GET /admin/orders/{order_id}` · **ADMIN**

**Chi tiết đơn, lịch sử trạng thái và các giao dịch**

Chỉ ADMIN; đọc đơn của mọi buyer gồm items, buyer, payments và history, không thay đổi dữ liệu.
payments sắp xếp created_at ASC, id ASC; last_response_code lấy từ payment_transaction
mới nhất theo received_at của từng intent. Không có payment thì payments là mảng rỗng.
Không trả payment_url của PaymentIntent (không có trường hoặc null), không lộ URL thanh toán.
history sắp xếp at ASC, id ASC; actor là email của order_status_history.actor_id
(JOIN users), hoặc "SYSTEM" khi actor_id NULL.
Thiếu token: {"status":401,"code":"UNAUTHORIZED"}; BUYER: {"status":403,"code":"FORBIDDEN"}.
Đơn không tồn tại: {"status":404,"code":"NOT_FOUND","detail":"Không tìm thấy đơn"}.

| Parameter | Location | Type | Required | Constraints | Description |
| --- | --- | --- | --- | --- | --- |
| `order_id` | path | `string (uuid)` | Có | — | — |

**Responses**

| Status | Content Type | Schema | Description | Example Codes | Headers |
| --- | --- | --- | --- | --- | --- |
| `200` | `application/json` | [`Order`](API_SCHEMAS.md#order) + `object` | OK | — | — |
| `401` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | UNAUTHORIZED | `UNAUTHORIZED` | — |
| `403` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | FORBIDDEN | — | — |
| `404` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | NOT_FOUND | — | — |

**`200` · `application/json`** · [`Order`](API_SCHEMAS.md#order) + `object`

**allOf #2** · `object`

| Field | Type | Required | Constraints | Description |
| --- | --- | --- | --- | --- |
| `payments` | `array` · [`PaymentIntent`](API_SCHEMAS.md#paymentintent) | Không | — | — |
| `history` | `array` · `object` | Không | — | — |

**`history`[]** · `object`

| Field | Type | Required | Constraints | Description |
| --- | --- | --- | --- | --- |
| `status` | [`OrderStatus`](API_SCHEMAS.md#orderstatus) | Không | — | — |
| `at` | `string (date-time)` | Không | — | — |
| `actor` | `string` | Không | — | — |

- `401` · `UNAUTHORIZED` · Thiếu phiên hoặc phiên không hợp lệ

### resolveReview

`POST /admin/orders/{order_id}/resolve-review` · **ADMIN**

**Xử lý đơn NEEDS_REVIEW**

Chỉ ADMIN; bắt buộc Idempotency-Key và reason. Khoá đơn FOR UPDATE, chỉ xử lý NEEDS_REVIEW.
Cùng key và body trả kết quả cũ; cùng key khác body → IDEMPOTENCY_CONFLICT.
ISSUE_TICKETS phải lấy lại toàn bộ tồn kho cũ theo order_item, không đổi ghế:
ghế AVAILABLE hoặc HELD quá hạn (held_until < now) → SOLD với order_id của đơn;
khu đứng tăng sold theo quantity khi capacity - sold - held đủ. Thiếu ghế → SEAT_TAKEN
(không kèm gợi ý ghế), thiếu khu đứng → NOT_ENOUGH_STOCK; rollback toàn bộ thao tác.
Suất đã diễn (ends_at <= now) hoặc CANCELLED → ORDER_STATE_INVALID; đã đóng bán
nhưng chưa diễn vẫn được xử lý. Thành công chuyển đơn PAID, paid_at = now, ghi history
NEEDS_REVIEW → PAID với actor_id admin và reason, phát vé cùng ticket.issued,
order.paid và email vé qua outbox. Thiếu thông tin người mua trả 409 ORDER_STATE_INVALID trước khi lấy lại tồn kho.
REFUND chỉ đánh dấu REJECTED sau khi admin hoàn thủ công trên VNPay, ghi history;
không gọi API hoàn tiền và không giải phóng tồn kho vì đơn không còn giữ.
Mọi thay đổi, history, audit_log trước/sau, outbox và realtime nằm trong cùng transaction.

| Parameter | Location | Type | Required | Constraints | Description |
| --- | --- | --- | --- | --- | --- |
| `order_id` | path | `string (uuid)` | Có | — | — |
| `Idempotency-Key` | header | `string (uuid)` | Có | — | UUID do client sinh; lưu 24 giờ |

**Request Body**

Bắt buộc.

`application/json` · `object`

| Field | Type | Required | Constraints | Description |
| --- | --- | --- | --- | --- |
| `action` | `string` | Có | Giá trị `["ISSUE_TICKETS", "REFUND"]` | REFUND chỉ đánh dấu đơn REJECTED sau khi admin đã hoàn tiền thủ công trên cổng VNPay. Hệ thống không gọi API hoàn tiền. |
| `reason` | `string` | Có | — | — |

**Responses**

| Status | Content Type | Schema | Description | Example Codes | Headers |
| --- | --- | --- | --- | --- | --- |
| `200` | `application/json` | [`Order`](API_SCHEMAS.md#order) | Đơn chuyển PAID (đã phát vé) hoặc REJECTED | — | — |
| `400` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | VALIDATION_ERROR | `VALIDATION_ERROR` | — |
| `401` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | UNAUTHORIZED | `UNAUTHORIZED` | — |
| `403` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | FORBIDDEN | — | — |
| `404` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | NOT_FOUND | — | — |
| `409` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | ORDER_STATE_INVALID (đơn không NEEDS_REVIEW hoặc suất đã diễn/huỷ), SEAT_TAKEN, NOT_ENOUGH_STOCK hoặc IDEMPOTENCY_CONFLICT. | `ORDER_STATE_INVALID`<br>`ORDER_STATE_INVALID`<br>`SEAT_TAKEN`<br>`NOT_ENOUGH_STOCK`<br>`IDEMPOTENCY_CONFLICT` | — |

- `400` · `VALIDATION_ERROR` · Dữ liệu không hợp lệ
- `401` · `UNAUTHORIZED` · Thiếu phiên hoặc phiên không hợp lệ
- `409` · `ORDER_STATE_INVALID` · Đơn không ở trạng thái NEEDS_REVIEW.
- `409` · `ORDER_STATE_INVALID` · Suất đã diễn hoặc đã bị huỷ.
- `409` · `SEAT_TAKEN` · Không thể lấy lại toàn bộ ghế cũ của đơn.
- `409` · `NOT_ENOUGH_STOCK` · Tồn kho còn lại nhỏ hơn quantity của đơn.
- `409` · `IDEMPOTENCY_CONFLICT` · Key đã được dùng với body khác.

### reconcileOrder

`POST /admin/orders/{order_id}/reconcile` · **ADMIN**

**Gọi querydr ngay để đối soát với VNPay**

| Parameter | Location | Type | Required | Constraints | Description |
| --- | --- | --- | --- | --- | --- |
| `order_id` | path | `string (uuid)` | Có | — | — |

**Responses**

| Status | Content Type | Schema | Description | Example Codes | Headers |
| --- | --- | --- | --- | --- | --- |
| `200` | `application/json` | [`PaymentIntent`](API_SCHEMAS.md#paymentintent) | Kết quả sau đối soát | — | — |

### adminListTickets

`GET /admin/tickets` · **ADMIN**

**Tra cứu vé**

Chỉ ADMIN; đọc vé của mọi buyer, không thay đổi dữ liệu. Các bộ lọc kết hợp bằng AND;
code khớp chính xác, không phân biệt hoa thường, không dùng LIKE.
Sắp xếp issued_at DESC, id DESC; phân trang keyset như GET /tickets,
next_cursor null ở trang cuối, limit từ 1 đến 100.
Admin KHÔNG BAO GIỜ nhận qr_token: mọi vé đều không có trường hoặc null,
kể cả vé ISSUED và kể cả admin là chủ vé.
Ví dụ cursor hỏng: {"status":400,"code":"VALIDATION_ERROR","detail":"Cursor không hợp lệ"}.
Ví dụ limit sai: {"status":400,"code":"VALIDATION_ERROR","detail":"limit phải từ 1 đến 100"}.
Thiếu token: {"status":401,"code":"UNAUTHORIZED"}; BUYER: {"status":403,"code":"FORBIDDEN"}.

| Parameter | Location | Type | Required | Constraints | Description |
| --- | --- | --- | --- | --- | --- |
| `code` | query | `string` | Không | — | — |
| `order_id` | query | `string (uuid)` | Không | — | — |
| `showtime_id` | query | `string (uuid)` | Không | — | — |
| `status` | query | [`TicketStatus`](API_SCHEMAS.md#ticketstatus) | Không | — | — |
| `cursor` | query | `string` | Không | — | — |
| `limit` | query | `integer` | Không | Mặc định `20`<br>Min `1`<br>Max `100` | — |

**Responses**

| Status | Content Type | Schema | Description | Example Codes | Headers |
| --- | --- | --- | --- | --- | --- |
| `200` | `application/json` | [`Page`](API_SCHEMAS.md#page) + `object` | OK | — | — |
| `400` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | VALIDATION_ERROR | `VALIDATION_ERROR` | — |
| `401` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | UNAUTHORIZED | `UNAUTHORIZED` | — |
| `403` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | FORBIDDEN | — | — |

**`200` · `application/json`** · [`Page`](API_SCHEMAS.md#page) + `object`

**allOf #2** · `object`

| Field | Type | Required | Constraints | Description |
| --- | --- | --- | --- | --- |
| `data` | `array` · [`Ticket`](API_SCHEMAS.md#ticket) | Không | — | — |

- `400` · `VALIDATION_ERROR` · Dữ liệu không hợp lệ
- `401` · `UNAUTHORIZED` · Thiếu phiên hoặc phiên không hợp lệ

### voidTicket

`POST /admin/tickets/{ticket_id}/void` · **ADMIN**

**Vô hiệu vé (bắt buộc lý do)**

Chỉ ADMIN; reason ít nhất 3 ký tự. Khoá vé FOR UPDATE trước khi kiểm trạng thái.
Chỉ ISSUED → VOID, đặt voided_at, không trả qr_token; ghế vẫn SOLD, không mở bán lại.
USED → TICKET_USED, VOID → TICKET_NOT_VALID. Ghi audit VOID_TICKET cùng transaction,
gồm admin, thời điểm, reason và status trước/sau; QR cũ không còn dùng để vào cổng.

| Parameter | Location | Type | Required | Constraints | Description |
| --- | --- | --- | --- | --- | --- |
| `ticket_id` | path | `string (uuid)` | Có | — | — |

**Request Body**

Bắt buộc.

`application/json` · `object`

| Field | Type | Required | Constraints | Description |
| --- | --- | --- | --- | --- |
| `reason` | `string` | Có | Min length `3` | — |

**Responses**

| Status | Content Type | Schema | Description | Example Codes | Headers |
| --- | --- | --- | --- | --- | --- |
| `200` | `application/json` | [`Ticket`](API_SCHEMAS.md#ticket) | OK | — | — |
| `400` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | VALIDATION_ERROR | `VALIDATION_ERROR` | — |
| `401` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | UNAUTHORIZED | `UNAUTHORIZED` | — |
| `403` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | FORBIDDEN | — | — |
| `404` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | NOT_FOUND | — | — |
| `409` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | TICKET_USED nếu vé đã dùng; TICKET_NOT_VALID nếu vé VOID. | `TICKET_USED`<br>`TICKET_NOT_VALID` | — |

- `400` · `VALIDATION_ERROR` · Dữ liệu không hợp lệ
- `401` · `UNAUTHORIZED` · Thiếu phiên hoặc phiên không hợp lệ
- `409` · `TICKET_USED` · Chỉ vô hiệu vé ISSUED.
- `409` · `TICKET_NOT_VALID` · Vé đã bị vô hiệu.

### reissueTicketQr

`POST /admin/tickets/{ticket_id}/reissue-qr` · **ADMIN**

**Cấp lại QR và vô hiệu hóa phiên bản cũ**

Chỉ ADMIN; reason ít nhất 3 ký tự. Khoá vé FOR UPDATE; chỉ vé ISSUED được cấp lại QR.
Tăng qr_version để ký QR mới; Ticket trả về KHÔNG có qr_token
(admin không nhận QR vào cổng), khách nhận QR mới qua gửi lại vé. QR cũ không còn tìm thấy. USED → TICKET_USED, VOID → TICKET_NOT_VALID.
Ghi qr_version trước và sau vào audit REISSUE_QR trong cùng transaction.

| Parameter | Location | Type | Required | Constraints | Description |
| --- | --- | --- | --- | --- | --- |
| `ticket_id` | path | `string (uuid)` | Có | — | — |

**Request Body**

Bắt buộc.

`application/json` · `object`

| Field | Type | Required | Constraints | Description |
| --- | --- | --- | --- | --- |
| `reason` | `string` | Có | Min length `3` | — |

**Responses**

| Status | Content Type | Schema | Description | Example Codes | Headers |
| --- | --- | --- | --- | --- | --- |
| `200` | `application/json` | [`Ticket`](API_SCHEMAS.md#ticket) | OK | — | — |
| `400` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | VALIDATION_ERROR | `VALIDATION_ERROR` | — |
| `401` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | UNAUTHORIZED | `UNAUTHORIZED` | — |
| `403` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | FORBIDDEN | — | — |
| `404` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | NOT_FOUND | — | — |
| `409` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | TICKET_USED nếu vé đã dùng; TICKET_NOT_VALID nếu vé VOID. | `TICKET_USED`<br>`TICKET_NOT_VALID` | — |

- `400` · `VALIDATION_ERROR` · Dữ liệu không hợp lệ
- `401` · `UNAUTHORIZED` · Thiếu phiên hoặc phiên không hợp lệ
- `409` · `TICKET_USED` · Chỉ cấp lại QR cho vé ISSUED.
- `409` · `TICKET_NOT_VALID` · Vé đã bị vô hiệu.

### adminResendTicket

`POST /admin/tickets/{ticket_id}/resend` · **ADMIN**

**Gửi lại vé tới email trên đơn**

Chỉ ADMIN, không rate limit. Khoá vé FOR UPDATE; chỉ vé ISSUED được gửi.
USED → TICKET_USED, VOID → TICKET_NOT_VALID; không có buyer_email → ORDER_STATE_INVALID.
Ghi email qua outbox và audit RESEND_TICKET trong cùng transaction:
before null, after chứa outbox_id, không lưu email trong audit.

| Parameter | Location | Type | Required | Constraints | Description |
| --- | --- | --- | --- | --- | --- |
| `ticket_id` | path | `string (uuid)` | Có | — | — |

**Responses**

| Status | Content Type | Schema | Description | Example Codes | Headers |
| --- | --- | --- | --- | --- | --- |
| `202` | — | — | Đã đưa vào hàng đợi | — | — |
| `401` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | UNAUTHORIZED | `UNAUTHORIZED` | — |
| `403` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | FORBIDDEN | — | — |
| `404` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | NOT_FOUND | — | — |
| `409` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | TICKET_USED, TICKET_NOT_VALID hoặc ORDER_STATE_INVALID khi đơn không có email. | `TICKET_USED`<br>`TICKET_NOT_VALID`<br>`ORDER_STATE_INVALID` | — |

- `401` · `UNAUTHORIZED` · Thiếu phiên hoặc phiên không hợp lệ
- `409` · `TICKET_USED` · Chỉ gửi lại vé ISSUED.
- `409` · `TICKET_NOT_VALID` · Vé đã bị vô hiệu.
- `409` · `ORDER_STATE_INVALID` · Đơn không có buyer_email để gửi vé.

### listAuditLogs

`GET /admin/audit-logs` · **ADMIN**

**Nhật ký thao tác của admin**

Chỉ ADMIN; lọc entity và entity_id, mới nhất trước theo at DESC rồi id DESC. Phân trang keyset cursor, limit từ 1 đến 100; limit hoặc cursor sai trả 400.

| Parameter | Location | Type | Required | Constraints | Description |
| --- | --- | --- | --- | --- | --- |
| `entity` | query | `string` | Không | — | — |
| `entity_id` | query | `string (uuid)` | Không | — | — |
| `cursor` | query | `string` | Không | — | — |
| `limit` | query | `integer` | Không | Mặc định `20`<br>Min `1`<br>Max `100` | — |
| `actor_id` | query | `string (uuid)` | Không | — | — |
| `action` | query | `string` | Không | Max length `100` | — |
| `from` | query | `string (date-time)` | Không | — | — |
| `to` | query | `string (date-time)` | Không | — | — |
| `outcome` | query | `string` | Không | Giá trị `["STARTED", "SUCCEEDED", "FAILED"]` | — |
| `activity_only` | query | `boolean` | Không | Mặc định `false` | Chỉ hoạt động ghi thành công cho feed; loại bỏ request đọc và audit nghiệp vụ trùng |

**Responses**

| Status | Content Type | Schema | Description | Example Codes | Headers |
| --- | --- | --- | --- | --- | --- |
| `200` | `application/json` | [`Page`](API_SCHEMAS.md#page) + `object` | OK | — | — |
| `400` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | VALIDATION_ERROR | `VALIDATION_ERROR` | — |
| `401` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | UNAUTHORIZED | `UNAUTHORIZED` | — |
| `403` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | FORBIDDEN | — | — |

**`200` · `application/json`** · [`Page`](API_SCHEMAS.md#page) + `object`

**allOf #2** · `object`

| Field | Type | Required | Constraints | Description |
| --- | --- | --- | --- | --- |
| `data` | `array` · [`AuditLog`](API_SCHEMAS.md#auditlog) | Không | — | — |

- `400` · `VALIDATION_ERROR` · Dữ liệu không hợp lệ
- `401` · `UNAUTHORIZED` · Thiếu phiên hoặc phiên không hợp lệ

## Admin Reports

| Operation | Method | Path |
| --- | --- | --- |
| [`getAdminDashboard`](#getadmindashboard) | `GET` | `/admin/dashboard` |
| [`queryMetric`](#querymetric) | `GET` | `/admin/reports/metrics` |

### getAdminDashboard

`GET /admin/dashboard` · **ADMIN**

**Tổng quan quản trị**

Chỉ ADMIN. Khoảng [from,to), mặc định 30 ngày, tối đa 366 ngày. Chia ngày/tháng theo Asia/Ho_Chi_Minh. Doanh thu và vé bán theo paid_at của đơn PAID; không tự giảm theo vé VOID. Tỷ lệ bán dùng SOLD/capacity của các suất SCHEDULED có starts_at trong kỳ. Suất sắp diễn và số đang mở bán là snapshot tại computed_at, độc lập khoảng lọc. Kỳ trước có cùng độ dài. Không trả dữ liệu log máy chủ. Lỗi 400 VALIDATION_ERROR.

| Parameter | Location | Type | Required | Constraints | Description |
| --- | --- | --- | --- | --- | --- |
| `from` | query | `string (date-time)` | Không | — | — |
| `to` | query | `string (date-time)` | Không | — | — |
| `group_by` | query | `string` | Không | Giá trị `["day", "month"]`<br>Mặc định `"day"` | — |

**Responses**

| Status | Content Type | Schema | Description | Example Codes | Headers |
| --- | --- | --- | --- | --- | --- |
| `200` | `application/json` | [`AdminDashboard`](API_SCHEMAS.md#admindashboard) | Số liệu và thời điểm tính | — | — |
| `400` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | VALIDATION_ERROR | `VALIDATION_ERROR` | — |
| `401` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | UNAUTHORIZED | `UNAUTHORIZED` | — |
| `403` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | FORBIDDEN | — | — |

- `400` · `VALIDATION_ERROR` · Dữ liệu không hợp lệ
- `401` · `UNAUTHORIZED` · Thiếu phiên hoặc phiên không hợp lệ

### queryMetric

`GET /admin/reports/metrics` · **ADMIN**

**Số liệu bán vé và check-in (dùng cho Admin Copilot)**

Tính trên dữ liệu hiện tại; lọc thời gian theo [from,to), mỗi mốc có thể bỏ qua.
Nhóm day/hour theo UTC; tier/zone theo UUID hạng vé/khu vực.
tickets_sold là tổng quantity của đơn PAID, theo paid_at.
revenue là tổng quantity * unit_price của đơn PAID, theo paid_at, đơn vị VND.
checkins đếm các vé USED khác nhau của đơn PAID, theo lần quét OK đầu tiên.
fill_rate = 100 * tổng sold / tổng capacity, theo starts_at; mẫu bằng 0 trả 0.
group_by=none trả value; các nhóm khác trả series, nhóm không có dữ liệu trả [].
Ví dụ 400 khi from không trước to:
{"status":400,"code":"VALIDATION_ERROR","detail":"from must be earlier than to"}
Ví dụ 401 khi thiếu token: {"status":401,"code":"UNAUTHORIZED"}.
Ví dụ 403 khi người dùng không có vai trò ADMIN: {"status":403,"code":"FORBIDDEN"}.

| Parameter | Location | Type | Required | Constraints | Description |
| --- | --- | --- | --- | --- | --- |
| `metric` | query | `string` | Có | Giá trị `["tickets_sold", "revenue", "fill_rate", "checkins"]` | — |
| `event_id` | query | `string (uuid)` | Không | — | — |
| `showtime_id` | query | `string (uuid)` | Không | — | — |
| `price_tier_id` | query | `string (uuid)` | Không | — | — |
| `from` | query | `string (date-time)` | Không | — | — |
| `to` | query | `string (date-time)` | Không | — | — |
| `group_by` | query | `string` | Không | Giá trị `["none", "day", "hour", "month", "tier", "zone"]`<br>Mặc định `"none"` | — |

**Responses**

| Status | Content Type | Schema | Description | Example Codes | Headers |
| --- | --- | --- | --- | --- | --- |
| `200` | `application/json` | [`MetricResult`](API_SCHEMAS.md#metricresult) | OK | — | — |
| `400` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | VALIDATION_ERROR | `VALIDATION_ERROR` | — |
| `401` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | UNAUTHORIZED | `UNAUTHORIZED` | — |
| `403` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | FORBIDDEN | — | — |

- `400` · `VALIDATION_ERROR` · Dữ liệu không hợp lệ
- `401` · `UNAUTHORIZED` · Thiếu phiên hoặc phiên không hợp lệ

## Venue Setup

| Operation | Method | Path |
| --- | --- | --- |
| [`suggestVenueLocations`](#suggestvenuelocations) | `GET` | `/admin/location-suggestions` |
| [`reverseGeocodeVenueLocation`](#reversegeocodevenuelocation) | `GET` | `/admin/location-reverse-geocode` |

### suggestVenueLocations

`GET /admin/location-suggestions` · **ADMIN**

**Gợi ý địa điểm bằng Geoapify Address Autocomplete**

Proxy server tới Geoapify; chỉ nhận q từ 3 ký tự, debounce 300–500 ms ở client, giới hạn 10 kết quả. API key không gửi về client. Dữ liệu OSM được trả theo điều khoản attribution của Geoapify.

| Parameter | Location | Type | Required | Constraints | Description |
| --- | --- | --- | --- | --- | --- |
| `q` | query | `string` | Có | Min length `3`<br>Max length `200` | — |
| `limit` | query | `integer` | Không | Mặc định `5`<br>Min `1`<br>Max `10` | — |

**Responses**

| Status | Content Type | Schema | Description | Example Codes | Headers |
| --- | --- | --- | --- | --- | --- |
| `200` | `application/json` | `object` | Gợi ý chuẩn hóa, không làm thay đổi vị trí đã lưu. | — | — |
| `400` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | VALIDATION_ERROR | `VALIDATION_ERROR` | — |
| `401` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | UNAUTHORIZED | `UNAUTHORIZED` | — |
| `403` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | FORBIDDEN | — | — |
| `429` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | RATE_LIMITED (kèm header Retry-After) | `RATE_LIMITED` | `Retry-After` · `integer` |
| `503` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | Dịch vụ ngoài không khả dụng (SERVICE_UNAVAILABLE). | `SERVICE_UNAVAILABLE` | — |

**`200` · `application/json`** · `object`

| Field | Type | Required | Constraints | Description |
| --- | --- | --- | --- | --- |
| `data` | `array` · [`LocationSuggestion`](API_SCHEMAS.md#locationsuggestion) | Có | Max items `10` | — |

- `400` · `VALIDATION_ERROR` · Dữ liệu không hợp lệ
- `401` · `UNAUTHORIZED` · Thiếu phiên hoặc phiên không hợp lệ
- `429` · `RATE_LIMITED` · Quá nhiều yêu cầu
- `503` · `SERVICE_UNAVAILABLE` · Dịch vụ không khả dụng

### reverseGeocodeVenueLocation

`GET /admin/location-reverse-geocode` · **ADMIN**

**Chuẩn hóa địa chỉ từ vị trí đã chọn**

Proxy reverse geocode Geoapify sau khi admin chọn điểm hoặc thả marker; không gọi liên tục trong lúc kéo marker.

| Parameter | Location | Type | Required | Constraints | Description |
| --- | --- | --- | --- | --- | --- |
| `lat` | query | `number` | Có | Min `-90`<br>Max `90` | — |
| `lng` | query | `number` | Có | Min `-180`<br>Max `180` | — |

**Responses**

| Status | Content Type | Schema | Description | Example Codes | Headers |
| --- | --- | --- | --- | --- | --- |
| `200` | `application/json` | [`LocationSuggestion`](API_SCHEMAS.md#locationsuggestion) | Địa chỉ chuẩn hóa; tỉnh/thành và quận/huyện có thể thiếu nếu nguồn không cung cấp. | — | — |
| `400` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | VALIDATION_ERROR | `VALIDATION_ERROR` | — |
| `401` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | UNAUTHORIZED | `UNAUTHORIZED` | — |
| `403` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | FORBIDDEN | — | — |
| `404` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | NOT_FOUND | — | — |
| `429` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | RATE_LIMITED (kèm header Retry-After) | `RATE_LIMITED` | `Retry-After` · `integer` |
| `503` | `application/problem+json` | [`Problem`](API_SCHEMAS.md#problem) | Dịch vụ ngoài không khả dụng (SERVICE_UNAVAILABLE). | `SERVICE_UNAVAILABLE` | — |

- `400` · `VALIDATION_ERROR` · Dữ liệu không hợp lệ
- `401` · `UNAUTHORIZED` · Thiếu phiên hoặc phiên không hợp lệ
- `429` · `RATE_LIMITED` · Quá nhiều yêu cầu
- `503` · `SERVICE_UNAVAILABLE` · Dịch vụ không khả dụng
