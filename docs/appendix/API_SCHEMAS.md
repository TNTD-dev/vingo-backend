# Backend API Schemas

Tra cứu 96 named schema của Backend OpenAPI. Cột Required phản ánh sự có mặt của trường theo contract. `Nullable` chỉ rõ trường nhận `null`. `allOf` áp dụng đồng thời các schema được liệt kê. Endpoint và HTTP status nằm trong [Backend API Reference](API_REFERENCE.md).

## Schema Index

- [`ChatStream`](#chatstream) · [`ChatMessageRequest`](#chatmessagerequest) · [`ChatConfirmRequest`](#chatconfirmrequest) · [`ChatBuyer`](#chatbuyer) · [`ChatRejectRequest`](#chatrejectrequest) · [`Problem`](#problem) · [`SeatLayoutImportProblem`](#seatlayoutimportproblem) · [`Page`](#page)
- [`RegisterRequest`](#registerrequest) · [`OtpSession`](#otpsession) · [`LoginResult`](#loginresult) · [`SessionInfo`](#sessioninfo) · [`User`](#user) · [`AttendeeRequest`](#attendeerequest) · [`AttendeeProfile`](#attendeeprofile) · [`Buyer`](#buyer)
- [`EventCategory`](#eventcategory) · [`EventStatus`](#eventstatus) · [`ShowtimeStatus`](#showtimestatus) · [`SeatStatus`](#seatstatus) · [`ZoneKind`](#zonekind) · [`OrderStatus`](#orderstatus) · [`PaymentStatus`](#paymentstatus) · [`TicketStatus`](#ticketstatus)
- [`LayoutType`](#layouttype) · [`ImportRevision`](#importrevision) · [`VenueImportCreate`](#venueimportcreate) · [`VenueImportDraft`](#venueimportdraft) · [`VenueImportPatch`](#venueimportpatch) · [`VenueImportIssue`](#venueimportissue) · [`VenueImportFile`](#venueimportfile) · [`VenueImportSession`](#venueimportsession)
- [`VenueImportResult`](#venueimportresult) · [`VenueImportPage`](#venueimportpage) · [`OverviewGate`](#overviewgate) · [`OverviewArea`](#overviewarea) · [`VenueOverview`](#venueoverview) · [`VenueOverviewPage`](#venueoverviewpage) · [`VenueImportZonePreview`](#venueimportzonepreview) · [`VenueImportPreview`](#venueimportpreview)
- [`AdminLayoutTree`](#adminlayouttree) · [`AdminLayoutTreeVersion`](#adminlayouttreeversion) · [`AdminLayoutTreeZone`](#adminlayouttreezone) · [`Venue`](#venue) · [`VenueInput`](#venueinput) · [`VenueCreateInput`](#venuecreateinput) · [`SeatLayout`](#seatlayout) · [`SeatLayoutBounds`](#seatlayoutbounds)
- [`SeatLayoutZone`](#seatlayoutzone) · [`SeatLayoutZoneDetail`](#seatlayoutzonedetail) · [`SeatLayoutOverview`](#seatlayoutoverview) · [`SeatLayoutPage`](#seatlayoutpage) · [`AdminEventSummary`](#admineventsummary) · [`AdminEventPage`](#admineventpage) · [`EventInput`](#eventinput) · [`EventPatchInput`](#eventpatchinput)
- [`EventCreateInput`](#eventcreateinput) · [`EventSummary`](#eventsummary) · [`EventDetail`](#eventdetail) · [`ZoneSalesInput`](#zonesalesinput) · [`EventVisibilityInput`](#eventvisibilityinput) · [`PriceTierInput`](#pricetierinput) · [`TicketTypeInput`](#tickettypeinput) · [`ZonePriceInput`](#zonepriceinput)
- [`ZoneSkuPreviewItem`](#zoneskupreviewitem) · [`ZoneSkuPreview`](#zoneskupreview) · [`SkuPriceInput`](#skupriceinput) · [`TicketTypePriceInput`](#tickettypepriceinput) · [`SkuPrice`](#skuprice) · [`TicketTypePrice`](#tickettypeprice) · [`PriceTier`](#pricetier) · [`TicketType`](#tickettype)
- [`Sku`](#sku) · [`ShowtimeInput`](#showtimeinput) · [`Showtime`](#showtime) · [`SeatMap`](#seatmap) · [`SeatSuggestion`](#seatsuggestion) · [`HoldRequest`](#holdrequest) · [`HoldStandingLine`](#holdstandingline) · [`OrderItem`](#orderitem)
- [`Order`](#order) · [`AdminUserStatistics`](#adminuserstatistics) · [`AdminAccount`](#adminaccount) · [`AdminAccountPage`](#adminaccountpage) · [`AdminAccountUpdate`](#adminaccountupdate) · [`PaymentIntent`](#paymentintent) · [`Ticket`](#ticket) · [`CheckinResult`](#checkinresult)
- [`StreamEvent`](#streamevent) · [`AuditLog`](#auditlog) · [`AdminDashboard`](#admindashboard) · [`AdminDashboardKpis`](#admindashboardkpis) · [`AdminDashboardShowtime`](#admindashboardshowtime) · [`AdminDashboardVenue`](#admindashboardvenue) · [`MetricResult`](#metricresult) · [`LocationSuggestion`](#locationsuggestion)

## ChatStream

Luồng SSE nguyên bản từ agent.

`string`

## ChatMessageRequest

| Field | Type | Required | Constraints | Description |
| --- | --- | --- | --- | --- |
| `command_id` | `string (uuid)` | Có | — | — |
| `text` | `string` | Có | Min length `1`<br>Max length `4000`<br>Pattern `"^[^\\x00-\\x08\\x0B\\x0C\\x0E-\\x1F]*$"` | — |
| `selection` | `object` | Không | — | — |
| `selection_lines` | `array` · `object` hoặc `null` | Không | Min items `1`<br>Max items `10` | Chọn vé nhiều khu trên sơ đồ chat; không dùng chung với `selection`. |
| `upload_ids` | `array` · `string (uuid)` | Không | Max items `4`<br>Unique items `true` | Mã SVG đã tải trong phiên Admin hiện tại (Backend giữ nguyên thứ tự mảng JSON). |
| `venue_draft` | `object` | Không | Additional properties `true` | Chỉ Admin. Form tạo sân mới đã điền; backend chuyển nguyên cho agent, agent kiểm tra schema. |
| `event_draft` | `object` | Không | Additional properties `true` | Chỉ Admin. Form thông tin sự kiện đã điền; backend chuyển nguyên cho agent, agent kiểm tra schema. |
| `showtime_draft` | `object` | Không | Additional properties `true` | Chỉ Admin. Form suất diễn đã điền; backend chuyển nguyên cho agent, agent kiểm tra schema. |
| `pricing_draft` | `object` | Không | Additional properties `true` | Chỉ Admin. Form hạng vé và giá theo khu đã điền; backend chuyển nguyên cho agent, agent kiểm tra schema. |
| `visible_action` | `object` | Không | — | — |

**`selection`** · `object`

| Field | Type | Required | Constraints | Description |
| --- | --- | --- | --- | --- |
| `type` | `string` | Có | Giá trị `["EVENT", "SHOWTIME", "ZONE", "SEATS", "ORDER", "TICKET"]` | — |
| `ids` | `array` · `string (uuid)` | Có | Min items `1`<br>Unique items `true` | — |

**`selection_lines`[]** · `object`

| Field | Type | Required | Constraints | Description |
| --- | --- | --- | --- | --- |
| `zone_id` | `string (uuid)` | Có | — | UUID khu vực (không trùng giữa các dòng). |
| `seat_ids` | `array` · `string (uuid)` hoặc `null` | Không | Min items `1`<br>Max items `20`<br>Unique items `true` | Danh sách ghế ngồi (chỉ dùng một trong `seat_ids` hoặc `quantity`). |
| `quantity` | `integer` | Không | Min `1`<br>Max `20` | Số lượng vé đứng (chỉ dùng một trong `seat_ids` hoặc `quantity`). |

**`visible_action`** · `object`

| Field | Type | Required | Constraints | Description |
| --- | --- | --- | --- | --- |
| `action_id` | `string (uuid)` | Có | — | — |
| `version` | `integer` | Có | Min `1` | — |

## ChatConfirmRequest

| Field | Type | Required | Constraints | Description |
| --- | --- | --- | --- | --- |
| `command_id` | `string (uuid)` | Có | — | — |
| `version` | `integer` | Có | Min `1` | — |
| `buyer` | [`ChatBuyer`](#chatbuyer) | Không | — | — |
| `confirm_phrase` | `string` | Không | — | — |

## ChatBuyer

| Field | Type | Required | Constraints | Description |
| --- | --- | --- | --- | --- |
| `full_name` | `string` | Có | Min length `1` | — |
| `email` | `string (email)` | Có | — | — |
| `phone` | `string` | Có | Min length `1` | — |

## ChatRejectRequest

| Field | Type | Required | Constraints | Description |
| --- | --- | --- | --- | --- |
| `command_id` | `string (uuid)` | Có | — | — |
| `version` | `integer` | Có | Min `1` | — |

## Problem

| Field | Type | Required | Constraints | Description |
| --- | --- | --- | --- | --- |
| `type` | `string (uri)` | Không | — | — |
| `title` | `string` | Có | — | — |
| `status` | `integer` | Có | — | — |
| `detail` | `string` | Không | — | — |
| `code` | `string` | Có | Giá trị `["VALIDATION_ERROR", "UNAUTHORIZED", "FORBIDDEN", "NOT_FOUND", "INVALID_CREDENTIALS", "ACCOUNT_LOCKED", "EMAIL_TAKEN", "OTP_INVALID", "OTP_EXPIRED", "OTP_TOO_MANY_ATTEMPTS", "TURN_IN_PROGRESS", "ACTION_NOT_PENDING", "SERVICE_UNAVAILABLE", "SEAT_TAKEN", "NOT_ENOUGH_STOCK", "SHOWTIME_NOT_ON_SALE", "ORDER_STATE_INVALID", "HOLD_EXPIRED", "PROFILE_REQUIRED", "MAX_TICKETS_EXCEEDED", "IDEMPOTENCY_CONFLICT", "TICKET_NOT_VALID", "TICKET_USED", "VENUE_IN_USE", "PAYLOAD_TOO_LARGE", "UNSUPPORTED_MEDIA_TYPE", "INVALID_SEAT_LAYOUT", "SEAT_LAYOUT_LOCKED", "EVENT_LOCKED", "EVENT_INCOMPLETE", "SHOWTIME_LOCKED", "ACTION_STATE_INVALID", "RATE_LIMITED"]` | — |
| `errors` | `array` · `object` | Không | — | Lỗi theo field (VALIDATION_ERROR) |

**`errors`[]** · `object`

| Field | Type | Required | Constraints | Description |
| --- | --- | --- | --- | --- |
| `field` | `string` | Không | — | — |
| `message` | `string` | Không | — | — |

## SeatLayoutImportProblem

[`Problem`](#problem) + `object`

**allOf #2** · `object`

| Field | Type | Required | Constraints | Description |
| --- | --- | --- | --- | --- |
| `issues` | `array` · `object` | Có | Min items `1` | — |

**`issues`[]** · `object`

| Field | Type | Required | Constraints | Description |
| --- | --- | --- | --- | --- |
| `layer_id` | `string` | Không | — | ID layer trong SVG nếu xác định được. |
| `reason` | `string` | Có | — | Mã nguyên nhân, ví dụ DUPLICATE_SEAT, SEAT_OVERLAPS_GATE, ZONE_OVERLAPS_GATE hoặc UNSUPPORTED_COLLISION_GEOMETRY. Collision kiểm tra phần fill thực sau transform/use và mask nhị phân được hỗ trợ; stroke và nhãn cổng không thuộc vùng collision. Zone được giao tối đa 0.5 đơn vị viewBox² với một cổng; ghế không được giao diện tích hoặc có tâm bên trong cổng. Chạm biên không có diện tích được phép. Phần tử/path/mask không phân giải chắc chắn được bị từ chối, không bỏ qua. |
| `gate_id` | `string` | Không | — | ID GATE__ trong SVG gây collision. |
| `zone_id` | `string` | Không | — | ID ZONE__ của zone hoặc ghế gây collision. |
| `intersection_area` | `number` | Không | Min `0` | Diện tích fill giao nhau, hoặc phần ghế ngoài zone với SEAT_OUTSIDE_ZONE; đơn vị tọa độ viewBox bình phương, không phải CSS pixel². |
| `tolerance` | `number` | Không | Min `0` | Ngưỡng diện tích được phép: collision cổng là 0 cho ghế và 0.5 cho zone; riêng SEAT_OUTSIDE_ZONE là min(0.025, 1% diện tích ghế). |
| `message` | `string` | Có | — | Thông báo để admin biết cần sửa gì trong Figma. |

## Page

| Field | Type | Required | Constraints | Description |
| --- | --- | --- | --- | --- |
| `next_cursor` | `string` hoặc `null` | Không | — | — |

## RegisterRequest

| Field | Type | Required | Constraints | Description |
| --- | --- | --- | --- | --- |
| `full_name` | `string` | Có | Max length `120` | — |
| `email` | `string (email)` | Có | — | — |
| `phone` | `string` | Có | Pattern `"^\\+?[0-9]{9,15}$"` | — |
| `password` | `string` | Có | Min length `8` | — |

## OtpSession

| Field | Type | Required | Constraints | Description |
| --- | --- | --- | --- | --- |
| `otp_session_id` | `string (uuid)` | Có | — | — |
| `expires_at` | `string (date-time)` | Không | — | — |
| `channel` | `string` | Không | Giá trị `["EMAIL"]` | — |

## LoginResult

| Field | Type | Required | Constraints | Description |
| --- | --- | --- | --- | --- |
| `user` | [`User`](#user) | Có | — | — |

## SessionInfo

| Field | Type | Required | Constraints | Description |
| --- | --- | --- | --- | --- |
| `id` | `string (uuid)` | Có | — | — |
| `user_agent` | `string` hoặc `null` | Có | Max length `512` | — |
| `last_ip` | `string` hoặc `null` | Có | — | — |
| `created_at` | `string (date-time)` | Có | — | — |
| `last_seen_at` | `string (date-time)` | Có | — | Lần hoạt động gần nhất để hiển thị trong danh sách thiết bị. |
| `expires_at` | `string (date-time)` | Có | — | — |
| `current` | `boolean` | Có | — | — |

## User

| Field | Type | Required | Constraints | Description |
| --- | --- | --- | --- | --- |
| `id` | `string (uuid)` | Không | — | — |
| `email` | `string (email)` | Không | — | — |
| `phone` | `string` | Không | — | — |
| `full_name` | `string` | Không | — | — |
| `avatar_url` | `string (uri)` | Không | — | — |
| `role` | `string` | Không | Giá trị `["BUYER", "ADMIN"]` | — |
| `email_verified` | `boolean` | Không | — | true khi email đã xác minh |

## AttendeeRequest

| Field | Type | Required | Constraints | Description |
| --- | --- | --- | --- | --- |
| `full_name` | `string` | Có | — | Từ 1 đến 120 ký tự sau khi bỏ khoảng trắng hai đầu. |
| `email` | `string` hoặc `null` | Không | Min length `1`<br>Max length `254` | — |
| `phone` | `string` hoặc `null` | Không | — | Số E.164 hoặc số di động Việt Nam để chuẩn hoá sang E.164. |

## AttendeeProfile

| Field | Type | Required | Constraints | Description |
| --- | --- | --- | --- | --- |
| `id` | `string (uuid)` | Có | — | — |
| `full_name` | `string` | Có | Min length `1`<br>Max length `120` | — |
| `email` | `string` hoặc `null` | Không | — | — |
| `phone` | `string` hoặc `null` | Không | — | Số điện thoại ở định dạng E.164. |
| `created_at` | `string (date-time)` | Có | — | — |
| `updated_at` | `string (date-time)` | Có | — | — |

## Buyer

| Field | Type | Required | Constraints | Description |
| --- | --- | --- | --- | --- |
| `full_name` | `string` | Có | — | — |
| `phone` | `string` | Có | — | — |
| `email` | `string (email)` | Có | — | Email nhận vé |

## EventCategory

`string` · Giá trị `["FOOTBALL", "CONCERT"]`

## EventStatus

`string` · Giá trị `["DRAFT", "PUBLISHED", "CANCELLED"]`

## ShowtimeStatus

`string` · Giá trị `["DRAFT", "SCHEDULED", "ON_SALE", "SALES_CLOSED", "FINISHED", "CANCELLED"]`

## SeatStatus

`string` · Giá trị `["AVAILABLE", "HELD", "SOLD", "BLOCKED"]`

## ZoneKind

`string` · Giá trị `["SEATED", "STANDING"]`

## OrderStatus

`string` · Giá trị `["PENDING", "PAID", "EXPIRED", "CANCELLED", "NEEDS_REVIEW", "REJECTED"]`

## PaymentStatus

`string` · Giá trị `["OPEN", "SUCCEEDED", "FAILED", "EXPIRED"]`

## TicketStatus

`string` · Giá trị `["ISSUED", "USED", "VOID"]`

## LayoutType

`string` · Giá trị `["FOOTBALL", "CONCERT"]`

## ImportRevision

| Field | Type | Required | Constraints | Description |
| --- | --- | --- | --- | --- |
| `revision` | `integer (int64)` | Có | Min `0` | — |

## VenueImportCreate

| Field | Type | Required | Constraints | Description |
| --- | --- | --- | --- | --- |
| `target_venue_id` | `string (uuid)` | Không | — | — |
| `overview_id` | `string (uuid)` | Không | — | — |

## VenueImportDraft

| Field | Type | Required | Constraints | Description |
| --- | --- | --- | --- | --- |
| `venue` | [`VenueInput`](#venueinput) | Không | — | — |
| `overview_id` | `string (uuid)` | Không | Read-only `true` | — |
| `overview_name` | `string` | Không | Max length `200` | — |
| `file_layout_types` | `map` · [`LayoutType`](#layouttype) | Không | — | Loại layout theo ID file zone/ghế. Các file cùng loại tạo một layout. |
| `layout_name` | `string` | Không | Max length `200` | — |
| `layout_type` | [`LayoutType`](#layouttype) | Không | — | — |
| `zone_areas` | `map` · `string` | Không | — | Mã zone tới mã AREA; nếu không gửi thì suy ra khi chỉ có một vùng chứa hợp lệ. |

## VenueImportPatch

| Field | Type | Required | Constraints | Description |
| --- | --- | --- | --- | --- |
| `revision` | `integer (int64)` | Có | Min `0` | — |
| `step` | `string` | Không | Giá trị `["OVERVIEW", "LAYOUT", "PREVIEW", "DETAILS", "REVIEW"]` | — |
| `draft_data` | [`VenueImportDraft`](#venueimportdraft) | Không | — | — |

## VenueImportIssue

| Field | Type | Required | Constraints | Description |
| --- | --- | --- | --- | --- |
| `reason` | `string` | Có | — | — |
| `message` | `string` | Có | — | — |
| `layer_id` | `string` | Không | — | — |
| `gate_id` | `string` | Không | — | — |
| `zone_id` | `string` | Không | — | — |
| `file_id` | `string (uuid)` | Không | — | — |
| `intersection_area` | `number` | Không | — | Diện tích va chạm hoặc diện tích ghế nằm ngoài zone với SEAT_OUTSIDE_ZONE, tính bằng đơn vị viewBox². |
| `tolerance` | `number` | Không | — | Ngưỡng diện tích được phép; SEAT_OUTSIDE_ZONE dùng min(0.025 đơn vị viewBox², 1% diện tích ghế) trên zone gốc. Tâm ghế kiểm tra trên hợp fill toàn bộ zone sau khi khép khe bằng phép giãn/co bán kính 0.005 đơn vị viewBox. |

## VenueImportFile

| Field | Type | Required | Constraints | Description |
| --- | --- | --- | --- | --- |
| `id` | `string (uuid)` | Không | — | — |
| `original_filename` | `string` | Không | — | — |
| `role` | `string` | Không | Giá trị `["OVERVIEW", "SEAT_LAYOUT"]` | — |
| `validation_status` | `string` | Không | Giá trị `["UPLOADED", "VALIDATED", "INVALID"]` | — |
| `size_bytes` | `integer` | Không | — | — |
| `checksum` | `string` | Không | — | — |
| `schema_version` | `integer` | Không | — | — |
| `sanitized_svg` | `string` hoặc `null` | Không | — | — |
| `issues` | `array` · [`VenueImportIssue`](#venueimportissue) | Không | — | — |

## VenueImportSession

| Field | Type | Required | Constraints | Description |
| --- | --- | --- | --- | --- |
| `id` | `string (uuid)` | Không | — | — |
| `target_venue_id` | `string` hoặc `null` | Không | — | — |
| `status` | `string` | Không | Giá trị `["DRAFT", "COMPLETED", "CANCELLED"]` | — |
| `step` | `string` | Không | Giá trị `["OVERVIEW", "LAYOUT", "PREVIEW", "DETAILS", "REVIEW"]` | — |
| `revision` | `integer (int64)` | Không | — | — |
| `expires_at` | `string (date-time)` | Không | — | — |
| `draft_data` | [`VenueImportDraft`](#venueimportdraft) | Không | — | — |
| `files` | `array` · [`VenueImportFile`](#venueimportfile) | Không | — | — |
| `result` | [`VenueImportResult`](#venueimportresult) | Không | — | — |

## VenueImportResult

| Field | Type | Required | Constraints | Description |
| --- | --- | --- | --- | --- |
| `venue_id` | `string (uuid)` | Có | — | — |
| `overview_id` | `string (uuid)` | Có | — | — |
| `layout_id` | `string (uuid)` | Có | — | — |

## VenueImportPage

| Field | Type | Required | Constraints | Description |
| --- | --- | --- | --- | --- |
| `data` | `array` · [`VenueImportSession`](#venueimportsession) | Không | — | — |
| `next_cursor` | `string` hoặc `null` | Không | — | — |

## OverviewGate

| Field | Type | Required | Constraints | Description |
| --- | --- | --- | --- | --- |
| `id` | `string (uuid)` | Không | — | — |
| `code` | `string` | Không | — | — |
| `name` | `string` | Không | — | — |
| `svg_id` | `string` | Không | — | — |
| `direction` | `string` | Không | Giá trị `["IN", "OUT", "BOTH"]` | — |

## OverviewArea

| Field | Type | Required | Constraints | Description |
| --- | --- | --- | --- | --- |
| `id` | `string (uuid)` | Không | — | — |
| `code` | `string` | Không | — | — |
| `name` | `string` | Không | — | — |
| `svg_id` | `string` | Không | — | — |

## VenueOverview

| Field | Type | Required | Constraints | Description |
| --- | --- | --- | --- | --- |
| `id` | `string (uuid)` | Không | — | — |
| `venue_id` | `string (uuid)` | Không | — | — |
| `version` | `integer (int64)` | Không | — | — |
| `svg_content` | `string` | Không | — | — |
| `view_box` | [`SeatLayoutBounds`](#seatlayoutbounds) | Không | — | — |
| `gates` | `array` · [`OverviewGate`](#overviewgate) | Không | — | — |
| `areas` | `array` · [`OverviewArea`](#overviewarea) | Không | — | — |
| `created_at` | `string (date-time)` | Không | — | — |

## VenueOverviewPage

| Field | Type | Required | Constraints | Description |
| --- | --- | --- | --- | --- |
| `data` | `array` · [`VenueOverview`](#venueoverview) | Không | — | — |
| `next_cursor` | `string` hoặc `null` | Không | — | — |

## VenueImportZonePreview

Zone trước khi lưu; chưa có UUID bản ghi DB. Dùng code/svg_id để tương tác preview.

| Field | Type | Required | Constraints | Description |
| --- | --- | --- | --- | --- |
| `code` | `string` | Có | — | — |
| `label` | `string` | Có | — | — |
| `kind` | `string` | Có | Giá trị `["SEATED", "STANDING"]` | — |
| `capacity` | `integer` | Có | Min `0` | — |
| `seat_count` | `integer` | Có | Min `0` | — |
| `svg_id` | `string` | Có | — | — |
| `content_svg_id` | `string` | Không | — | — |
| `pitch_side_svg_id` | `string` | Không | — | — |
| `bounds` | [`SeatLayoutBounds`](#seatlayoutbounds) | Có | — | — |

## VenueImportPreview

| Field | Type | Required | Constraints | Description |
| --- | --- | --- | --- | --- |
| `session_id` | `string (uuid)` | Không | — | — |
| `revision` | `integer (int64)` | Không | — | — |
| `valid` | `boolean` | Không | — | — |
| `overview_svg` | `string` hoặc `null` | Không | — | — |
| `detail_svg` | `string` hoặc `null` | Không | — | — |
| `zones` | `array` · [`VenueImportZonePreview`](#venueimportzonepreview) | Không | — | — |
| `gates` | `array` · [`OverviewGate`](#overviewgate) | Không | — | — |
| `areas` | `array` · [`OverviewArea`](#overviewarea) | Không | — | — |
| `zone_areas` | `map` · `string` | Không | — | — |
| `issues` | `array` · [`VenueImportIssue`](#venueimportissue) | Không | — | — |

## AdminLayoutTree

| Field | Type | Required | Constraints | Description |
| --- | --- | --- | --- | --- |
| `venue_id` | `string (uuid)` | Có | — | — |
| `layout_type` | [`LayoutType`](#layouttype) | Có | — | — |
| `data` | `array` · [`AdminLayoutTreeVersion`](#adminlayouttreeversion) | Có | — | — |
| `next_cursor` | `string` hoặc `null` | Không | — | — |

## AdminLayoutTreeVersion

| Field | Type | Required | Constraints | Description |
| --- | --- | --- | --- | --- |
| `id` | `string (uuid)` | Có | — | — |
| `name` | `string` | Có | — | — |
| `version` | `integer (int64)` | Có | — | — |
| `status` | `string` | Có | Giá trị `["DRAFT", "PUBLISHED"]` | — |
| `overview_id` | `string (uuid)` | Không | — | — |
| `overview_name` | `string` | Không | — | — |
| `overview_status` | `string` | Không | — | — |
| `published_at` | `string (date-time)` | Không | — | — |
| `zones` | `array` · [`AdminLayoutTreeZone`](#adminlayouttreezone) | Có | — | — |

## AdminLayoutTreeZone

| Field | Type | Required | Constraints | Description |
| --- | --- | --- | --- | --- |
| `id` | `string (uuid)` | Có | — | — |
| `code` | `string` | Có | — | — |
| `name` | `string` | Có | — | — |
| `kind` | `string` | Có | Giá trị `["SEATED", "STANDING"]` | — |
| `stand_code` | `string` | Không | — | — |
| `level` | `integer` | Không | — | — |
| `capacity` | `integer` | Có | — | — |
| `overview_area_id` | `string (uuid)` | Không | — | — |

## Venue

| Field | Type | Required | Constraints | Description |
| --- | --- | --- | --- | --- |
| `id` | `string (uuid)` | Không | — | — |
| `name` | `string` | Không | — | — |
| `address` | `string` | Không | — | — |
| `city` | `string` | Không | Max length `100` | — |
| `city_name` | `string` | Không | — | Tên hiển thị của thành phố |
| `district` | `string` | Không | — | — |
| `lat` | `number` | Không | — | — |
| `lng` | `number` | Không | — | — |
| `rules` | `string` hoặc `null` | Không | — | Nội quy sân |
| `created_at` | `string (date-time)` | Không | — | — |
| `updated_at` | `string (date-time)` | Không | — | — |
| `layout_count` | `integer (int64)` | Không | — | — |
| `published_layout_count` | `integer (int64)` | Không | — | — |
| `draft_layout_count` | `integer (int64)` | Không | — | — |

## VenueInput

| Field | Type | Required | Constraints | Description |
| --- | --- | --- | --- | --- |
| `name` | `string` | Không | — | — |
| `address` | `string` | Không | — | — |
| `city` | `string` | Không | Max length `100` | — |
| `district` | `string` | Không | — | — |
| `lat` | `number` | Không | — | — |
| `lng` | `number` | Không | — | — |
| `rules` | `string` hoặc `null` | Không | — | — |

## VenueCreateInput

[`VenueInput`](#venueinput) + `object`

## SeatLayout

| Field | Type | Required | Constraints | Description |
| --- | --- | --- | --- | --- |
| `id` | `string (uuid)` | Không | — | — |
| `name` | `string` | Có | Min length `1`<br>Max length `200` | Tên cấu hình; các phiên bản được phép trùng tên. |
| `venue_id` | `string (uuid)` | Không | — | — |
| `overview_id` | `string` hoặc `null` | Không | — | — |
| `layout_type` | [`LayoutType`](#layouttype) | Không | — | — |
| `zone_count` | `integer` | Không | — | — |
| `seat_count` | `integer` | Không | — | — |
| `version` | `integer (int64)` | Không | Min `1` | — |
| `created_at` | `string (date-time)` | Không | — | — |

## SeatLayoutBounds

| Field | Type | Required | Constraints | Description |
| --- | --- | --- | --- | --- |
| `x` | `number` | Có | — | — |
| `y` | `number` | Có | — | — |
| `width` | `number` | Có | Min (loại trừ) `0` | — |
| `height` | `number` | Có | Min (loại trừ) `0` | — |

## SeatLayoutZone

| Field | Type | Required | Constraints | Description |
| --- | --- | --- | --- | --- |
| `id` | `string (uuid)` | Có | — | — |
| `code` | `string` | Có | — | — |
| `label` | `string` | Có | — | — |
| `overview_area_id` | `string (uuid)` | Không | — | Vùng nền chứa zone nếu nền có AREA |
| `stand_code` | `string` | Không | — | — |
| `level` | `integer` | Không | Min `1` | — |
| `kind` | `string` | Có | Giá trị `["SEATED", "STANDING"]` | — |
| `capacity` | `integer` | Có | Min `0` | — |
| `svg_id` | `string` | Không | — | — |
| `content_svg_id` | `string` | Không | — | — |
| `pitch_side_svg_id` | `string` | Không | — | — |
| `bounds` | [`SeatLayoutBounds`](#seatlayoutbounds) | Không | — | — |

## SeatLayoutZoneDetail

[`SeatLayoutZone`](#seatlayoutzone) + `object`

**allOf #2** · `object`

| Field | Type | Required | Constraints | Description |
| --- | --- | --- | --- | --- |
| `rows` | `array` · `object` | Không | — | Danh sách hàng của khu SEATED. Bỏ trường này với khu STANDING. |

**`rows`[]** · `object`

| Field | Type | Required | Constraints | Description |
| --- | --- | --- | --- | --- |
| `row_label` | `string` | Có | — | — |
| `seats` | `array` · `object` | Có | — | — |

**`seats`[]** · `object`

| Field | Type | Required | Constraints | Description |
| --- | --- | --- | --- | --- |
| `id` | `string (uuid)` | Có | — | — |
| `number` | `integer` | Có | Min `1` | — |
| `x` | `number` | Có | — | — |
| `y` | `number` | Có | — | — |

## SeatLayoutOverview

[`SeatLayout`](#seatlayout) + `object`

**allOf #2** · `object`

| Field | Type | Required | Constraints | Description |
| --- | --- | --- | --- | --- |
| `view_box` | [`SeatLayoutBounds`](#seatlayoutbounds) | Không | — | — |
| `zones` | `array` · [`SeatLayoutZone`](#seatlayoutzone) | Có | — | — |

## SeatLayoutPage

[`Page`](#page) + `object`

**allOf #2** · `object`

| Field | Type | Required | Constraints | Description |
| --- | --- | --- | --- | --- |
| `data` | `array` · [`SeatLayout`](#seatlayout) | Có | — | — |

## AdminEventSummary

| Field | Type | Required | Constraints | Description |
| --- | --- | --- | --- | --- |
| `id` | `string (uuid)` | Có | — | — |
| `title` | `string` | Có | — | — |
| `category` | [`EventCategory`](#eventcategory) | Có | — | — |
| `status` | [`EventStatus`](#eventstatus) | Có | — | — |
| `visible` | `boolean` | Không | — | — |
| `poster_mobile_url` | `string (uri)` | Không | — | — |
| `poster_desktop_url` | `string (uri)` | Không | — | — |
| `created_at` | `string (date-time)` | Có | — | — |
| `updated_at` | `string (date-time)` | Có | — | — |

## AdminEventPage

| Field | Type | Required | Constraints | Description |
| --- | --- | --- | --- | --- |
| `data` | `array` · [`AdminEventSummary`](#admineventsummary) | Có | — | — |
| `next_cursor` | `string` hoặc `null` | Có | — | Cursor trang tiếp theo; null khi hết dữ liệu. |

## EventInput

| Field | Type | Required | Constraints | Description |
| --- | --- | --- | --- | --- |
| `seat_layout_id` | `string (uuid)` | Không | — | Sơ đồ ghế (seat_map) cùng loại với sự kiện. |
| `title` | `string` | Không | Min length `1`<br>Pattern `"[\\s\\S]*\\S[\\s\\S]*"` | — |
| `description` | `string` | Không | — | — |
| `category` | [`EventCategory`](#eventcategory) | Không | — | — |
| `home_team` | `string` hoặc `null` | Không | — | — |
| `away_team` | `string` hoặc `null` | Không | — | — |
| `league` | `string` hoặc `null` | Không | — | — |
| `round` | `string` hoặc `null` | Không | — | — |
| `poster_mobile_url` | `string (uri)` | Không | — | URL tuyệt đối HTTP hoặc HTTPS của poster mobile. |
| `poster_desktop_url` | `string (uri)` | Không | — | URL tuyệt đối HTTP hoặc HTTPS của poster desktop. |
| `max_tickets_per_order` | `integer` | Không | Min `1`<br>Max `20` | — |

## EventPatchInput

Không có default. Thuộc tính không gửi hoặc null được giữ nguyên; không hỗ trợ xóa giá trị bằng null.

| Field | Type | Required | Constraints | Description |
| --- | --- | --- | --- | --- |
| `seat_layout_id` | `string (uuid)` | Không | — | Sơ đồ ghế (seat_map) cùng loại với sự kiện. |
| `title` | `string` hoặc `null` | Không | Min length `1`<br>Pattern `"[\\s\\S]*\\S[\\s\\S]*"` | — |
| `description` | `string` hoặc `null` | Không | — | — |
| `category` | `string` hoặc `null` | Không | Pattern `"^(FOOTBALL\|CONCERT)$"` | FOOTBALL hoặc CONCERT; null giữ nguyên. |
| `home_team` | `string` hoặc `null` | Không | — | — |
| `away_team` | `string` hoặc `null` | Không | — | — |
| `league` | `string` hoặc `null` | Không | — | — |
| `round` | `string` hoặc `null` | Không | — | — |
| `poster_mobile_url` | `string` hoặc `null` | Không | — | URL tuyệt đối HTTP/HTTPS có host; null giữ nguyên. |
| `poster_desktop_url` | `string` hoặc `null` | Không | — | URL tuyệt đối HTTP/HTTPS có host; null giữ nguyên. |
| `max_tickets_per_order` | `integer` hoặc `null` | Không | Min `1`<br>Max `20` | — |

## EventCreateInput

[`EventInput`](#eventinput) + `object`

**allOf #2** · `object`

| Field | Type | Required | Constraints | Description |
| --- | --- | --- | --- | --- |
| `max_tickets_per_order` | `integer` | Không | Mặc định `10`<br>Min `1`<br>Max `20` | — |

## EventSummary

| Field | Type | Required | Constraints | Description |
| --- | --- | --- | --- | --- |
| `id` | `string (uuid)` | Không | — | — |
| `title` | `string` | Không | — | — |
| `category` | [`EventCategory`](#eventcategory) | Không | — | — |
| `poster_url` | `string (uri)` | Không | — | — |
| `venue_name` | `string` | Không | — | — |
| `city` | `string` | Không | Max length `100` | — |
| `city_name` | `string` | Không | — | Tên hiển thị của thành phố |
| `first_starts_at` | `string (date-time)` | Không | — | — |
| `price_from` | `integer (int64)` | Không | — | — |
| `on_sale` | `boolean` | Không | — | — |

## EventDetail

[`EventInput`](#eventinput) + `object`

**allOf #2** · `object`

| Field | Type | Required | Constraints | Description |
| --- | --- | --- | --- | --- |
| `id` | `string (uuid)` | Không | — | — |
| `status` | [`EventStatus`](#eventstatus) | Không | — | — |
| `visible` | `boolean` | Không | — | Hiển thị công khai của sự kiện trong API quản trị. |
| `venue` | [`Venue`](#venue) | Không | — | — |
| `zone_prices` | `array` · [`ZonePriceInput`](#zonepriceinput) | Không | — | Cấu hình gán hạng vé (ticket_type) cho khu lưu trên server, chỉ trả ở API quản trị. |
| `disabled_zone_ids` | `array` · `string (uuid)` | Không | — | Danh sách ID các khu đang tắt bán (sales_enabled = false) của sự kiện, chỉ trả ở API quản trị. |
| `price_tiers` | `array` · [`PriceTier`](#pricetier) | Không | — | Danh sách hạng vé (ticket_type) và giá hiệu lực của sự kiện. |
| `ticket_types` | `array` · [`TicketType`](#tickettype) | Không | — | Danh sách hạng vé (ticket_type) và giá hiệu lực của sự kiện. |
| `sku_count` | `integer` | Không | — | Tổng số lựa chọn bán (sku) đã sinh cho sự kiện (chỉ trả ở API quản trị). |
| `showtimes` | `array` · [`Showtime`](#showtime) | Không | — | — |

## ZoneSalesInput

Đầu vào bật hoặc tắt bán một hay nhiều khu của sự kiện DRAFT.

| Field | Type | Required | Constraints | Description |
| --- | --- | --- | --- | --- |
| `zone_ids` | `array` · `string (uuid)` | Có | Min items `1`<br>Max items `200` | Danh sách ID các khu thuộc sơ đồ đã chọn của sự kiện (không rỗng, không trùng lặp). |
| `sales_enabled` | `boolean` | Có | — | true để bật bán các khu trong danh sách, false để tắt bán. |

## EventVisibilityInput

Đầu vào ẩn hoặc hiển thị lại sự kiện đã công bố.

| Field | Type | Required | Constraints | Description |
| --- | --- | --- | --- | --- |
| `visible` | `boolean` | Có | — | true để hiển thị lại công khai, false để ẩn sự kiện khỏi kênh người mua. |
| `reason` | `string` | Có | Min length `1`<br>Max length `500`<br>Pattern `"[\\s\\S]*\\S[\\s\\S]*"` | Lý do ẩn hoặc hiển thị lại sự kiện (không trống, tối đa 500 ký tự). |

## PriceTierInput

Đầu vào tạo hoặc cập nhật hạng vé (ticket_type) và mức giá hiệu lực của hạng.

| Field | Type | Required | Constraints | Description |
| --- | --- | --- | --- | --- |
| `id` | `string (uuid)` | Không | — | ID hạng vé (ticket_type) hiện có của sự kiện khi cập nhật. Nếu không gửi, dùng lại hạng cùng tên sau khi bỏ khoảng trắng hoặc tạo mới nếu chưa có. |
| `name` | `string` | Có | Min length `1`<br>Max length `200`<br>Pattern `"[\\s\\S]*\\S[\\s\\S]*"` | — |
| `price` | `integer (int64)` | Có | Min `0`<br>Max `4611686018427387` | Giá một vé theo hạng (ticket_type), đơn vị VND. |
| `color` | `string` | Không | Pattern `"^#[0-9A-Fa-f]{6}$"` | — |

## TicketTypeInput

[`PriceTierInput`](#pricetierinput)

## ZonePriceInput

Gán hạng vé cho một khu để sinh SKU. Gửi ticket_type_id hoặc price_tier_id. Nếu gửi cả hai, chúng phải cùng giá trị.

| Field | Type | Required | Constraints | Description |
| --- | --- | --- | --- | --- |
| `zone_id` | `string (uuid)` | Có | — | Khu thuộc layout của sự kiện. |
| `display_name` | `string` | Không | Min length `1`<br>Max length `200` | Tên khu riêng của sự kiện. Bỏ trống để dùng tên gốc. |
| `price_tier_id` | `string (uuid)` | Không | Deprecated `true` | Tên trường tương thích cho ticket_type_id. |
| `ticket_type_id` | `string (uuid)` | Không | — | ID hạng vé (ticket_type) thuộc đúng sự kiện (tương đương price_tier_id). |

## ZoneSkuPreviewItem

| Field | Type | Required | Constraints | Description |
| --- | --- | --- | --- | --- |
| `zone_id` | `string (uuid)` | Có | — | — |
| `zone_name` | `string` | Có | — | — |
| `kind` | `string` | Có | Giá trị `["SEATED", "STANDING"]` | — |
| `ticket_type_id` | `string (uuid)` | Có | — | — |
| `ticket_type_name` | `string` | Có | — | — |
| `price` | `integer (int64)` | Có | — | Giá hiệu lực hiện tại của hạng vé (VND). |
| `sku_count` | `integer` | Có | Min `0` | Số SKU được tạo cho khu này (khu ngồi = số ghế, khu đứng = 1). |

## ZoneSkuPreview

| Field | Type | Required | Constraints | Description |
| --- | --- | --- | --- | --- |
| `event_id` | `string (uuid)` | Có | — | — |
| `total_sku_count` | `integer` | Có | Min `0` | Tổng số lựa chọn bán (sku) được tạo cho sự kiện. |
| `seated_sku_count` | `integer` | Có | Min `0` | Số SKU vé ngồi (1 SKU cho mỗi cặp ghế + hạng). |
| `standing_sku_count` | `integer` | Có | Min `0` | Số SKU vé đứng (1 SKU cho mỗi cặp khu + hạng). |
| `zones` | `array` · [`ZoneSkuPreviewItem`](#zoneskupreviewitem) | Có | — | — |

## SkuPriceInput

Đầu vào đặt hoặc hẹn giờ đổi giá cho hạng vé (ticket_type_price).

| Field | Type | Required | Constraints | Description |
| --- | --- | --- | --- | --- |
| `price` | `integer (int64)` | Có | Min `0`<br>Max `4611686018427387` | Giá mới của hạng vé (VND). |
| `effective_from` | `string` hoặc `null` | Không | — | Thời điểm hiệu lực (UTC). Bỏ trống = có hiệu lực ngay. |
| `reason` | `string` hoặc `null` | Không | Max length `500` | — |

## TicketTypePriceInput

[`SkuPriceInput`](#skupriceinput)

## SkuPrice

Một phiên bản giá trong lịch sử giá của hạng vé (ticket_type_price).

| Field | Type | Required | Constraints | Description |
| --- | --- | --- | --- | --- |
| `id` | `string (uuid)` | Có | — | — |
| `sku_id` | `string (uuid)` | Có | Deprecated `true` | Tên trường tương thích cho ticket_type_id. |
| `ticket_type_id` | `string (uuid)` | Có | — | ID hạng vé sở hữu phiên bản giá này. |
| `price` | `integer (int64)` | Có | Min `0`<br>Max `4611686018427387` | — |
| `effective_from` | `string (date-time)` | Có | — | — |
| `created_by` | `string (uuid)` | Có | — | — |
| `reason` | `string` hoặc `null` | Không | — | — |
| `created_at` | `string (date-time)` | Có | — | — |

## TicketTypePrice

[`SkuPrice`](#skuprice)

## PriceTier

Hạng vé (ticket_type) của sự kiện kèm giá có hiệu lực theo hạng.

| Field | Type | Required | Constraints | Description |
| --- | --- | --- | --- | --- |
| `id` | `string (uuid)` | Không | — | ID hạng vé (ticket_type). |
| `ticket_type_id` | `string (uuid)` | Không | — | ID hạng vé (ticket_type). |
| `name` | `string` | Có | — | — |
| `price` | `integer (int64)` | Có | Min `0` | Giá có hiệu lực của hạng vé tại thời điểm đọc |
| `color` | `string` | Không | — | — |
| `prices` | `array` · [`SkuPrice`](#skuprice) | Không | — | Lịch sử và lịch hẹn đổi giá theo hạng vé (ticket_type_price, chỉ trả ở API quản trị). |

## TicketType

[`PriceTier`](#pricetier)

## Sku

Lựa chọn bán (sku) gắn sự kiện + hạng vé (ticket_type) + ghế cụ thể (vé ngồi) hoặc khu (vé đứng).

| Field | Type | Required | Constraints | Description |
| --- | --- | --- | --- | --- |
| `id` | `string (uuid)` | Có | — | — |
| `event_id` | `string (uuid)` | Có | — | — |
| `ticket_type_id` | `string (uuid)` | Có | — | — |
| `ticket_type_name` | `string` | Không | — | — |
| `seat_id` | `string` hoặc `null` | Không | — | — |
| `zone_id` | `string` hoặc `null` | Không | — | — |
| `price` | `integer (int64)` | Có | Min `0` | Giá có hiệu lực hiện hành lấy từ hạng vé (ticket_type_price). |

## ShowtimeInput

| Field | Type | Required | Constraints | Description |
| --- | --- | --- | --- | --- |
| `seat_layout_id` | `string (uuid)` | Không | — | — |
| `starts_at` | `string (date-time)` | Không | — | — |
| `ends_at` | `string (date-time)` | Không | — | — |
| `sale_opens_at` | `string (date-time)` | Không | — | — |
| `sale_closes_at` | `string (date-time)` | Không | — | — |

## Showtime

[`ShowtimeInput`](#showtimeinput) + `object`

**allOf #2** · `object`

| Field | Type | Required | Constraints | Description |
| --- | --- | --- | --- | --- |
| `id` | `string (uuid)` | Không | — | — |
| `event_id` | `string (uuid)` | Không | — | — |
| `status` | [`ShowtimeStatus`](#showtimestatus) | Không | — | — |
| `cancelled_at` | `string` hoặc `null` | Không | — | — |
| `sold_out` | `boolean` | Không | — | — |
| `venue` | [`Venue`](#venue) | Không | — | — |

## SeatMap

| Field | Type | Required | Constraints | Description |
| --- | --- | --- | --- | --- |
| `showtime_id` | `string (uuid)` | Không | — | — |
| `status` | [`ShowtimeStatus`](#showtimestatus) | Không | — | — |
| `zones` | `array` · `object` | Không | — | — |

**`zones`[]** · `object`

| Field | Type | Required | Constraints | Description |
| --- | --- | --- | --- | --- |
| `zone_id` | `string (uuid)` | Không | — | — |
| `name` | `string` | Không | — | — |
| `kind` | [`ZoneKind`](#zonekind) | Không | — | — |
| `sku_id` | `string` hoặc `null` | Không | — | ID lựa chọn bán (sku) đối với khu STANDING; null đối với khu SEATED. |
| `tier` | [`PriceTier`](#pricetier) | Không | — | — |
| `ticket_type` | [`TicketType`](#tickettype) | Không | — | — |
| `seats_left` | `integer` | Không | — | Chỉ với STANDING |
| `seats` | `array` · `object` | Không | — | — |

**`seats`[]** · `object`

| Field | Type | Required | Constraints | Description |
| --- | --- | --- | --- | --- |
| `seat_id` | `string (uuid)` | Không | — | — |
| `sku_id` | `string` hoặc `null` | Không | — | ID lựa chọn bán (sku) của ghế. |
| `ticket_type_id` | `string` hoặc `null` | Không | — | ID hạng vé (ticket_type) của ghế. |
| `tier` | `string` hoặc `null` | Không | — | Tên hạng vé của lựa chọn bán. |
| `price` | `integer` hoặc `null` | Không | — | Giá có hiệu lực của lựa chọn bán theo hạng vé. |
| `row` | `string` | Không | — | — |
| `number` | `integer` | Không | — | — |
| `status` | [`SeatStatus`](#seatstatus) | Không | — | — |
| `x` | `number` | Không | — | — |
| `y` | `number` | Không | — | — |

## SeatSuggestion

| Field | Type | Required | Constraints | Description |
| --- | --- | --- | --- | --- |
| `showtime_id` | `string (uuid)` | Có | — | — |
| `zone_id` | `string (uuid)` | Có | — | — |
| `quantity` | `integer` | Có | Min `1`<br>Max `10` | — |
| `seats` | `array` · `object` | Có | — | Ghế gợi ý theo thứ tự hàng và số ghế. Rỗng khi khu còn ít hơn quantity ghế trống. |
| `together` | `boolean` | Có | — | Chỉ true khi nhóm có ghế và mọi ghế cùng hàng với số liên tiếp. |
| `seats_left` | `integer` | Có | Min `0` | Tổng số ghế trống trong khu tại thời điểm đọc. |
| `unit_price` | `integer` hoặc `null` | Có | — | Giá hạng vé của khu. Null khi khu chưa gán hạng giá. |
| `total` | `integer` hoặc `null` | Có | — | Đơn giá nhân số ghế gợi ý. Null khi chưa có giá hoặc danh sách ghế rỗng. |
| `currency` | `string` | Có | Giá trị `["VND"]` | — |
| `observed_at` | `string (date-time)` | Có | — | — |

**`seats`[]** · `object`

| Field | Type | Required | Constraints | Description |
| --- | --- | --- | --- | --- |
| `seat_id` | `string (uuid)` | Có | — | — |
| `row` | `string` | Có | — | — |
| `number` | `integer` | Có | — | — |
| `row_rank` | `integer` | Có | Min `1` | Thứ hạng tự nhiên trên mọi hàng của khu trong layout. Hàng sát sân có hạng 1 kể cả khi đã hết ghế trống. |

## HoldRequest

Một đơn gồm nhiều dòng giữ chỗ trong cùng một suất:
- `seat_ids`: ghế của khu ngồi. Có thể thuộc nhiều khu ngồi khác nhau, mỗi ghế được tính giá theo hạng vé của khu chứa nó.
- `standing`: danh sách khu đứng, mỗi phần tử gồm `zone_id` và `quantity`. Mỗi khu chỉ xuất hiện một lần.
- Dạng cũ `zone_id` + `quantity` (một khu đứng) vẫn hợp lệ và tương đương `standing` có một phần tử;
  không dùng chung với `seat_ids` hoặc `standing`.
Phải có ít nhất một dòng (seat_ids, standing hoặc dạng cũ). Hệ thống phân giải lựa chọn bán (sku) từ ghế hoặc khu đã chọn,
kiểm tra hạng vé (ticket_type), lấy giá có hiệu lực (ticket_type_price) và giữ tồn trong cùng giao dịch với việc tạo đơn.
Không gửi dòng nào, zone_id thiếu quantity hoặc quantity thiếu zone_id, dạng cũ kèm seat_ids hoặc standing,
khu đứng trùng nhau, seat_ids hoặc standing rỗng khi đã gửi → 400 VALIDATION_ERROR.
Tổng số vé của mọi dòng vượt max_tickets_per_order → 422 MAX_TICKETS_EXCEEDED.

| Field | Type | Required | Constraints | Description |
| --- | --- | --- | --- | --- |
| `seat_ids` | `array` · `string (uuid)` | Không | Max items `20` | — |
| `standing` | `array` · [`HoldStandingLine`](#holdstandingline) | Không | Max items `10` | — |
| `zone_id` | `string (uuid)` | Không | — | Dạng cũ, một khu đứng; dùng cùng quantity. |
| `quantity` | `integer` | Không | Min `1`<br>Max `20` | Dạng cũ, số chỗ khu đứng; dùng cùng zone_id. |

**Example**

```json
{
  "seat_ids": [
    "019a71b0-0000-7000-8000-000000000001",
    "019a71b0-0000-7000-8000-000000000002"
  ],
  "standing": [
    {
      "zone_id": "019a71b0-0000-7000-8000-0000000000a1",
      "quantity": 2
    }
  ]
}
```

## HoldStandingLine

Một dòng khu đứng trong yêu cầu giữ chỗ.

| Field | Type | Required | Constraints | Description |
| --- | --- | --- | --- | --- |
| `zone_id` | `string (uuid)` | Có | — | — |
| `quantity` | `integer` | Có | Min `1`<br>Max `20` | — |

## OrderItem

| Field | Type | Required | Constraints | Description |
| --- | --- | --- | --- | --- |
| `id` | `string (uuid)` | Không | — | — |
| `sku_id` | `string` hoặc `null` | Không | — | ID lựa chọn bán (sku) đã chọn lúc giữ chỗ. |
| `ticket_type_id` | `string` hoặc `null` | Không | — | ID hạng vé (ticket_type) của lựa chọn bán. |
| `zone` | `string` | Không | — | — |
| `row` | `string` hoặc `null` | Không | — | — |
| `number` | `integer` hoặc `null` | Không | — | — |
| `seat_id` | `string` hoặc `null` | Không | — | — |
| `tier` | `string` | Không | — | Tên hạng vé (ticket_type). |
| `ticket_type` | `string` | Không | — | Tên hạng vé (ticket_type). |
| `unit_price` | `integer (int64)` | Không | — | Giá một vé đã chốt lúc giữ chỗ (VND). |
| `quantity` | `integer` | Không | Min `1` | Số vé của dòng: ghế ngồi luôn 1, khu đứng là số chỗ đã giữ |

## Order

| Field | Type | Required | Constraints | Description |
| --- | --- | --- | --- | --- |
| `id` | `string (uuid)` | Không | — | — |
| `code` | `string` | Không | — | — |
| `status` | [`OrderStatus`](#orderstatus) | Không | — | — |
| `event` | [`EventSummary`](#eventsummary) | Không | — | — |
| `showtime` | [`Showtime`](#showtime) | Không | — | — |
| `items` | `array` · [`OrderItem`](#orderitem) | Không | — | — |
| `total_amount` | `integer (int64)` | Không | — | — |
| `currency` | `string` | Không | Giá trị cố định `"VND"` | — |
| `expires_at` | `string (date-time)` | Không | — | Hạn giữ ghế khi PENDING |
| `paid_at` | `string` hoặc `null` | Không | — | — |
| `buyer` | [`Buyer`](#buyer) | Không | — | — |
| `review_reason` | `string` hoặc `null` | Không | Giá trị `["PAID_AFTER_EXPIRY", "PAID_AFTER_CANCEL", "AMOUNT_MISMATCH", "PAYMENT_SUSPECTED", null]` | — |
| `created_at` | `string (date-time)` | Không | — | — |

## AdminUserStatistics

| Field | Type | Required | Constraints | Description |
| --- | --- | --- | --- | --- |
| `total` | `integer (int64)` | Có | — | — |
| `active` | `integer (int64)` | Có | — | — |
| `locked` | `integer (int64)` | Có | — | — |
| `unverified` | `integer (int64)` | Có | — | — |
| `deleted` | `integer (int64)` | Có | — | — |

## AdminAccount

| Field | Type | Required | Constraints | Description |
| --- | --- | --- | --- | --- |
| `id` | `string (uuid)` | Có | — | — |
| `email` | `string` | Có | — | — |
| `phone` | `string` hoặc `null` | Không | — | — |
| `avatar_url` | `string` hoặc `null` | Không | — | — |
| `full_name` | `string` | Có | — | — |
| `role` | `string` | Có | Giá trị `["BUYER", "ADMIN"]` | — |
| `status` | `string` | Có | Giá trị `["UNVERIFIED", "ACTIVE", "LOCKED", "DELETED"]` | Trạng thái suy ra tại thời điểm đọc |
| `email_verified_at` | `string` hoặc `null` | Không | — | — |
| `admin_locked` | `boolean` | Có | — | — |
| `has_password` | `boolean` | Có | — | — |
| `locked_until` | `string` hoặc `null` | Không | — | — |
| `deleted_at` | `string` hoặc `null` | Không | — | — |
| `created_at` | `string (date-time)` | Có | — | — |

## AdminAccountPage

| Field | Type | Required | Constraints | Description |
| --- | --- | --- | --- | --- |
| `data` | `array` · [`AdminAccount`](#adminaccount) | Có | — | — |
| `next_cursor` | `string` hoặc `null` | Không | — | — |

## AdminAccountUpdate

| Field | Type | Required | Constraints | Description |
| --- | --- | --- | --- | --- |
| `role` | `string` | Không | Giá trị `["BUYER", "ADMIN"]` | — |
| `locked` | `boolean` | Không | — | — |
| `reason` | `string` | Có | Min length `1`<br>Max length `500`<br>Pattern `"[\\s\\S]*\\S[\\s\\S]*"` | — |

## PaymentIntent

| Field | Type | Required | Constraints | Description |
| --- | --- | --- | --- | --- |
| `id` | `string (uuid)` | Không | — | — |
| `order_id` | `string (uuid)` | Không | — | — |
| `txn_ref` | `string` | Không | — | — |
| `amount` | `integer (int64)` | Không | — | — |
| `status` | [`PaymentStatus`](#paymentstatus) | Không | — | — |
| `payment_url` | `string (uri)` | Không | — | — |
| `expires_at` | `string (date-time)` | Không | — | — |
| `last_response_code` | `string` hoặc `null` | Không | — | — |

## Ticket

| Field | Type | Required | Constraints | Description |
| --- | --- | --- | --- | --- |
| `id` | `string (uuid)` | Không | — | — |
| `code` | `string` | Không | — | Mã ngắn để tra cứu, không dùng vào cổng |
| `status` | [`TicketStatus`](#ticketstatus) | Không | — | — |
| `qr_token` | `string` hoặc `null` | Không | — | Chỉ trả khi ISSUED và người gọi là chủ vé |
| `order_code` | `string` | Không | — | — |
| `event` | [`EventSummary`](#eventsummary) | Không | — | — |
| `showtime` | [`Showtime`](#showtime) | Không | — | — |
| `venue` | [`Venue`](#venue) | Không | — | — |
| `sku_id` | `string` hoặc `null` | Không | — | ID lựa chọn bán (sku) của vé. |
| `ticket_type_id` | `string` hoặc `null` | Không | — | ID hạng vé (ticket_type) của vé. |
| `zone` | `string` | Không | — | — |
| `row` | `string` hoặc `null` | Không | — | — |
| `number` | `integer` hoặc `null` | Không | — | — |
| `tier` | `string` | Không | — | Tên hạng vé (ticket_type). |
| `ticket_type` | `string` | Không | — | Tên hạng vé (ticket_type). |
| `unit_price` | `integer` hoặc `null` | Không | — | Số tiền một vé đã chốt lúc giữ chỗ (VND). |
| `used_at` | `string` hoặc `null` | Không | — | — |

## CheckinResult

| Field | Type | Required | Constraints | Description |
| --- | --- | --- | --- | --- |
| `result` | `string` | Không | Giá trị `["OK", "ALREADY_USED", "TICKET_VOID", "WRONG_SHOWTIME", "INVALID_QR"]` | — |
| `ticket_code` | `string` hoặc `null` | Không | — | — |
| `zone` | `string` hoặc `null` | Không | — | — |
| `row` | `string` hoặc `null` | Không | — | — |
| `number` | `integer` hoặc `null` | Không | — | — |
| `scanned_at` | `string (date-time)` | Không | — | — |
| `first_used_at` | `string` hoặc `null` | Không | — | Khi ALREADY_USED |

## StreamEvent

Một sự kiện SSE (dòng event + data JSON)

| Field | Type | Required | Constraints | Description |
| --- | --- | --- | --- | --- |
| `event` | `string` | Không | Giá trị `["order.held", "order.paid", "order.expired", "order.needs_review", "payment.failed", "ticket.issued"]` | — |
| `id` | `string` | Không | — | — |
| `data` | `object` | Không | — | — |

## AuditLog

| Field | Type | Required | Constraints | Description |
| --- | --- | --- | --- | --- |
| `id` | `string (uuid)` | Không | — | — |
| `actor_name` | `string` | Không | — | — |
| `actor_id` | `string (uuid)` | Không | — | — |
| `action` | `string` | Không | Giá trị `["VOID_TICKET", "REISSUE_QR", "RESEND_TICKET", "RESOLVE_REVIEW", "BLOCK_SEATS", "UNBLOCK_SEATS", "CANCEL_EVENT", "CANCEL_SHOWTIME", "UPDATE_EVENT_VISIBILITY", "UPDATE_ACCOUNT", "ADMIN_ACTIVITY"]` | — |
| `entity` | `string` | Không | — | — |
| `entity_id` | `string (uuid)` | Không | — | — |
| `reason` | `string` | Không | — | — |
| `via_agent` | `boolean` | Không | — | Thao tác do Admin Copilot thực hiện sau khi được duyệt |
| `at` | `string (date-time)` | Không | — | — |
| `before` | `object` hoặc `null` | Không | — | Trạng thái liên quan trước thao tác |
| `after` | `object` hoặc `null` | Không | — | Trạng thái liên quan sau thao tác |

## AdminDashboard

| Field | Type | Required | Constraints | Description |
| --- | --- | --- | --- | --- |
| `from` | `string (date-time)` | Không | — | — |
| `to` | `string (date-time)` | Không | — | — |
| `computed_at` | `string (date-time)` | Không | — | — |
| `timezone` | `string` | Không | — | — |
| `current` | [`AdminDashboardKpis`](#admindashboardkpis) | Không | — | — |
| `previous` | [`AdminDashboardKpis`](#admindashboardkpis) | Không | — | — |
| `on_sale_showtimes` | `integer (int64)` | Không | — | — |
| `revenue` | [`MetricResult`](#metricresult) | Không | — | — |
| `tickets` | [`MetricResult`](#metricresult) | Không | — | — |
| `tiers` | [`MetricResult`](#metricresult) | Không | — | — |
| `upcoming` | `array` · [`AdminDashboardShowtime`](#admindashboardshowtime) | Không | — | — |
| `venues` | `array` · [`AdminDashboardVenue`](#admindashboardvenue) | Không | — | — |

## AdminDashboardKpis

| Field | Type | Required | Constraints | Description |
| --- | --- | --- | --- | --- |
| `revenue` | `number` | Không | — | — |
| `tickets_sold` | `number` | Không | — | — |
| `new_users` | `integer (int64)` | Không | — | — |

## AdminDashboardShowtime

| Field | Type | Required | Constraints | Description |
| --- | --- | --- | --- | --- |
| `id` | `string (uuid)` | Không | — | — |
| `event_id` | `string (uuid)` | Không | — | — |
| `title` | `string` | Không | — | — |
| `venue_name` | `string` | Không | — | — |
| `starts_at` | `string (date-time)` | Không | — | — |
| `sold` | `integer (int64)` | Không | — | — |
| `capacity` | `integer (int64)` | Không | — | — |
| `on_sale` | `boolean` | Không | — | — |

## AdminDashboardVenue

| Field | Type | Required | Constraints | Description |
| --- | --- | --- | --- | --- |
| `id` | `string (uuid)` | Không | — | — |
| `name` | `string` | Không | — | — |
| `sold` | `integer (int64)` | Không | — | — |
| `capacity` | `integer (int64)` | Không | — | — |

## MetricResult

| Field | Type | Required | Constraints | Description |
| --- | --- | --- | --- | --- |
| `metric` | `string` | Không | — | — |
| `unit` | `string` | Không | Giá trị `["tickets", "VND", "percent", "checkins"]` | — |
| `filters` | `object` | Không | — | Bộ lọc đã áp dụng, để hiển thị cho admin |
| `computed_at` | `string (date-time)` | Không | — | — |
| `value` | `number` | Không | — | Khi group_by = none |
| `series` | `array` · `object` | Không | — | — |
| `definition` | `string` | Không | — | Cách tính, ví dụ fill_rate = sold / capacity |

**`series`[]** · `object`

| Field | Type | Required | Constraints | Description |
| --- | --- | --- | --- | --- |
| `key` | `string` | Không | — | — |
| `label` | `string` | Không | — | — |
| `value` | `number` | Không | — | — |

## LocationSuggestion

| Field | Type | Required | Constraints | Description |
| --- | --- | --- | --- | --- |
| `label` | `string` | Có | Max length `500` | — |
| `address` | `string` | Có | Max length `500` | — |
| `city` | `string` | Không | Max length `100` | — |
| `district` | `string` | Không | — | — |
| `lat` | `number` | Có | Min `-90`<br>Max `90` | — |
| `lng` | `number` | Có | Min `-180`<br>Max `180` | — |
