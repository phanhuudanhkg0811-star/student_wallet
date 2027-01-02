# Module `:feature:transaction` — Phan Van Viet (6 tính năng)

Chứa giao diện & logic xử lý cho cụm **Quản lý giao dịch & Xu hướng chi tiêu**:

- **Feature 01:** Custom Financial Numeric Keypad
- **Feature 02:** [Quản lý đa ví, chuyển tiền và đối soát](#f02)
- **Feature 03:** Recurring Expense Management (`WorkManager`)
- **Feature 04:** Full-text Search FTS4 & Multi-dimensional Filtering
- **Feature 17:** Bulk Data Import (`.csv`, `.xlsx`)
- **Feature 26:** Periodic Spending Trend Comparison Analysis (MoM & Savings Rate)

[Kịch bản demo, file mẫu và kết quả kiểm thử](../../docs/transaction-verification.md)

## Sổ giao dịch và số dư hiện tại

Dòng tiêu đề ngày hiển thị thu trừ chi của các dòng đang xem. Vuốt sang phải để sửa, sang trái để mở xác nhận xóa. Chạm vào dòng vẫn mở chi tiết với các nút tương ứng. Phí chuyển ví chỉ thay đổi qua lịch sử ví. Khi tạo giao dịch mới, hàng **Hay dùng** gợi ý tối đa bốn danh mục đã dùng ít nhất hai lần trong 500 giao dịch gần nhất cùng ví và loại. Thuật toán bỏ qua phí chuyển, dòng đã xóa và giao dịch chưa đến giờ. Việc chọn danh mục luôn do người dùng quyết định.

Trang chủ, tiện ích màn hình chính, Ngân sách và trình xuất báo cáo chỉ tính các khoản đến thời điểm hiện tại. Mỗi lần dữ liệu thay đổi, ứng dụng đọc lại đồng hồ và tính lại khi khoản kế tiếp đến giờ. Sổ đầy đủ và sao lưu vẫn giữ giao dịch tương lai. Tổng tài sản gồm số dư mở ví, dòng thu chi và điều chỉnh đối soát. Chuyển nội bộ chỉ làm giảm tổng tài sản bằng phí chuyển. Số dư khả dụng trừ thêm số đã góp vào các hũ.

## Công cụ sổ giao dịch

Nhấn biểu tượng dấu trang ở cạnh số lượng kết quả trong **Giao dịch**. Mục **Mẫu** cho lưu nội dung giao dịch làm mẫu và mở bản nháp với ngày giờ mới. **Bộ lọc** lưu điều kiện tìm hiện tại, gồm từ khóa, loại, mốc ngày cố định, ví, danh mục, khoảng tiền và phương thức. Có thể gỡ từng mục đã lưu. **Sửa nhiều** cho chọn các dòng cùng loại thu hoặc chi từ kết quả hiện tại và đổi danh mục sau khi xác nhận. Nếu dữ liệu đã đổi trong lúc chọn, toàn bộ lần sửa bị hủy. Phí chuyển ví được quản lý trong lịch sử chuyển ví.

## Luồng giao dịch cơ bản

Đã thay màn hình placeholder bằng danh sách Room theo ngày, tổng thu/chi và bộ lọc loại giao dịch. Nút thêm ở app mở form nhập; chạm một dòng để xem, sửa hoặc xóa.

- Bàn phím tài chính có cộng/trừ/nhân/chia, ưu tiên nhân/chia, số thập phân trung gian và haptic. Phép tính dùng phân số chính xác; giá trị lưu phải là số nguyên từ 1 đến 999.000.000. Nút `=` chỉ chấp nhận kết quả hợp lệ để lưu, không tự làm tròn tiền.
- Form gồm thu/chi, danh mục, ngày, phương thức thanh toán, ghi chú; gợi ý danh mục dựa trên từ khóa và không tự ghi đè lựa chọn.
- Sửa giữ nguyên ID và ảnh hóa đơn. Contract `TransactionEditor` trong `core` cung cấp các cập nhật có điều kiện, không chèn lại giao dịch đã bị xóa.
- Khi app khóa, các cửa sổ form/chi tiết được ẩn; bản nháp vẫn nằm trong ViewModel để tiếp tục sau khi mở khóa.
- Xóa mềm loại giao dịch khỏi các Flow tính số dư ngay. Có Undo 5 giây tính bằng đồng hồ đơn điệu; sau đó xóa hàng đang bị đánh dấu. Nếu process/ViewModel bị hủy trước khi dọn hàng, tombstone vẫn được giữ ẩn, không tự xuất hiện lại. Ảnh hóa đơn không bị xóa cùng giao dịch.
- `TransactionModule` được đăng ký ở app; các feature khác tiếp tục sử dụng `TransactionRepository` như cũ. Mẫu và bộ lọc dùng bảng `ledger_presets` của Room v7.

Unit test bao phủ số học, validation, gợi ý danh mục, đổi ngày, lưu lặp, lỗi lưu, sửa và thời hạn Undo. `TransactionEditorDatabaseTest` trong `core/src/androidTest` kiểm tra các truy vấn trên SQLite thật.

## Feature 26 — So sánh thu chi theo tháng

Trong tab giao dịch, chọn **Xu hướng** để xem tổng thu/chi của một tháng và tháng liền trước, chênh lệch bằng tiền và phần trăm MoM, chênh lệch thu − chi, tỷ lệ tiết kiệm và nhận xét tự động. Có thể chuyển tháng trong khoảng từ tháng có dữ liệu đầu tiên tới tháng hiện tại hoặc tháng có dữ liệu tương lai cuối cùng, và quay lại tháng hiện tại.

- Thống kê dùng toàn bộ giao dịch đang hoạt động, độc lập bộ lọc danh sách. Thêm, sửa (kể cả chuyển ngày sang tháng khác), xóa và Undo cập nhật qua Flow của repository.
- Gộp tháng theo múi giờ thiết bị bằng `YearMonth`; tháng liền trước luôn là tháng lịch ngay trước, kể cả khi không có dữ liệu. Tổng hợp trên `Dispatchers.Default`, không đổi schema Room hay contract core/app.
- MoM = `(tháng đang xem − tháng trước) / tháng trước × 100%`. Nếu tháng trước bằng 0 thì chỉ hiện chênh lệch tiền, không gán phần trăm tăng trưởng.
- Savings Rate = `(thu − chi) / thu × 100%`, làm tròn một chữ số thập phân bằng `BigDecimal`. Có thể âm khi chi vượt thu; không xác định khi thu bằng 0. Đây là chênh lệch giao dịch, độc lập số tiền nạp hũ tiết kiệm của module budget.
- Tháng hiện tại có chú thích rằng dữ liệu chưa đủ tháng và đang so với cả tháng trước, không chuẩn hóa theo số ngày. Trong tháng hiện tại, chỉ tính khoản đã đến thời điểm ghi nhận và cập nhật theo phút. Các tháng sau vẫn xem được dưới dạng tháng tương lai. Sổ giao dịch hiển thị đầy đủ các dòng đã lưu, kể cả khoản tương lai.
- Đồng hồ tháng và múi giờ được đọc lại khi mở màn hình và mỗi 60 giây; tháng lịch sử đang chọn được giữ khi dữ liệu thay đổi. Cài đặt tiền tệ dùng cùng formatter hiện có, không quy đổi tỷ giá.

Unit test kiểm tra công thức, số lớn, mẫu số 0, năm nhuận, giao tháng/năm, múi giờ, dữ liệu xóa, cập nhật Flow, điều hướng, retry, đổi tiền tệ và chuyển tháng khi app đang mở. Cần smoke test giao diện trên thiết bị/emulator trước khi nghiệm thu.

## Feature 04 — Tìm kiếm và lọc giao dịch

- Khi nhấn phím tìm kiếm hoặc mở một kết quả, ứng dụng ghi nhớ tối đa sáu từ khóa trong bộ nhớ của màn hình. Chạm ô tìm kiếm trống để dùng lại hoặc chọn **Xóa lịch sử**. Lịch sử gần đây được xóa khi màn hình nhận trạng thái khóa. Bộ lọc đã lưu vẫn nằm trong Room.
- Tìm theo đầu từ trong ghi chú và danh mục, không phân biệt hoa thường hoặc dấu tiếng Việt. Ví dụ `com tr` khớp “Cơm trưa”. Tất cả từ khóa phải khớp, có thể nằm ở hai trường khác nhau. Kết quả tô sáng cả từ trong văn bản gốc.
- Lọc thu/chi kết hợp khoảng ngày theo giờ địa phương (bao gồm hai ngày biên), khoảng tiền (thanh kéo hoặc nhập chính xác) và một hoặc nhiều phương thức thanh toán. Để trống một đầu để bỏ giới hạn đó. “Đặt lại” xóa mọi điều kiện.
- Số lượng và tổng thu/chi trên sổ tính theo kết quả. Tab Xu hướng vẫn dùng toàn bộ giao dịch đang hoạt động.
- Chỉ mục Room FTS4 chạy trong bộ nhớ, thuộc vòng đời của `TransactionViewModel`. Khi ô tìm kiếm nhận tiêu điểm, ứng dụng bắt đầu tạo chỉ mục từ dữ liệu `TransactionRepository` trên luồng nền. Khi tìm kiếm, mỗi danh sách mới cập nhật các ghi chú/danh mục đã thay đổi và bỏ các ID đã xóa. Khi không có từ khóa, bộ lọc chạy trực tiếp trên danh sách. Không đổi schema của `student_wallet.db`. Đổi lại, chi phí bộ nhớ và thời gian tạo chỉ mục lần đầu tăng theo số giao dịch.

Chạy `:feature:transaction:connectedDebugAndroidTest` trên thiết bị để kiểm tra Room thật. `RoomLedgerIndexTest` ghi p50/p95 vào Logcat với tag `LedgerSearch` cho 100 lượt tìm và lọc trên 10.000 dòng sau khi làm nóng. Đối chiếu với mục tiêu dưới 16 ms trên thiết bị demo. Phép đo không gồm tạo chỉ mục ban đầu hoặc vẽ giao diện.

## So sánh và dự báo trong Xu hướng (26)

- **So sánh kỳ** đặt A từ đầu tuần, tháng, quý hoặc năm đến hôm nay, B là cả kỳ trước. Có thể tự đặt bốn mốc ngày. Số liệu chỉ gồm giao dịch đã ghi nhận tới thời điểm hiện tại. A − B so sánh chênh lệch thu trừ chi. Danh sách bên dưới hiển thị tối đa 5 khoản chi lớn nhất của A.
- **Dự báo** dùng số dư hiện tại theo ví hoặc tất cả ví, cộng thu và trừ chi đã lên lịch đến cuối tháng (gồm giao dịch tương lai đã nhập). Chi ước tính bằng tổng chi ngoài lịch trong 30 ngày trọn vẹn trước hôm nay chia 30 và nhân số ngày còn lại sau hôm nay. Bỏ qua phí chuyển ví và khoản có mã lịch. Ngày cảnh báo là ngày đầu tiên có số dư cuối ngày dự kiến âm.
- Kết quả là ước tính. Lịch sử trước v7 chưa có mã lịch nên có thể nằm trong chi ước tính. Chạm hoặc kéo ngang trên biểu đồ để xem ngày và số dư tại mốc đã chọn. Biểu đồ bắt đầu ở số dư hiện tại và hiển thị số dư dự kiến cuối từng ngày. Dự báo dùng cùng quy tắc ghép lịch với sổ giao dịch như bên dưới. Số dư tổng gồm tiền tiết kiệm và ví lưu trữ.

## Thu chi định kỳ (03)

Mở **Giao dịch → Định kỳ** khi chưa lọc sổ. Chọn loại thu hoặc chi, ví, danh mục, số tiền, chu kỳ và khoảng lặp 1–365 đơn vị. Ngày đầu chỉ định phải từ ngày mai. Nếu để trống, lịch tháng dùng ngày đã chọn gần nhất chưa qua mốc 00:01, các đơn vị khác bắt đầu ngày mai. Ngày cuối bao gồm cả ngày được chọn. Ngày 29–31 được giới hạn ở cuối tháng ngắn, sau đó trở lại mốc gốc.

Khi đến hạn, ứng dụng tìm một giao dịch chưa gắn lịch, còn hiệu lực và không phải phí chuyển ví. Ngày địa phương, ví, loại thu/chi, số tiền, danh mục, phương thức và ghi chú phải khớp. Ghi chú bỏ khoảng trắng ở hai đầu và phân biệt hoa thường khi so với tên lịch. Nếu có nhiều dòng khớp, lịch nhận một dòng, giữ nguyên ID và giờ ghi. Mỗi dòng chỉ gắn một lịch. Hãy đặt ghi chú khác nếu đây là hai khoản riêng. Nếu dòng được gắn lịch đến từ sao kê, ứng dụng chặn hoàn tác toàn bộ đợt nhập đó để bảo toàn lịch sử đã ghi.

Bảng tổng quan hiển thị thu chi 30 ngày và khoản chi kế tiếp. Dùng các nút lọc để xem riêng lịch đang hoạt động, tạm dừng hoặc đã kết thúc. Mở lịch 30 ngày để xem các kỳ sắp tới. Từng lịch có thể sửa, tạm dừng, tiếp tục, bỏ qua kỳ kế tiếp hoặc xóa. Kỳ đã qua trong lúc tạm dừng không được ghi bù. Các giao dịch đã ghi vẫn được giữ. Lịch sử hiển thị tối đa 12 giao dịch gần nhất được gắn mã lịch từ v7. Cảnh báo trên thẻ so sánh số tiền một kỳ với số dư ví hiện tại.

WorkManager kiểm tra hằng ngày theo giờ thiết bị, có thể chạy trễ và ghi bù. Nhắc trước 1, 3 hoặc 7 ngày, chọn 0 để tắt. Thông báo cần quyền hệ thống. Nếu máy không chạy tác vụ vào ngày nhắc, thông báo trước hạn có thể bị bỏ lỡ.

## Nhập sao kê (17)

Mở **Giao dịch → Nhập sao kê** khi chưa lọc sổ. Chọn CSV UTF-8 (dấu phẩy, chấm phẩy hoặc tab) hoặc XLSX (sheet1.xml, hệ ngày 1900). Tự dò tiêu đề trong 40 dòng có dữ liệu đầu tiên. Tệp có tối đa 5 MiB, 5.000 giao dịch và 64 cột. Với Excel, dùng giá trị có sẵn trong tệp, không tính lại công thức.

Thanh tiến trình gồm chọn tệp, nhận diện cột, kiểm tra giao dịch và hoàn tất. Khi nhận diện được đầy đủ cột, ứng dụng mở thẳng phần kiểm tra. Mở **Cột dữ liệu và danh mục** để sửa ánh xạ, sau đó chọn **Kiểm tra giao dịch** trước khi xác nhận. Nếu số dư lệch, kiểm tra lại dữ liệu hoặc chọn **Vẫn nhập**.

Ứng dụng đọc thêm ngày dạng `dd.MM.yyyy`, `yyyy/MM/dd`, số âm trong ngoặc và khoảng trắng phân nhóm hàng nghìn. Nếu đọc đủ số dư và số tiền từng dòng, ứng dụng đối chiếu toàn bộ sao kê trước khi loại dòng trùng. Thiếu dữ liệu đối chiếu thì không thể kết luận file cân đối.

Ví dụ CSV

```csv
Date,Amount,Description
15/12/2026,-72000,Sách môn Thiết kế
2026-12-15,1500000,Trợ cấp
```

Chọn cột ngày, số tiền và ghi chú (tùy chọn), sau đó kiểm tra danh mục chi và thu. Trong bước xem trước, có thể đổi danh mục cho từng dòng miễn là cùng loại thu/chi; lựa chọn được kiểm tra lại trong cùng giao dịch Room khi lưu và toàn bộ lần nhập sẽ hủy nếu danh mục đã chọn không còn khả dụng. Chế độ theo dấu coi số âm là chi và số dương là thu. Nếu có hai cột ghi nợ và ghi có, có thể đọc cùng lúc. Dòng có cả hai số tiền khác 0 sẽ báo lỗi. Ánh xạ được nhớ trên máy sau khi nhập thành công. Có thể bật phân loại theo từ khóa và kiểm tra lại từng dòng. Số tiền là số nguyên theo đơn vị tiền hiện tại, không quy đổi ngoại tệ. Ứng dụng giữ giờ địa phương nếu có (HH:mm hoặc HH:mm:ss) và đặt phương thức chuyển khoản cho sao kê thường. Giới hạn ghi chú là 500 ký tự. Dòng vượt giới hạn được báo lỗi để người dùng tự chỉnh.

Có thể nhập báo cáo cá nhân do Student Wallet xuất ra nếu đơn vị tiền trùng với ví. Ứng dụng nhận diện tiêu đề, bỏ phần tổng kết, đối chiếu danh mục theo tên, giữ phương thức và thời gian đến phút. Báo cáo dùng dấu gạch ngang cho ghi chú trống nên một ghi chú chỉ chứa dấu gạch ngang cũng được hiểu là trống. Báo cáo không chứa ảnh hay lịch định kỳ.

Khi xem trước, ứng dụng đối chiếu ngày, loại, số tiền và ghi chú (bỏ khoảng trắng ở hai đầu và không phân biệt hoa thường). Nếu có giờ, ứng dụng so sánh cả thời gian. Người dùng có thể chọn **Vẫn nhập dòng này** cho từng khoản nghi trùng. Đổi ánh xạ sẽ xóa lựa chọn này. Ứng dụng giữ tập khóa của phiên để tránh đọc lại sổ khi đổi cột.

Khi một giao dịch đang chờ hoàn tác, nút nhập sẽ tạm khóa. Nếu phát hiện giao dịch mới bị xóa mềm trong lúc xem trước, hãy hoàn tác hoặc chờ xóa xong rồi bấm xác nhận lại. Khi xác nhận, ứng dụng đối chiếu dữ liệu hiện tại trong một giao dịch Room trên luồng IO. Chỉ ghi các dòng khớp với nội dung đã duyệt.

### Kiểm thử nhập sao kê

1. Dùng [CSV giả lập](../../docs/samples/statement-demo.csv) trong một ví thử trống. Kiểm tra ba dòng hợp lệ, thu 500.000, chi 150.000 và chênh lệch đối chiếu 0. Đầu kỳ và cuối kỳ trên file chỉ phục vụ đối chiếu, không tự điều chỉnh số dư ví.
2. Thử nhập lại cùng ví. Các khoản trùng và khoản nghi trùng với chuyển nội bộ cùng ngày, cùng chiều và số tiền sẽ chờ người dùng duyệt.
3. Mở **Nhập sao kê → Lịch sử nhập sao kê** theo ví để hoàn tác toàn bộ đợt. Sửa hoặc xóa một dòng trước khi thử lại để kiểm tra cơ chế chặn hoàn tác. Bộ lọc và mẫu được lưu trong Room cùng sổ giao dịch.

Nhận diện tên trong phần đầu file cho Vietcombank, MB Bank, Techcombank, BIDV, VietinBank, ACB, TPBank, VPBank, Agribank và Sacombank. Đây là nhận diện nhãn dựa trên dữ liệu giả lập. Chưa xác minh định dạng sao kê chính thức của từng ngân hàng. Hãy kiểm tra cột, chiều thu chi và số tiền trước khi lưu. Không hỗ trợ XLS cũ hoặc PDF.

## Lưu ý tích hợp

- Lịch định kỳ nằm trong DataStore riêng. Bản sao lưu .wallet v2 lưu cả mã ví, quy tắc lặp và ngày đến hạn. Khi khôi phục lịch cũ thiếu mã ví, dùng ví số 1.
- Màn sửa kiểm tra tệp ảnh hóa đơn trước khi hiện trạng thái đính kèm. Việc dọn đường dẫn ảnh đã xóa cần phối hợp với thư viện ảnh vì nhiều giao dịch có thể dùng chung tệp.

## F02

Mở **Trang chủ → Ví của tôi** hoặc biểu tượng ví trong **Giao dịch**. Dữ liệu chỉ được ghi trên máy. Mỗi ví dùng đơn vị tiền chung của ứng dụng, không có chuyển khoản thật hoặc quy đổi ngoại tệ.

- Khi nâng cấp lên Room v6, ví số 1 nhận toàn bộ giao dịch cũ với số dư ban đầu bằng 0. Có thể đổi tên ví hoặc đối soát để khớp thực tế.
- Mở một ví để đổi tên, loại, màu, thứ tự hoặc đặt làm mặc định. Lưu trữ giữ nguyên lịch sử và tài sản. Hãy chuyển số dư về ví khác nếu muốn đóng ví. Đổi ví mặc định và xóa lịch định kỳ liên quan trước khi lưu trữ.
- Số dư từng ví bằng số dư đầu kỳ cộng thu trừ chi, cộng tiền chuyển vào trừ tiền chuyển đi và cộng chênh lệch đối soát. Phí được ghi một lần dưới dạng khoản chi. Chỉ số dư khả dụng chung mới trừ tiền dành cho hũ tiết kiệm.
- Số dư ban đầu là mốc chung cho toàn bộ lịch sử. Đồ thị 7 ngày tính ngược từ tổng số dư, loại giao dịch tương lai. Các lệnh chuyển nội bộ không tác động tổng tài sản ngoài phí. Đối soát có lý do riêng và không tính vào thu chi.
- Chọn ví khi ghi sổ, thêm lịch định kỳ hoặc nhập sao kê. Đổi ví khi nhập sẽ đặt lại các lựa chọn từng dòng và tính lại trùng lặp trong ví được chọn. Các luồng không chọn ví dùng ví mặc định.
- Bộ lọc sổ và xu hướng tháng có thể chọn cả ví đã lưu trữ. Mỗi bộ lọc hoạt động độc lập.

### Kiểm thử thủ công

1. Trên dữ liệu thử, tạo hai ví A và B với 3.000.000 và 200.000 đồng. Đặt A làm mặc định, tạo giao dịch thử, kiểm tra vị trí, xóa và hoàn tác. Xóa lại và để hết thời gian hoàn tác trước bước 2.
2. Trên hai ví có đúng số dư ban đầu, chuyển 300.000 từ A sang B, phí 2.000. Kiểm tra A còn 2.698.000, B có 500.000. Chi tiêu tăng đúng 2.000.
3. Hoàn tác từ lịch sử và kiểm tra phí được gỡ. Thử lặp lại sau khi đã tiêu tiền ở ví nhận, bảo đảm không thể hoàn tác nếu ví nhận thiếu tiền.
4. Đối soát ví A xuống 2.950.000 với lý do. So sánh tổng tài sản, số dư khả dụng, báo cáo tháng và các bộ lọc theo ví.
5. Thử chuyển khi thiếu tiền, khóa ứng dụng trong lúc nhập, đổi cỡ chữ, xoay màn hình, lưu trữ và khôi phục ví. Kiểm tra sao lưu và phục hồi trên dữ liệu thử cả trước và sau v6.
