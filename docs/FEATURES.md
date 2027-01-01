# Tổng hợp tính năng StudentWallet

Tổng hợp từ đề cương **CSC13009 — StudentWallet** và chia đều **6 tính năng / thành viên** (xem bảng phân công chi tiết tại [TEAM_ALLOCATION.md](TEAM_ALLOCATION.md)).
*(Các tính năng **06, 08** tạm đánh dấu **`[TBD]`** — mỗi người phụ trách có thể đề xuất ý tưởng thuộc bất kỳ module nào và làm vào giai đoạn cuối).*

---

## 1. Module `:feature:transaction` — Phụ trách: Phan Van Viet (`6 tính năng`)

| ID | Tính năng | Mô tả ngắn & Công nghệ |
| :-: | :--- | :--- |
| **01** | Custom Financial Numeric Keypad | Phím số tài chính (`+`, `-`, `×`, `÷`), Haptic feedback, format VND, validate `0 < số tiền <= 999 triệu`. |
| **02** | Quản lý đa ví, chuyển tiền nội bộ và đối soát | Chọn ví cho từng giao dịch, lịch định kỳ và sao kê. Room v6 ghi chuyển tiền và phí trong một thao tác nguyên tử. Hỗ trợ hoàn tác, điều chỉnh theo số dư thực tế và xem biến động tài sản 7 ngày. |
| **03** | Recurring Expense Management | Thu chi lặp theo ngày, tuần, tháng hoặc năm, tùy chỉnh khoảng lặp, nhắc hạn, sửa, tạm dừng và bỏ kỳ. WorkManager kiểm tra lịch và ghi bù khi cần. |
| **04** | Full-text Search FTS4 & Multi-filter | Room FTS4 tìm kiếm `< 16ms` có highlight từ khóa; lọc theo Date Range, Range Slider, phương thức thanh toán. |
| **17** | Bulk Data Import (CSV / Excel) | Đọc CSV/XLSX, dò tiêu đề, ghép ghi nợ và ghi có, phân loại, kiểm tra trùng, đối chiếu số dư, lưu ánh xạ và hoàn tác đợt nhập. |
| **26** | Periodic Trend Comparison | Phân tích biến động thu/chi theo từng tháng (MoM), tự sinh nhận xét xu hướng, tính Savings Rate, so sánh hai khoảng ngày và dự báo số dư cuối tháng. |

## 2. Modules `:feature:scanner` và `:feature:assistant` — Phụ trách: Phi Hoang Duc (`6 tính năng`)

| ID | Tính năng | Mô tả ngắn & Công nghệ |
| :-: | :--- | :--- |
| **13** | Automatic Receipt Capture | CameraX + thuật toán Laplacian variance tự chụp khi ảnh nét nhất, hỗ trợ flash, tap-to-focus, chọn từ Gallery. |
| **14** | Trợ lý tài chính AI | [`:feature:assistant`](../feature/assistant/README.md) nhận câu nói hoặc câu gõ tiếng Việt, phân tích câu thông dụng trên máy và dùng Gemini qua Firebase AI Logic để nhận diện ý định cho câu phức tạp. App tính số liệu từ Room và luôn yêu cầu xác nhận trước khi lưu giao dịch. |
| **15** | Receipt Verification & Matching | Review Assistant đối chiếu ảnh gốc + dữ liệu OCR, sửa nhanh, tự map danh mục (`WinMart -> Groceries`), lưu WebP. |
| **16** | VietQR & MoMo QR Reader | ML Kit Barcode Scanning giải mã chuẩn EMVCo, tách STK, ngân hàng, số tiền, nội dung chuyển khoản vào form. Từ một lần quét có thể mở 44 ứng dụng ngân hàng và ví để trả tiền: MB, VietinBank, ACB, BIDV, OCB được điền sẵn qua VietQR.io, các ứng dụng khác quét ảnh QR do app lưu sẵn. Quay lại app chỉ cần một lần xác nhận để ghi khoản chi. |
| **18** | Local Receipt Image Library | Xem ảnh hóa đơn độ phân giải cao với Coil, hỗ trợ xoay `90°`, zoom, xóa giải phóng bộ nhớ. |
| **22** | One-Tap Debt Payment (VietQR) | Chia một hóa đơn thành nhiều mã VietQR, mỗi người một mã và một số tiền sửa được, trừ phần đã đưa tiền mặt. Gửi ảnh có số tiền và lời nhắn qua Zalo, Messenger hoặc ứng dụng khác, nhắc người chưa trả, theo dõi theo từng đợt, thu lại đợt cũ, sửa, xóa và hoàn tác. Quét mã QR để thêm tài khoản nhận. Có mã cá nhân để người đứng cạnh quét ngay. |

## 3. Module `:feature:budget` — Phụ trách: Nguyen Trung Chinh (`6 tính năng`)

| ID | Tính năng | Mô tả ngắn & Công nghệ |
| :-: | :--- | :--- |
| **07** | Flexible Multi-period Budget | Tạo hạn mức tháng/danh mục qua Slider, validate tổng hạn mức con `<=` thu nhập, tính Daily Safe-to-Spend. |
| **08** | `[TBD - Chinh tự chọn]` | *Tự do đề xuất ý tưởng (không bắt buộc thuộc budget; có thể làm cuối).* |
| **09** | Saving Piggy Bank Goals | Tạo mục tiêu tiết kiệm, nạp từ ví chính, dự báo ngày đạt mục tiêu, Lottie Confetti khi đạt 100%. |
| **10** | Tiered Overspending Alerts | Smart Notification khi vượt `80%`, `90%`, `100%` hạn mức, cho phép bật/tắt cảnh báo từng danh mục. |
| **11** | Drag-and-Drop Budget Reallocation | Kéo-thả card để chuyển phần ngân sách dư sang danh mục khác, lưu lịch sử điều chỉnh vào Room. |
| **25** | Interactive Spending Charts | Donut Chart, Stacked Bar, Trend Line bằng Compose Canvas; chạm lát Donut để lọc chi tiêu con. |

## 4. Module `:feature:group` — Phụ trách: Nguyen Anh Thai (`6 tính năng`)

| ID | Tính năng | Mô tả ngắn & Công nghệ |
| :-: | :--- | :--- |
| **06** | `[TBD - Thai tự chọn]` | *Tự do đề xuất ý tưởng (không bắt buộc thuộc group; có thể làm cuối).* |
| **19** | Roommate / Travel Group Management | Room N-N (`GroupEntity`, `MemberEntity`, `GroupMemberCrossRef`), avatar màu, quy tắc chia mặc định, quyền admin local. |
| **20** | 4-Mode Expense Splitting Toolkit | 4 chế độ chia: Đều, %, Số tiền cố định, Theo món; kiểm tra tổng chia = `100%` hóa đơn (lệch = `0 VND`). |
| **21** | Debt Path Optimization (Min-Cash Flow) | Thuật toán Greedy Min-Cash Flow tối ưu giao dịch trả nợ từ $O(N^2)$ xuống còn tối đa $N - 1$ giao dịch. |
| **23** | Group Settlement Export | Xuất bảng tất toán nhiều phần (KPI, biểu đồ, số dư, gợi ý trả nợ, chi tiết khoản chi) ra PDF, `.xlsx`, CSV và chia sẻ qua Zalo/Messenger. |
| **24** | Group Cash Flow Timeline | Timeline toàn bộ chi tiêu & trả nợ của nhóm, lọc theo thành viên, Safe Revert không làm lệch đồ thị nợ. Kèm chế độ **Nhóm liên kết (Online)** tùy chọn ([`server/README.md`](../server/README.md): Google OIDC, mã mời/QR, thành viên Online/Offline, kiểm chứng biên lai 2 chiều, FCM push, biên nhận Gmail). |

## 5. Module `:feature:security` (+ Widget & Audit) — Phụ trách: Phan Huu Danh (`6 tính năng`)

| ID | Tính năng | Mô tả ngắn & Công nghệ |
| :-: | :--- | :--- |
| **05** | Quick Expense Entry từ Widget | Nút "Quick Add" trên Widget mở Translucent Dialog nhập nhanh số tiền, lưu DB và cập nhật Widget. |
| **12** | Financial Discipline Audit Journal | Tổng kết tháng kèm Financial Score `0–100`, Heatmap Calendar kiểu GitHub Contribution Graph. |
| **27** | Glance AppWidget | `androidx.glance` hỗ trợ `2x2`, `4x1`, `4x2` hiển thị số dư, chi tiêu hôm nay, cảnh báo ngân sách. |
| **28** | Biometric & PIN App Lock | `BiometricPrompt` + PIN 6 số băm PBKDF2 trong Android Keystore; tự khóa sau `30 giây` ở chế độ nền. |
| **29** | AES-256 Encrypted Backup & Restore | Xuất DB & ảnh hóa đơn ra file `.wallet` mã hóa AES-256-GCM (định dạng v2 streaming, hỗ trợ khôi phục chỉ đọc bản v1 CBC cũ); PBKDF2 + xác thực SHA-256 checksum khi restore. |
| **30** | Currency, Theme, Language & Export | Đổi ngôn ngữ (`10` ngôn ngữ + mặc định hệ thống), tiền tệ (`VND/USD/EUR`), Dark/Light Theme (DataStore); xuất báo cáo tài chính cá nhân ra PDF, `.xlsx`, CSV. |

---

## Các tiểu tiết UX/UI gốc đã làm kèm (từ Proposal cũ của mục 02, 06, 08)

Ba ý cũ của mục **02, 06, 08** tuy quá nhỏ để tính thành một tính năng đồ án độc lập, nhưng đều **rất cần cho trải nghiệm app và dễ cài đặt**, nên đã được làm lồng ghép trực tiếp vào các màn hình chính (nhường slot `02, 06, 08` cho tính năng mới xứng tầm hơn):

- **Gợi ý danh mục tự động cơ bản** *(ý cũ của `02`)* → Đã làm trong **Feature `01` (`:feature:transaction`)**: gợi ý nhanh danh mục từ ghi chú bằng Rule Engine / từ khóa cơ bản, không tự ghi đè lựa chọn.
- **Undo 5 giây khi xóa giao dịch** *(ý cũ của `06`)* → Đã làm trong **Feature `01` / `04` (`:feature:transaction`)**: Soft-delete (`is_deleted = true`) kèm Snackbar đếm ngược 5 giây để hoàn tác trước khi xóa thật & tính lại ngân sách.
- **Progress Bar đổi màu động cho Ngân sách** *(ý cũ của `08`)* → Đã làm trong **Feature `07` (`:feature:budget`)**: `BudgetProgressBar` dùng `animateColorAsState` với token `budgetOk` / `budgetWarn` / `budgetBad`.

---

## Tech Stack hiện tại

- **UI:** Jetpack Compose, Material Design 3, Lottie Compose, Compose Canvas, Coil
- **Local Storage:** Room (`AppDatabase` v7, 1-N & N-N Relations; chỉ mục FTS4 trong bộ nhớ ở `:feature:transaction`) + Preferences DataStore
- **Background & OS:** WorkManager, Glance AppWidget, Android Canvas PDF Generator
- **Computer Vision:** CameraX + Google ML Kit Text Recognition v2 + ML Kit Barcode Scanning
- **AI Assistant:** Rule-based trên máy + Gemini qua Firebase AI Logic (tùy chọn, `:feature:assistant`)
- **Security:** `BiometricPrompt` + PIN 6 chữ số (PBKDF2, khóa Keystore AES-256-GCM), backup AES-256-GCM (v2 streaming, hỗ trợ khôi phục bản v1 CBC cũ), xác thực SHA-256
