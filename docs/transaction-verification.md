# Kiểm thử sổ giao dịch của Việt

## Demo trong 5 phút

Dùng hồ sơ thử với đơn vị VND. Chọn ví trống, tắt mạng và giữ nguyên ngày giờ của máy. Các bước dưới đây có thể thực hiện ngoại tuyến.

| Bước | Thao tác | Kết quả cần thấy |
| --- | --- | --- |
| 1 · F01 | Thêm khoản chi, nhập `20000 + 5000 × 2`, nhấn `=`, đặt ghi chú “Cơm trưa” rồi lưu. | Giao dịch 30.000 đ xuất hiện đúng một lần. |
| 2 · F02 | Tạo ví mới có 1.000.000 đ. Chuyển 300.000 đ sang ví thứ hai với phí 2.000 đ. Mở lịch sử để xem số dư sau hoàn tác rồi xác nhận. | Ví gửi còn 698.000 đ trước hoàn tác. Tổng tài sản giảm đúng 2.000 đ và trở về mức ban đầu sau hoàn tác. Tiền chuyển không tạo thu nhập. |
| 3 · F04 | Tìm `com tr`, chọn loại chi và lưu bộ lọc. Đặt lại rồi áp dụng bộ lọc đã lưu. | Tìm thấy “Cơm trưa”. Chọn sửa nhiều để kiểm tra tổng tiền trước khi thay danh mục. Đặt lại bộ lọc trước bước kế. |
| 4 · F17 | Mở [sao kê cân đối](samples/statement-demo.csv) trên một ví thử trống. Nhập, mở lại cùng file, sau đó hoàn tác đợt gốc. | Ba dòng, thu 500.000 đ, chi 150.000 đ. Ví tăng 350.000 đ. Lần mở lại đánh dấu trùng. Hoàn tác đưa ví về số dư ban đầu. |
| 5 · F17 | Mở [sao kê lệch](samples/statement-unbalanced.csv), chọn danh mục và nhấn xác nhận nhập. Hủy ở hộp thoại thứ hai. | Số dư tính được 1.025.000 đ, file ghi 1.030.000 đ. Chênh lệch −5.000 đ. Hủy không ghi dòng nào. |
| 6 · F03, F26 | Tạo lịch chi “Tiền phòng” 200.000 đ cho ngày mai. Thêm giao dịch cùng ngày, ví, loại, danh mục, số tiền, phương thức và ghi chú. Mở Xu hướng, so sánh hai kỳ rồi xem Dự báo. | Nếu ngày mai còn trong tháng, dự báo chỉ trừ 200.000 đ một lần. Đổi ghi chú để thử hai khoản độc lập. Ngày cuối tháng, kiểm tra kỳ mới sau khi sang tháng. |

Khi đến hạn, ứng dụng gắn dòng đã khớp vào lịch. Nếu dòng này thuộc đợt nhập sao kê, thao tác hoàn tác cả đợt sẽ bị chặn. Xem [quy tắc ghép lịch và giới hạn file](../feature/transaction/README.md).

## Kết quả trên máy phát triển ngày 02/01/2027

Robolectric dùng Android API 33 và SQLite native. Đã qua 11 bài gồm 5 bài dữ liệu giao dịch, 5 bài giao diện Compose và 1 bài khôi phục ví. Hai bài giao diện sổ giao dịch và dự báo chạy ở 320 × 640 dp, nền tối và cỡ chữ 150%. Các bài còn lại kiểm tra vuốt hai chiều, sử dụng lại và xóa từ khóa, sửa ánh xạ trước khi xác nhận sao kê lệch. Các bài này kiểm tra hành vi qua Compose. Việc đánh giá hình ảnh trên điện thoại vẫn cần thực hiện riêng.

### Đối chiếu số dư liên module

| Thao tác trong cơ sở dữ liệu thử | Tổng tài sản | Khả dụng sau khi dành 200.000 đ tiết kiệm |
| --- | ---: | ---: |
| Mở ví, đặt làm mặc định và thêm giao dịch 45.000 đ cho ngày mai | 1.000.000 đ | 800.000 đ |
| Chuyển nội bộ 300.000 đ, phí 2.000 đ | 998.000 đ | 798.000 đ |
| Ghi trả nợ nhóm 75.000 đ vào ví mặc định | 923.000 đ | 723.000 đ |
| Hoàn tác trả nợ nhóm | 998.000 đ | 798.000 đ |
| Hoàn tác chuyển tiền và đối soát còn 950.000 đ | 950.000 đ | 750.000 đ |

Ở mỗi bước, bài kiểm thử đối chiếu tổng các ví với truy vấn số dư của Ngân sách và sổ giao dịch. Hàm dùng cho Trang chủ và tiện ích tính phần khả dụng. Góp thêm 723.001 đ khi chỉ còn 723.000 đ phải bị từ chối. Bài kiểm thử riêng xuất file sao lưu, đổi ví mặc định, hoàn tác và rút tiết kiệm, sau đó khôi phục. Kết quả phải có hai ví 300.000 đ và 690.000 đ, hũ 200.000 đ, phí 2.000 đ và khả dụng 790.000 đ.

### Hiệu năng trên máy phát triển

| Phép đo | Kết quả hai lượt kiểm tra | Phạm vi |
| --- | --- | --- |
| Tìm kiếm 10.000 giao dịch | p50 0,78–1,52 ms, p95 2,33–3,09 ms | 10 lượt làm nóng, 100 lần tìm cùng từ khóa và lọc, 1.000 kết quả mỗi lần. Không gồm tạo chỉ mục và vẽ UI. |
| Nhập CSV 5.000 dòng | 61,50–68,59 ms đọc và xem trước, 451,43–598,08 ms đối chiếu lại và lưu | Mỗi lần chạy nhập vào Room mới trong bộ nhớ. Đã kiểm tra tổng chi 5.000.000 đ, hoàn tác hết và chặn hoàn tác lần hai. |

Đo trên bộ dữ liệu do kiểm thử tự tạo. Thời gian thay đổi theo máy, không dùng số liệu này để kết luận đạt mục tiêu 16 ms trên điện thoại.

```powershell
.\gradlew.bat -PledgerHost :feature:transaction:testDebugUnitTest --tests '*Ledger*HostTest' :feature:security:testDebugUnitTest --tests '*WalletLedgerHostTest' --max-workers=2
```

Tìm `LEDGER_SEARCH` và `LEDGER_IMPORT` trong đầu ra. Tùy chọn `-PledgerHost` thêm Robolectric và tài nguyên Android riêng cho lần chạy đó. Lần đầu cần có sẵn thư viện hoặc kết nối mạng để tải.

## Việc cần xác minh trên thiết bị

1. Chạy bộ kiểm thử thiết bị trên máy thử. Ghi lại kiểu máy, phiên bản Android và p50/p95 từ Logcat với thẻ `LedgerSearch`. Kiểm tra mục tiêu dưới 16 ms cho truy vấn đã làm nóng.
2. Dùng hai file CSV do lệnh dưới tạo trong `feature/transaction/build/samples/`. Nhập theo thứ tự vào ví thử mới có 500.000.000 đ. Mỗi file có 5.000 khoản chi, mỗi khoản 45.000 đ. Ví còn 50.000.000 đ sau hai đợt. Tìm `com tr` trong ví này phải trả về 1.000 dòng. Thử chuyển trang cuối, mở lại file và hoàn tác. Đo riêng thời gian xem trước và lưu.
3. Kiểm tra thông báo khi cho phép và từ chối quyền, tác vụ định kỳ qua ngày khi ứng dụng đóng, mở lại sau khởi động máy và khôi phục bản sao lưu. Xác nhận không phát sinh dòng thứ hai sau khi lịch đã khớp.
4. Thử giao diện sáng, tối, xoay màn hình, TalkBack, cỡ chữ lớn và số tiền dài. Đối chiếu số dư sau chuyển, phí, hoàn tác và lưu trữ ví.

```powershell
.\gradlew.bat :core:connectedDebugAndroidTest :feature:transaction:connectedDebugAndroidTest
node scripts/generate-ledger-samples.mjs
```

## Phạm vi sao kê

Đã thử 10 bố cục CSV giả lập với dấu phân cách, thứ tự cột, cách ghi ngày, cách ghi nợ và có khác nhau. Mỗi bố cục kiểm tra chiều thu chi, giá trị, ghi chú và trùng lặp khi nhập lại. Bài XLSX có cột ghi có trước ghi nợ, giá trị trống, ngày Excel và số dư đầu cuối kỳ. Đã thử nhãn giả lập của Vietcombank, MB Bank, Techcombank, BIDV, VietinBank, ACB, TPBank, VPBank, Agribank và Sacombank. **Chưa xác minh mẫu xuất thực tế của ngân hàng nào.** Khi có mẫu đã ẩn thông tin cá nhân, ghi lại ngân hàng, kênh xuất, phiên bản mẫu, loại file, cách ghi ngày và số tiền, tổng thu, tổng chi, số dư và kết quả nhập lại. So sánh từng chỉ tiêu trước khi công bố hỗ trợ. Giữ dữ liệu khách hàng ngoài repo.
