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

## Feature 26 — So sánh thu chi theo tháng

Trong tab giao dịch, chọn **Xu hướng** để xem tổng thu/chi của một tháng và tháng liền trước, chênh lệch bằng tiền và phần trăm MoM, chênh lệch thu − chi, tỷ lệ tiết kiệm và nhận xét tự động. Có thể chuyển tháng trong khoảng từ tháng có dữ liệu đầu tiên tới tháng hiện tại hoặc tháng có dữ liệu tương lai cuối cùng, và quay lại tháng hiện tại.

- Thống kê dùng toàn bộ giao dịch đang hoạt động, độc lập bộ lọc danh sách. Thêm, sửa (kể cả chuyển ngày sang tháng khác), xóa và Undo cập nhật qua Flow của repository.
- Gộp tháng theo múi giờ thiết bị bằng `YearMonth`; tháng liền trước luôn là tháng lịch ngay trước, kể cả khi không có dữ liệu. Tổng hợp trên `Dispatchers.Default`, không đổi schema Room hay contract core/app.
- MoM = `(tháng đang xem − tháng trước) / tháng trước × 100%`. Nếu tháng trước bằng 0 thì chỉ hiện chênh lệch tiền, không gán phần trăm tăng trưởng.
- Savings Rate = `(thu − chi) / thu × 100%`, làm tròn một chữ số thập phân bằng `BigDecimal`. Có thể âm khi chi vượt thu; không xác định khi thu bằng 0. Đây là chênh lệch giao dịch, độc lập số tiền nạp hũ tiết kiệm của module budget.
- Tháng hiện tại có chú thích rằng dữ liệu chưa đủ tháng và đang so với cả tháng trước, không chuẩn hóa theo số ngày. Giao dịch tương lai đã lưu vẫn xem được và được đánh dấu tháng tương lai.
- Đồng hồ tháng và múi giờ được đọc lại khi mở màn hình và mỗi 60 giây; tháng lịch sử đang chọn được giữ khi dữ liệu thay đổi. Cài đặt tiền tệ dùng cùng formatter hiện có, không quy đổi tỷ giá.

Unit test kiểm tra công thức, số lớn, mẫu số 0, năm nhuận, giao tháng/năm, múi giờ, dữ liệu xóa, cập nhật Flow, điều hướng, retry, đổi tiền tệ và chuyển tháng khi app đang mở. Cần smoke test giao diện trên thiết bị/emulator trước khi nghiệm thu.

## Feature 04 — Tìm kiếm và lọc giao dịch

- Tìm theo đầu từ trong ghi chú và danh mục, không phân biệt hoa thường hoặc dấu tiếng Việt. Ví dụ `com tr` khớp “Cơm trưa”. Tất cả từ khóa phải khớp, có thể nằm ở hai trường khác nhau. Kết quả tô sáng cả từ trong văn bản gốc.
- Lọc thu/chi kết hợp khoảng ngày theo giờ địa phương (bao gồm hai ngày biên), khoảng tiền (thanh kéo hoặc nhập chính xác) và một hoặc nhiều phương thức thanh toán. Để trống một đầu để bỏ giới hạn đó. “Đặt lại” xóa mọi điều kiện.
- Số lượng và tổng thu/chi trên sổ tính theo kết quả. Tab Xu hướng vẫn dùng toàn bộ giao dịch đang hoạt động.
- Chỉ mục Room FTS4 chạy trong bộ nhớ, thuộc vòng đời của `TransactionViewModel`. Lần tìm đầu tiên tạo chỉ mục từ dữ liệu `TransactionRepository` trên luồng nền. Khi tìm kiếm, mỗi danh sách mới cập nhật các ghi chú/danh mục đã thay đổi và bỏ các ID đã xóa. Khi không có từ khóa, bộ lọc chạy trực tiếp trên danh sách. Không đổi schema của `student_wallet.db`. Đổi lại, chi phí bộ nhớ và thời gian tạo chỉ mục lần đầu tăng theo số giao dịch.

Chạy `:feature:transaction:connectedDebugAndroidTest` trên thiết bị để kiểm tra Room thật. `RoomLedgerIndexTest` ghi p50/p95 vào Logcat với tag `LedgerSearch` cho 100 lượt tìm và lọc trên 10.000 dòng sau khi làm nóng. Đối chiếu với mục tiêu dưới 16 ms trên thiết bị demo. Phép đo không gồm tạo chỉ mục ban đầu hoặc vẽ giao diện.

## Khoản chi định kỳ (03)

Mở **Giao dịch → Định kỳ** khi chưa lọc sổ. Nhập tên, số tiền, danh mục chi, phương thức thanh toán và ngày hằng tháng. Kiểm tra kỳ đầu tiên trước khi lưu. Xóa lịch chỉ dừng các kỳ sau. Thông báo xác nhận là tùy chọn và chỉ hiển thị số lượng giao dịch.

- Mốc ghi sổ là 00:01 theo giờ địa phương. Nếu đã qua mốc của tháng này, lịch bắt đầu từ tháng sau. Ngày 29–31 được giới hạn ở ngày cuối tháng khi cần.
- Một tác vụ WorkManager hằng ngày kiểm tra tất cả lịch. Android có thể trì hoãn tác vụ. Khi chạy lại, tác vụ ghi bù từng kỳ đã đến hạn theo mốc ban đầu. Lịch mất danh mục chi sẽ được bỏ qua và đánh dấu trên giao diện.
- DataStore riêng của module lưu lịch, tháng tiếp theo và ID tạm do Room tạo trong lúc ghi. Nếu bị ngắt trước khi cập nhật tháng, tác vụ đối chiếu ID và thời gian trong sổ trước khi thử lại. Giao dịch được ghi qua `TransactionRepository`. Schema Room dùng chung giữ nguyên.

## Nhập sao kê (17)

Mở **Giao dịch → Nhập sao kê** khi chưa lọc sổ. Chọn CSV UTF-8 (dấu phẩy, chấm phẩy hoặc tab) hoặc XLSX (sheet1.xml, hệ ngày 1900). Tệp cần dòng tiêu đề, tối đa 5 MiB, 5.000 giao dịch và 64 cột. Với Excel, dùng giá trị có sẵn trong tệp, không tính lại công thức.

Ví dụ CSV

```csv
Date,Amount,Description
15/12/2026,-72000,Sách môn Thiết kế
2026-12-15,1500000,Trợ cấp
```

Chọn cột ngày, số tiền và ghi chú (tùy chọn), sau đó kiểm tra danh mục chi và thu. Chế độ theo dấu coi số âm là chi và số dương là thu. Với sao kê tách hai cột ghi nợ và ghi có, nhập lần lượt từng cột và chọn loại tương ứng. Số tiền là số nguyên theo đơn vị tiền hiện tại, không quy đổi ngoại tệ. Ứng dụng dùng ngày địa phương, bỏ phần giờ và đặt phương thức chuyển khoản.

Bảng xem trước loại dòng lỗi và dòng trùng ngày, loại, số tiền và ghi chú (bỏ khoảng trắng ở hai đầu và không phân biệt hoa thường). Các khoản giống nhau trong một ngày có thể bị coi là trùng, nhất là khi bỏ cột ghi chú. Chỉ khi xác nhận, ứng dụng mới kiểm tra lại sổ và ghi các dòng hợp lệ trong một giao dịch Room trên luồng IO.

Tính năng 02 chưa được triển khai.
