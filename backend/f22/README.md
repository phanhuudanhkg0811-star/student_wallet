# Máy chủ đối chiếu của F22 và F16

Worker nhận webhook của SePay và ghép theo mã riêng của từng chiều, rồi trả trạng thái cho app:

- **Tiền vào (F22):** mã `SW` + 8 ký tự hex, dùng `/v1/requests`.
- **Tiền ra (F16):** mã `SX` + 8 ký tự hex, dùng `/v1/expenses`.

 Máy chủ không ghi Ví. `MATCHED` chỉ nói dữ liệu SePay khớp, người dùng vẫn phải xác nhận trong app.

## Chạy trên máy

Cần Node 24 trở lên. Không cần tài khoản Cloudflare hay SePay.

```powershell
npm ci
npm run typecheck
npm test
npm run demo:local
```

`demo:local` tự tạo database tạm và khóa ngẫu nhiên, chạy Worker tại `127.0.0.1:8799`, đi hết luồng rồi xóa database tạm. Kết quả mong đợi: PENDING → sai chữ ký vẫn PENDING → MATCHED → gửi lại vẫn MATCHED → ID thứ hai REVIEW → gửi lại ID đầu vẫn REVIEW.

Để chạy lâu dài: chép `.dev.vars.example` thành `.dev.vars`, chạy `npm run db:local` rồi `npm run dev:local`.

Test chạy mã nguồn trong Node với D1 local của Wrangler và đồng hồ giả. Demo chạy cùng mã đó trong Workers runtime. Không dùng Vitest vì gói native của nó có thể bị Windows Application Control chặn.

## API

| Endpoint | Quyền | Ghi chú |
|---|---|---|
| `GET /health` | Không | `{"status":"ok"}` |
| `GET /pay/return` | Không | Trang có nút mở lại app sau khi trả tiền ở ngân hàng (F16). Không đọc tham số, không lưu gì, không xác nhận giao dịch |
| `POST /v1/receiver/check` | Bearer `CLIENT_TOKEN` | Nhận `bankBin`, `accountNumber`. Khác tài khoản của máy chủ: 409 `account_mismatch` |
| `POST /v1/requests` | Bearer | Nhận `requestId` (UUID), `paymentCode`, `amountVnd`, `bankBin`, `accountNumber`. Gọi lại với cùng dữ liệu trả trạng thái mới nhất. Trùng ID khác dữ liệu hoặc trùng mã: 409 `conflict` |
| `GET /v1/requests/:id` | Bearer | Không tra được bằng mã SW |
| `POST /v1/requests/:id/close` | Bearer | Gọi lại được |
| `POST /v1/expenses` | Bearer | Nhận `requestId` (UUID), `paymentCode` dạng SX, `amountVnd`, `bankBin` của ngân hàng trả tiền. Không nhận tài khoản người nhận, danh mục hay ghi chú. Quy tắc gọi lại và lỗi 409 giống `/v1/requests` |
| `GET /v1/expenses/:id`, `POST /v1/expenses/:id/close` | Bearer | Chỉ thấy khoản tiền ra. Kết quả có `transactions` gồm mã giao dịch, số tiền, thời điểm và `changed` |
| `POST /webhooks/sepay` | HMAC của SePay | Xem dưới |

Ngân hàng, tài khoản nhận và chủ sở hữu lấy từ cấu hình máy chủ. Tài khoản client gửi lên chỉ dùng để so sánh.

| Trạng thái | Khi nào |
|---|---|
| `PENDING` | Chưa có giao dịch |
| `MATCHED` | Một giao dịch, đúng tiền, trong thời hạn |
| `SHORT` / `OVER` | Một giao dịch, thiếu hoặc dư. `differenceVnd` là chênh lệch |
| `REVIEW` | Nhiều giao dịch cùng mã, ngoài thời hạn, hoặc cùng ID nhưng dữ liệu đổi. Không cộng tiền |
| `EXPIRED` | Quá 24 giờ (tiền vào) hoặc 30 phút (tiền ra) mà chưa có giao dịch |
| `CLOSED` | Người dùng đã đóng. `needsReview` bật nếu tiền đến sau đó |

Trạng thái luôn được tính lại từ bảng `events`, nên gửi lại webhook không xóa được cảnh báo. Dữ liệu bị xóa 7 ngày sau khi hết hạn. Đổi các mốc này bằng `REQUEST_TTL_HOURS`, `EXPENSE_TTL_MINUTES` và `RETENTION_DAYS`.

Hai chiều dùng chung bảng nên một mã giao dịch SePay chỉ được tính ở một chiều. Tiền ra không có mã SX do máy chủ này đăng ký thì không được lưu, vì đó có thể là khoản chi riêng.

## Hợp đồng webhook SePay

Đọc ngày 24/12/2026 từ [Tích hợp webhook](https://docs.sepay.vn/tich-hop-webhooks.html) và [Xác thực webhook](https://developer.sepay.vn/vi/sepay-webhooks/xac-thuc).

- `X-SePay-Timestamp`: Unix giây. `X-SePay-Signature`: `sha256=` + HMAC-SHA256 dạng hex của `{timestamp}.{raw body}`. Từ chối nếu lệch quá 300 giây.
- `id` không đổi khi gửi lại. `transferAmount` là số nguyên VND. `transactionDate` là `YYYY-MM-DD HH:mm:ss` giờ Việt Nam. Hợp đồng không có trường tiền tệ. Nếu xuất hiện `currency` khác VND thì bỏ qua.
- Thành công: HTTP 200 hoặc 201 kèm `{"success":true}` trong 30 giây.
- SePay chỉ gửi lại khi không kết nối được, hoặc khi bật **Tự động gửi lại khi server trả lỗi** và mã HTTP ngoài 200–299. Tối đa 7 lần trong khoảng 33 phút. Sau đó gửi lại thủ công trong nhật ký webhook.
- Nút **Gửi thử** thường dùng `id` bằng 0. Máy chủ kiểm chữ ký, trả thành công và không lưu.

**Đã kiểm chứng ở Test mode ngày 24/12/2026:** chữ ký HMAC, khớp 120.000 đ, thiếu 20.000 đ, hai giao dịch cùng mã, và phát lại thủ công sau hơn 5 phút. Lần phát lại được ký với timestamp mới nên vẫn được nhận và không tạo thêm sự kiện. Chưa quan sát lần tự động gửi lại và chưa thử giao dịch ngân hàng thật.

## Giới hạn

- Một chủ, một tài khoản nhận, một `CLIENT_TOKEN`. Chỉ dành cho demo. Đổi `CLIENT_TOKEN` để thu hồi quyền. Không đưa token vào APK phát hành.
- Tiền ra khớp mã chỉ chứng minh tài khoản đã bị trừ, không chứng minh người nhận đã có tiền.
- App chỉ gửi ngân hàng trả tiền, nên máy chủ không biết người dùng trả từ tài khoản khác cùng ngân hàng cho tới khi có giao dịch.
- Nội dung có hai mã cùng loại khác nhau, mã dính liền chữ khác hoặc bị ngân hàng cắt sẽ không khớp.
- Giao dịch không có mã đã đăng ký không được lưu.

## Bản đang chạy (Test mode)

Triển khai ngày 24/12/2026 trên Cloudflare Workers Free: `https://student-wallet-f22.student-wallet-f22.workers.dev`. **Bản này chưa có phần tiền ra của F16.** Worker chỉ nối với **Test mode** của SePay, trỏ vào tài khoản MBBank giả. Chưa liên kết ngân hàng thật.

- Khóa nằm trong kho bí mật của Worker. Bản sao trên máy là `.secrets.json`, đã bị Git bỏ qua. Không gửi file này cho ai.
- Trước khi triển khai phần tiền ra: chạy `npx wrangler d1 migrations apply DB --remote`, rồi mới deploy. Sau đó thêm sự kiện **Tiền ra** và tiền tố mã `SX` trong SePay. Dữ liệu cũ mặc định là tiền vào.
- Sửa code rồi triển khai lại: `npx wrangler deploy`. Đổi khóa hoặc tài khoản nhận: sửa `.secrets.json`, chạy `npx wrangler secret bulk .secrets.json`. Đổi `SEPAY_WEBHOOK_SECRET` thì phải đổi cả trong form webhook của SePay.
- Ngừng nhận: tắt webhook trong SePay. Gỡ hẳn: `npx wrangler delete`.
- Webhook: **Tiền vào**, JSON, HMAC-SHA256, chỉ gửi khi có mã thanh toán, bật tự động gửi lại. Cấu trúc mã: tiền tố `SW`, hậu tố đúng 8 ký tự, **Số và chữ**.

## Trước khi dùng ngân hàng thật

- Form của SePay không cho chọn loại **Cá nhân** với Vietcombank. Vietcombank hộ kinh doanh chỉ báo giao dịch qua tài khoản ảo (VA), nên QR trỏ vào tài khoản chính sẽ không có webhook. MBBank cá nhân không bắt buộc VA trong Test mode. Kiểm tra lại với đúng ngân hàng và loại tài khoản trước khi liên kết.
- Giữ tắt **Cho phép vượt gói** và hai mục thanh toán tự động.
- Dùng Worker và database riêng, khóa mới, tách khỏi bản Test mode.
