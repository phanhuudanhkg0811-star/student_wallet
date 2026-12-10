# Module `:feature:transaction` — Phan Van Viet (6 tính năng)

Chứa giao diện & logic xử lý cho cụm **Quản lý giao dịch & Xu hướng chi tiêu**:

- **Feature 01:** Custom Financial Numeric Keypad
- **Feature 02:** `[TBD - Phan Van Viet tự chọn (không ràng buộc module; có thể làm cuối)]`
- **Feature 03:** Recurring Expense Management (`WorkManager`)
- **Feature 04:** Full-text Search FTS4 & Multi-dimensional Filtering
- **Feature 17:** Bulk Data Import (`.csv`, `.xlsx`)
- **Feature 26:** Periodic Spending Trend Comparison Analysis (MoM & Savings Rate)

## Luồng giao dịch cơ bản

Đã thay màn hình placeholder bằng danh sách Room theo ngày, tổng thu/chi và bộ lọc loại giao dịch. Nút thêm ở app mở form nhập; chạm một dòng để xem, sửa hoặc xóa.

- Bàn phím tài chính có cộng/trừ/nhân/chia, ưu tiên nhân/chia, số thập phân trung gian và haptic. Phép tính dùng phân số chính xác; giá trị lưu phải là số nguyên từ 1 đến 999.000.000. Nút `=` chỉ chấp nhận kết quả hợp lệ để lưu, không tự làm tròn tiền.
- Form gồm thu/chi, danh mục, ngày, phương thức thanh toán, ghi chú; gợi ý danh mục dựa trên từ khóa và không tự ghi đè lựa chọn.
- Sửa giữ nguyên ID và ảnh hóa đơn. Contract `TransactionEditor` trong `core` cung cấp các cập nhật có điều kiện, không chèn lại giao dịch đã bị xóa.
- Khi app khóa, các cửa sổ form/chi tiết được ẩn; bản nháp vẫn nằm trong ViewModel để tiếp tục sau khi mở khóa.
- Xóa mềm loại giao dịch khỏi các Flow tính số dư ngay. Có Undo 5 giây tính bằng đồng hồ đơn điệu; sau đó xóa hàng đang bị đánh dấu. Nếu process/ViewModel bị hủy trước khi dọn hàng, tombstone vẫn được giữ ẩn, không tự xuất hiện lại. Ảnh hóa đơn không bị xóa cùng giao dịch.
- `TransactionModule` được đăng ký ở app; các feature khác tiếp tục sử dụng `TransactionRepository` như cũ. Không đổi schema Room, không import chéo feature.

Unit test bao phủ số học, validation, gợi ý danh mục, đổi ngày, lưu lặp, lỗi lưu, sửa và thời hạn Undo. `TransactionEditorDatabaseTest` trong `core/src/androidTest` kiểm tra các truy vấn trên SQLite thật.

Các tính năng 02, 03, 04 (FTS và bộ lọc nâng cao), 17, 26 chưa được triển khai trong thay đổi này.
