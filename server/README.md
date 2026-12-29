# Student Wallet — Linked Groups & Settlement Sync Server

Server đồng bộ nhóm liên kết (tùy chọn, **không phá vỡ chế độ Offline-First** của ứng dụng Android `Student Wallet`), hỗ trợ:

- **Đăng nhập Google OpenID Connect (OIDC)** (`POST /api/auth/google` — xác thực Google ID Token chuẩn RS256 từ Android Credential Manager) + đăng nhập Email/Mật khẩu dự phòng.
- **Liên kết tài khoản vào nhóm** bằng **Mã mời 6 ký tự (`SW-XXXXXX`)** hoặc **mã QR (`studentwallet://join?code=SW-XXXXXX`)**.
- **Hồ sơ ngân hàng VietQR** của từng thành viên (`bankBin`, `bankName`, `accountNumber`, `accountName`) để tự sinh mã QR thanh toán đúng ngân hàng, số tài khoản, số tiền và nội dung chuyển khoản.
- **Min-Cash Flow + đối soát 2 chiều + lịch sử kiểm chứng bất biến (SHA-256)** kèm ảnh biên lai chuyển khoản.
- **Remote Push Notification (FCM — Firebase Cloud Messaging)** gửi thông báo chung khi nhóm liên kết có hoạt động mới. Hộp thư thông báo sau khi đăng nhập vẫn hiển thị chi tiết và cho phép mở nhóm tương ứng.
- **Thông báo Gmail tùy chọn dành riêng cho tất toán tại chỗ (Offline / chưa liên kết tài khoản)** (`POST /api/notifications/settlement-email`, kèm cơ chế fallback mở ứng dụng Gmail trên máy khi không có mạng).

---

## 1. Yêu cầu môi trường

- **Node.js 24 (từ 24.12.0)** (có sẵn `node:sqlite`, không cần cài trình biên dịch C++).

## 2. Chạy nhanh trên máy local

Tạo file `.env` từ mẫu và sinh `JWT_SECRET` (bắt buộc tối thiểu 32 ký tự — server sẽ từ chối khởi động nếu thiếu):

```bash
cd server
npm ci --engine-strict
cp .env.example .env
# PowerShell: Copy-Item .env.example .env
node -e "console.log('JWT_SECRET=' + require('crypto').randomBytes(32).toString('hex'))"
# Dán giá trị JWT_SECRET vừa tạo vào server/.env rồi chạy:
npm run dev
```

Mặc định server lắng nghe trên `0.0.0.0:3000` và tự in ra:
- **Trình duyệt máy tính:** `http://localhost:3000`
- **Android Emulator:** `http://10.0.2.2:3000`
- **Điện thoại thật (chung Wi-Fi):** `http://<IP-Wi-Fi-của-máy-tính>:3000`

## 3. Cấu hình Google OpenID Connect & FCM Remote Push (Tùy chọn để chạy thật)

Ngoài `JWT_SECRET` bắt buộc ở bước 2, các tích hợp Google OIDC, Firebase Admin FCM và Gmail SMTP trong `server/.env` đều tùy chọn:

### A. Bật đăng nhập **Google OpenID Connect**
1. Vào **Firebase Console** (hoặc **Google Cloud Console**) → tạo hoặc dùng chung project Firebase với ứng dụng (`applicationId`: `vn.studentwallet.app`).
2. Thêm **SHA-1** debug/release keystore vào Android app trong Firebase Console (để Android Credential Manager nhận diện ứng dụng).
3. Trong **Authentication → Sign-in method → Google** (hoặc **APIs & Services → Credentials**), copy **Web Client ID** (dạng `1234567890-xxxx.apps.googleusercontent.com`).
4. Điền vào `server/.env`:
   ```env
   GOOGLE_WEB_CLIENT_ID=1234567890-xxxx.apps.googleusercontent.com
   ```
   > Ứng dụng Android tự đọc `googleWebClientId` qua `GET /api/auth/config`, **không cần hardcode hay build lại APK** khi đổi client ID.

### B. Bật **Remote Push Notification (FCM)**
1. Trong **Firebase Console**:
   - Tải **`google-services.json`** đặt vào `student_wallet/app/google-services.json` rồi build lại app Android.
   - Vào **Project Settings → Service accounts → Generate new private key** để tải file JSON Firebase Admin SDK (ví dụ lưu tại `server/firebase-service-account.json`, tuyệt đối không commit lên Git).
2. Điền vào `server/.env`:
   ```env
   FIREBASE_SERVICE_ACCOUNT_PATH=./firebase-service-account.json
   ```
   *(Hoặc khi deploy lên Render/Railway, dán nội dung JSON 1 dòng vào biến `FIREBASE_SERVICE_ACCOUNT_JSON`.)*

> Nếu chưa điền key Firebase Admin, server vẫn chạy bình thường và ghi lại mọi sự kiện push ở trạng thái `LOGGED_ONLY` trong bảng `push_notifications` của SQLite.

Chạm vào thông báo chung khi ứng dụng chạy nền có thể mở màn hình chính. Khi ứng dụng đang mở và đã đăng nhập, thông báo của ứng dụng dẫn đến tab Nhóm liên kết. Thiết bị đăng xuất khi không có mạng vẫn có thể nhận thông báo chung nếu mã thiết bị còn đăng ký.

Khi triển khai thay đổi này, cập nhật server trước rồi mới phát hành bản Android. Server đã cập nhật chỉ gửi nội dung chung, kể cả tới các thiết bị còn mã đăng ký cũ. Các thông báo đã gửi trước khi cập nhật và các thông báo từ server chưa cập nhật vẫn có thể chứa chi tiết.

### C. (Tùy chọn) Bật **Gmail SMTP** cho tất toán Offline không liên kết
Điền `SMTP_USER` và `SMTP_PASS` (Google App Password 16 ký tự) trong `.env`. Nếu để trống, app vẫn fallback mở ứng dụng Gmail soạn sẵn biên nhận khi offline.

## 4. Kiểm tra tự động

Từ thư mục `server/`, chạy các lệnh sau theo thứ tự:

```bash
npm ci --engine-strict
npm run typecheck
npm run build
npm test
```

## 5. Deploy nhanh lên Render / Docker

- **Docker:** `docker build -t student-wallet-server . && docker run -p 3000:3000 -v student_wallet_data:/app/data student-wallet-server`
- **Render:** Dùng sẵn [render.yaml](./render.yaml) (nhớ khai báo các biến môi trường `JWT_SECRET`, `GOOGLE_WEB_CLIENT_ID`, `FIREBASE_SERVICE_ACCOUNT_JSON` trong dashboard Render).

### Cảnh báo lưu trữ SQLite (Ephemeral Disk)

- **Render `plan: free`** dùng hệ thống tệp tạm thời (ephemeral): mọi dữ liệu SQLite lưu tại `./data/student_wallet_sync.db` sẽ bị xóa sạch sau mỗi lần redeploy hoặc spin-down khi rảnh.
- Để lưu dữ liệu bền vững trên Render, nâng cấp lên gói trả phí hỗ trợ **Render Persistent Disk**, mount ổ đĩa tại `/var/data` (xem block `disk:` mẫu trong [render.yaml](./render.yaml)) và đặt `DB_PATH=/var/data/student_wallet_sync.db`. Nếu mount ở đường dẫn khác `/var/data`, đặt thêm `RENDER_PERSISTENT_DISK_MOUNTED=true`.
- **Docker:** Luôn gắn volume bền vững (ví dụ `-v student_wallet_data:/app/data`) để không mất file SQLite khi tạo lại container.
- **Fail-fast guard (tùy chọn):** Đặt `REQUIRE_PERSISTENT_DB=true` trên môi trường production để server tự dừng (`exit 1`) thay vì âm thầm chạy trên ephemeral disk khi phát hiện `RENDER=true` với `DB_PATH` chưa trỏ vào Persistent Disk.

## 6. Bảo mật, biến môi trường & Notification Inbox

- `TRUST_PROXY`: số proxy tin cậy (mặc định `1` khi `RENDER=true`, ngược lại `false`).
- `ENABLE_DEMO_PAGE`: bật/tắt trang giả lập `/demo` (mặc định `false` khi `NODE_ENV=production` hoặc `RENDER=true`, `true` khi dev local).
- `CORS_ALLOWED_ORIGINS`: danh sách origin trình duyệt được phép gọi API (phân cách bằng dấu phẩy; mặc định rỗng — native Android app không bị ảnh hưởng).
- `GET /api/auth/me/notifications` & `POST /api/auth/me/notifications/read`: hộp thư thông báo đã xác thực (`notificationIds: []` là no-op, bỏ trống `notificationIds` để đánh dấu tất cả đã đọc).
- `POST /api/notifications/settlement-email`: chỉ gửi biên nhận tới email của chính người gọi hoặc thành viên/khách trong cùng nhóm liên kết (người nhận ngoài nhóm trả về `403` để app fallback sang Gmail trên máy).
