# Module `:feature:budget` — Nguyen Trung Chinh (6 tính năng)

Chứa giao diện & logic xử lý cho cụm **Ngân sách, Tiết kiệm & Biểu đồ**:

- **Feature 07:** Flexible Multi-period Budget Setup & Daily Safe-to-Spend — tạo/sửa hạn mức theo kỳ, sửa hoặc xóa hạn mức từng danh mục kèm Undo 5 giây.
- **Feature 08:** `[TBD - Nguyen Trung Chinh tự chọn (không ràng buộc module; có thể làm cuối)]`
- **Feature 09:** Saving Piggy Bank Goals (Lottie Confetti) — nạp/rút từ hũ tiết kiệm, không tạo giao dịch chi.
- **Feature 10:** Tiered Overspending Alerts (`80%` / `90%` / `100%`) — `BudgetAlertMonitor` được khởi động từ `:app`; hiển thị phụ thuộc quyền thông báo và tiến trình app.
- **Feature 11:** Drag-and-Drop Budget Reallocation — lưu lịch sử điều chuyển vào Room.
- **Feature 25:** Interactive Multi-dimensional Spending Analysis Charts — Donut, Stacked Bar, Trend Line vẽ bằng Compose `Canvas` (Vico chỉ khai báo trong version catalog, chưa dùng).

Ngoài ra module có **bank notification listener** (tùy chọn, chỉ đọc app do người dùng chọn; hộp thư local yêu cầu xác nhận trước khi ghi giao dịch qua `TransactionRepository`).

Các file chính: `BudgetScreen.kt`, `BudgetViewModel.kt`, `BudgetEngine.kt`, `BudgetVisuals.kt`, `BudgetWorkspace.kt`, `BudgetAlertMonitor.kt`, `BudgetAlertButton.kt`, `GoalCelebration.kt`, `BudgetModule.kt`, `banklistener/`.

Chi tiết tích hợp Room, widget và kiểm thử: xem [INTEGRATION.md](INTEGRATION.md). Chạy kiểm tra bằng `testDebugUnitTest`, `:app:assembleDebug` và `:feature:budget:lintDebug`.
