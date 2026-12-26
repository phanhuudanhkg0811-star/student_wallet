# Module `:feature:scanner` — Phi Hoang Duc (5 tính năng)

Chứa giao diện & logic xử lý cho cụm **CameraX, OCR, Quét/Tạo VietQR & Biên lai**:

- **Feature 13:** Automatic Receipt Capture with CameraX (Laplacian variance)
- **Feature 15:** Receipt Verification & Matching Assistant (WebP)
- **Feature 16:** VietQR & MoMo Payment QR Code Reader (EMVCo)
- **Feature 18:** Local Receipt Image Library (Zoom, Xoay 90°, Xóa)
- **Feature 22:** One-Tap Debt Payment & Confirmation Workflow (Sinh mã VietQR cá nhân & ảnh biên lai)

**Feature 14 (Trợ lý tài chính AI)** thuộc module [`:feature:assistant`](../assistant/README.md).

## Cấu trúc gói (`com.example.student_wallet.feature.scanner`)

- `capture/`: CameraX chụp biên lai tự động & kiểm tra độ nét (Laplacian variance).
- `receipt/`: OCR hóa đơn trên máy & trợ lý đối chiếu/lưu giao dịch.
- `qr/`: Quét mã EMVCo/VietQR/MoMo và luồng thanh toán QR (`pay/`).
- `library/`: Thư viện ảnh hóa đơn cục bộ (zoom, xoay 90°, xóa).
- `debt/`: Tạo yêu cầu thu tiền VietQR (F22), theo dõi xác nhận & đối chiếu.
- `common/`, `di/`: Thành phần dùng chung và `scannerModule` (Koin).
