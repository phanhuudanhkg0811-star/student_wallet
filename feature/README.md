# Thư mục `feature/`

Chứa **6 module tính năng độc lập** (5 thành viên phụ trách; Phi Hoang Duc phụ trách cả `:feature:scanner` và `:feature:assistant`):

| Module | Phụ trách chính | Nội dung |
| :--- | :--- | :--- |
| `:feature:transaction` | Phan Van Viet | Giao dịch, Keypad, Search FTS4, Recurring, CSV/Excel Import, Xu hướng |
| `:feature:scanner` | Phi Hoang Duc | CameraX OCR, Review Assistant, VietQR/MoMo, Thư viện hóa đơn, VietQR trả nợ |
| `:feature:assistant` | Phi Hoang Duc | Trợ lý tài chính AI (Feature 14) |
| `:feature:budget` | Nguyen Trung Chinh | Ngân sách, Cảnh báo, Piggy Bank, Điều chuyển, Biểu đồ Compose Canvas, Bank notification listener |
| `:feature:group` | Nguyen Anh Thai | Nhóm N-N, Chia tiền 4 mode, Min-Cash Flow, Timeline/Safe Revert, Export |
| `:feature:security` | Phan Huu Danh | Biometric + PIN, Backup AES-256, Cài đặt & Export cá nhân, Widget, Audit Journal |

**Quy tắc:** Các module trong `feature/` chỉ phụ thuộc vào `:core`, **không** import chéo lẫn nhau.
Trong mỗi module, bạn có thể tự tổ chức theo chuẩn MVI (`XxxContract.kt`, `XxxViewModel.kt`, `XxxScreen.kt`).
