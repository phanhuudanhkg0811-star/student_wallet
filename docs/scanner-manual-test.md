# Kiểm thử Scanner 2.1 trên Android

Thử theo thứ tự bên dưới trên ví mẫu. Mục 2 tạo hóa đơn, mục 4 tạo biên lai và dùng cả hai để thử thư viện. QR chỉ phục vụ ghi sổ và minh họa yêu cầu thu nợ.

## 1. Mở bản thử

1. Mở thư mục gốc `student_wallet` trong Android Studio và chờ Gradle đồng bộ xong.
2. Chọn cấu hình **app** và thiết bị **Medium_Phone** đang hiển thị trong Device Manager. Nhấn **Run ▶** hoặc **Shift + F10** để cài bản mới.
3. Qua màn chào nếu có. Giữ kết nối mạng lần đầu để Google Play tải bộ nhận diện chữ và mã vạch. Nếu máy thông báo đang tải, chờ rồi bấm **Thử lại**.
4. Mở **Ví**. Ghi lại số giao dịch hiện tại để đối chiếu sau khi lưu. Chỉ tạo và xóa dữ liệu trên máy thử.
5. Giải nén bộ ảnh demo, kéo các PNG vào máy ảo. Tìm trong **Downloads** hoặc ảnh gần đây. Nếu máy đã có album **StudentWalletDemo**, dùng các tệp tương ứng trong album.

| Tệp mẫu | Mục đích |
|---|---|
| 01-Ca-phe-Moc.png | Hóa đơn Cà phê Mộc, tổng 68.000 đ |
| 02-Bien-lai.png | Ảnh biên lai minh họa 120.000 đ |
| 03-VietQR.png | Đọc thông tin VietQR mẫu 68.000 đ |
| 04-MoMo.png | Đọc thông tin MoMo mẫu 45.000 đ |
| 05-QR-khong-hop-le.png | Mã chứa văn bản, không phải mã thanh toán |
| 06-Hai-ma-QR.png | Hai người nhận để thử bước chọn mã |

Các mã chỉ phục vụ kiểm thử trong Student Wallet. Không dùng ứng dụng ngân hàng để chuyển tiền. Khi trình chiếu, dùng dữ liệu mẫu vì bản thân QR chứa thông tin tài khoản.

## 2. Thử nhanh luồng chính trong hai phút

1. Từ **Ví**, bấm **Quét hóa đơn**. Quan sát minh họa chạy một lần và kiểm tra số ảnh đã lưu trên hàng **Thư viện hóa đơn**.
2. Bấm **Chụp hóa đơn**. Cho phép dùng camera khi ứng dụng đang mở. Giữ **Tự chụp** bật trong 5 giây khi chưa đưa giấy vào. Kiểm tra máy không chụp phòng. Thanh Ví chỉ hiện ở trung tâm Scanner.
3. Bấm **Thư viện** bên trái nút chụp, chọn ảnh **01**. Camera ảo có thể hiện căn phòng hoặc nền tối. Ảnh chọn từ thư viện vẫn được nhận diện thật.
4. Chờ dòng **Đã đọc từ ảnh**. Kiểm tra cửa hàng CA PHE MOC, tổng **68.000 đ** và danh mục **Ăn uống**. Nếu danh mục này chưa có trong ví, chọn thủ công một danh mục chi.
5. Bấm **68.000 đ** hoặc **Soi dòng tổng**. Khung xanh phải bám dòng TONG TIEN 68.000, không bám giá cà phê 39.000 hay bánh mì 29.000. Chạm hai lần để thay đổi độ phóng, kéo ảnh rồi bấm **×** để đóng.
6. Bấm **Sửa** cạnh số tiền. Xóa số cũ, nhập `70000`, nhấn **Xong** trên bàn phím. Số ghi sổ phải là **70.000 đ**. Dòng **Soi dòng tổng · 68.000 đ** vẫn mở đúng tổng in trên ảnh.
7. Mở **Kết quả đọc từ ảnh** và đối chiếu với bản gốc. Đổi ghi chú thành **Cà phê Mộc** để dùng cho bài tìm kiếm.
8. Bấm **Lưu giao dịch**. Kiểm tra đã quay về màn mở camera, có dấu tích và **Đã ghi vào sổ** kèm số **70.000 đ**. Bấm ngay **Xem ảnh** trước khi thông báo thu lại. Ảnh phải còn nguyên tổng 68.000 đ.
9. Đóng ảnh. Vào **Thư viện hóa đơn** và kiểm tra số ảnh tăng đúng một. Về **Giao dịch**, tìm ngày trên bản nháp và kiểm tra chỉ có một khoản chi 70.000 đ với ghi chú vừa sửa.

## 3. Camera và các tình huống dễ sai

| Thử lần lượt | Kết quả cần thấy |
|---|---|
| Mở lại camera, tắt tự chụp, chạm để lấy nét và bấm nút chụp | Chỉ một bản nháp được mở |
| Trên điện thoại thật, bật tự chụp, đưa giấy từ mờ đến rõ và giữ yên | Khung đổi trạng thái, vòng tiến trình chạy theo độ nét và chỉ chụp một lần |
| Di chuyển giấy trước khi vòng hoàn tất | Tiến trình dừng hoặc đặt lại khi ảnh mất nét |
| Quay lại từ màn đối chiếu khi giấy vẫn còn trong khung | Máy không chụp lặp ngay. Dùng nút bật lại tự động chụp khi sẵn sàng |
| Thử đèn pin và flash trên máy có đèn | Điều khiển hoạt động khi camera sẵn sàng và đèn tắt sau khi thoát |
| Trong cài đặt Android, tắt quyền camera của Student Wallet, mở lại phần chụp | Có hướng cấp quyền và vẫn chọn được ảnh từ bộ nhớ. Khôi phục quyền sau khi thử |
| Chọn ảnh mờ hoặc ảnh không có số, thử nhập tay rồi bấm quay lại | Có thể sửa tay. Chọn **Tiếp tục sửa** giữ dữ liệu, **Bỏ bản nháp** thoát và không thêm giao dịch |
| Chọn hóa đơn xoay 90°, ảnh lật gương, hóa đơn có VAT, giảm giá hoặc tiền thừa | Kiểm tra cả giá trị lẫn vị trí khung. Nếu thiếu tọa độ, ứng dụng chỉ mở ảnh |
| Dùng ảnh chỉ có giá món và thiếu dòng tổng | Có cảnh báo số tiền gợi ý. Chọn **Soi số gợi ý**, kiểm tra và sửa số trước khi lưu |
| Chuyển ứng dụng khi vòng đang chạy rồi quay lại | Máy đo lại từ đầu, không chụp theo tiến trình cũ |
| Sửa ghi chú và số tiền ngay khi đang đọc | Kết quả nhận diện đến sau không ghi đè trường đã sửa |
| Xóa số tiền, nhập 0 hoặc vượt 999.000.000 đ rồi thử lưu | Có lỗi tại số tiền, không ghi giao dịch |
| Bấm lưu nhanh hai lần với dữ liệu hợp lệ | Chỉ thêm một giao dịch và một ảnh |

## 4. Kiểm tra QR, thư viện và thu nợ

### F16 · VietQR và MoMo

1. Từ **Ví → Quét QR**, bấm **Chọn ảnh mã QR từ thư viện** và chọn ảnh **03**. Kiểm tra số tiền 68.000 đ và nguồn VietQR.
2. Chọn **Ăn uống**, sửa ghi chú và lưu. Kiểm tra chỉ ghi sổ trong ứng dụng. Kiểm tra **Xong** trở về màn đã mở QR. Mở lại QR, lưu một khoản mẫu khác rồi bấm **Quét tiếp** để về camera.
3. Chọn ảnh **04**. Kiểm tra nguồn MoMo và số 45.000 đ. Thử sửa số tiền rồi quay lại, chọn giữ bản nháp.
4. Chọn **Quét mã khác**, bỏ bản nháp thử nghiệm và chọn ảnh **05**. Máy phải báo mã không hỗ trợ, không thêm giao dịch.
5. Nếu có mã thử không kèm số tiền, kiểm tra biểu mẫu yêu cầu nhập số trước khi lưu.
6. Chọn ảnh **06**, kiểm tra có hai lựa chọn. Chọn đúng tên nhận 68.000 đ. Tài khoản mặc định chỉ thấy đuôi 0000. Chạm biểu tượng mắt, kiểm tra số tự ẩn sau 10 giây hoặc khi chuyển ứng dụng. Sao chép và kiểm tra giá trị đầy đủ bằng dữ liệu mẫu.
7. Với mã EMVCo có ngoại tệ, thiếu loại tiền hoặc số tiền lẻ, kiểm tra có cảnh báo và ô số tiền trống. Không tự quy đổi.
8. Nếu có thêm ảnh VietQR ghi `30,000` ở trường số tiền (mã tiền tệ VND), kiểm tra bản nháp tự điền 30.000 đ và không báo lỗi. Với `30,50` hoặc `3,00,000`, ô số tiền phải để trống và có cảnh báo.

**Quét một lần rồi trả bằng ứng dụng ngân hàng (điện thoại thật):**

1. Trước khi mở ngân hàng thật, tắt **Gỡ lỗi USB** trong Tùy chọn nhà phát triển. Ngân hàng từ chối chạy khi tùy chọn này bật.
2. Từ **Ví → Quét QR**, quét mã VietQR hoặc QR nhận tiền của MoMo, ZaloPay có tài khoản ngân hàng đi kèm, chọn danh mục, nhập số tiền nếu mã chưa có, rồi bấm **Thanh toán qua ngân hàng**.
3. Chọn ngân hàng hoặc ví. Mục **Có trên máy này** chỉ liệt kê ứng dụng đã cài, còn lại nằm trong **Xem tất cả ngân hàng và ví**. App nhớ lựa chọn cho lần sau. Vuốt danh sách, bảng phải đứng yên.
   - **Điền sẵn** (MB, VietinBank, ACB, BIDV, OCB): đi qua trang VietQR.io. Nếu vào ngân hàng không thấy điền sẵn, quay lại bấm **Không thấy điền sẵn? Dùng ảnh QR**.
   - **Quét ảnh QR** (các ngân hàng khác, MoMo, Zalopay, ShopeePay, Viettel Money, VNPT Money): app lưu một ảnh vào **Ảnh → Student Wallet** rồi mở thẳng ứng dụng, không qua trang web. Trong đó, vào quét QR, chọn ảnh mới nhất và kiểm tra số tiền. App chỉ giữ một ảnh. Từ Android 9 trở xuống, app chỉ sao chép số tài khoản.
   - Mã không có tài khoản ngân hàng, như VNPAY-QR, QR chuyển tới thẻ và mã MoMo kiểu cũ, được chuyển nguyên bản dưới dạng ảnh. Mã MoMo kiểu cũ chỉ mở được bằng MoMo.
   - Danh mục được gợi ý từ lần trả trước có cùng ghi chú hoặc từ tên quán. Kiểm tra lại trước khi trả.
4. Mã không có nội dung thì **Thêm mã đối chiếu** bật sẵn, vì VietQR.io chỉ điền được khi có nội dung chuyển. Tắt công tắc này thì ngân hàng chỉ được mở, không điền sẵn.
5. Bấm **Mở …**. Với ngân hàng điền sẵn, trang VietQR.io hiện trong trình duyệt, có thể kèm quảng cáo, rồi chuyển sang ngân hàng. Kiểm tra tên người nhận, số tài khoản và số tiền. **Hủy tại đây nếu chỉ thử.**
6. Quay lại Student Wallet. App hỏi **Bạn đã trả … chưa?** và Ví chưa đổi. Nếu đã hủy, bấm **Chưa trả**. Nếu đã trả, bấm **Đã trả, ghi vào Ví**. Nếu Ví đã có khoản bằng số tiền trong khoảng 30 phút, app hỏi lại trước khi ghi. Nếu đã bật đọc thông báo của ngân hàng đó, app có thể nhận ra tiền ra và hiện **Ghi khoản chi này**.
7. **Đổi cách trả:** trên màn chờ, bấm **Đổi cách trả** rồi chọn ngân hàng, ví khác hoặc **Tiền mặt**. App hỏi bạn chưa chuyển ở ứng dụng trước, để tránh trả hai lần. Mã SX giữ nguyên và Ví chỉ ghi một khoản. Nếu đã phát hiện tiền ra thì không đổi được nữa.
8. Chọn một ngân hàng chưa cài. App báo **Chưa cài** và chỉ hiện thông tin để tự nhập.
9. Bật **Tự ghi vào Ví** và thử đối chiếu với thông báo thử nghiệm đúng ngân hàng, đúng số tiền nhưng thiếu mã SX, có mã đơn hàng trùng số tài khoản người nhận. Kiểm tra cả khi app chạy nền và sau khi bấm **Kiểm tra lại**. Ví phải chờ bạn xác nhận. Bấm **Ghi khoản chi này** rồi mở lại Ví, kiểm tra chỉ có một khoản chi.

**Ngân hàng giả lập (chỉ bản debug, không có tiền thật):**

1. Quét mã VietQR như trên và chọn **Ngân hàng giả lập** ở cuối danh sách. Màn giả lập có sẵn các tình huống: SePay báo tiền ra, chỉ có thông báo, sai số tiền, hai giao dịch, mất mạng và hủy. Kết nối SePay cho F22 không ảnh hưởng tới lựa chọn này.
2. Ví chỉ thêm một khoản chi sau khi bạn bấm **Ghi khoản chi này**. Mở lại ứng dụng không được thêm khoản nào.
3. Với hai giao dịch cùng mã, app phải báo **Cần bạn kiểm tra** và không ghi. Với tình huống mất mạng, khoản chờ vẫn còn.
4. Để thử máy chủ thật trên máy tính, ghép nối ở **Thu tiền bằng QR → ⋮ → Kết nối SePay** với tài khoản MB Bank, chọn MB Bank rồi bấm **Tự nhập, không dùng VietQR.io**. Gửi webhook tiền ra mẫu có đúng mã SX rồi bấm **Kiểm tra lại**.

### F22 · Thu tiền bằng QR

Xem thêm [hướng dẫn thiết lập, kiểm tra thông báo và kiểm soát chi phí](f22-setup.md). Không chuyển tiền đến tài khoản mẫu.

1. Từ trung tâm Scanner, chọn **Thu tiền bằng QR → Thêm tài khoản**. Thử **Quét QR của tôi** hoặc **Chọn ảnh QR** với mã nhận tiền của bạn: ngân hàng và số tài khoản phải tự điền, mã không ghi tên thì chỉ cần gõ tên. Quét mã MoMo kiểu cũ hoặc mã website, app phải báo mã không có tài khoản. Với ví thử, chọn **Nhập tay**, Vietcombank, `DEMO0000`, `TAI KHOAN MAU`.
2. **Chia một bill:** bấm **Tạo khoản thu**, thu tiền gì **Lẩu tối**, tổng `500000`. Gõ `Huy, An` rồi bấm **Thêm**, cả hai phải hiện ngay dưới ô nhập. Thêm tiếp `Bình` và `Chi`. Mỗi người 100.000 đ, phần mình 100.000 đ. Gõ dở một tên rồi bấm **Tạo mã**: app chỉ thêm tên vào danh sách để xem lại, chưa tạo mã.
3. **Sửa tiền riêng:** đổi An thành 50.000 đ. Bill gốc và những người khác phải giữ nguyên. Tích **Đã đưa tiền mặt, ghi 50.000 đ vào Ví**, mục **Thu bằng mã QR** phải là 350.000 đ. Chọn **Nhập từng người** để mỗi người một số tiền khác nhau mà không cần mức chung. Tạo xong, thử **Hoàn tác**: form trở lại và khoản tiền mặt trong Ví biến mất.
4. **Gửi mã:** ở **Gửi cho từng người**, bấm **Gửi mã** của An. Kiểm tra thẻ có số tiền, lý do, tài khoản và mã SW. Sửa thử lời nhắn. Zalo và Messenger chỉ hiện khi đã cài. Lời nhắn được in sẵn trên ảnh, nên ứng dụng chỉ nhận ảnh như Messenger vẫn có đủ. Bấm một ứng dụng, chọn người nhận trong ứng dụng đó. Muốn gửi thêm chữ thì dán vào, vì app đã sao chép sẵn. **Khác** mở bảng chia sẻ của Android. **Tin nhắn** chỉ gửi chữ.
5. Quay lại app. An phải hiện **Đã mở Zalo hôm nay**, không phải đã gửi, vì app không biết bạn có bấm gửi hay không.
6. Bấm **Lưu ảnh QR**, dùng F16 đọc lại ảnh trong **Ảnh → Student Wallet**. Số tiền và nội dung phải trùng. **Cho quét tại chỗ** mở mã lớn.
7. **Nhắc:** với khoản đã gửi hoặc từ hôm trước, bấm **Nhắc**, đổi giọng **Nhẹ nhàng**, **Vui vui**, **Ngắn gọn**. Khoản để qua ngày phải ghi số ngày đã chờ.
8. **Đã nhận:** bấm dấu tích cạnh An. App hỏi lại trước khi ghi, có ô **Không hỏi lại lần sau**. Xác nhận xong, Ví có đúng một khoản **Thu hồi nợ** và các dòng không đổi chỗ. Bấm **Hoàn tác**, mọi thứ về như cũ. Bật lại câu hỏi ở **⋮ → Hỏi lại trước khi ghi đã nhận**.
9. **Sửa và xóa:** mở một khoản, bấm biểu tượng bút, bớt số tiền. Mã mới phải mang số mới và danh sách ghi **Đã sửa, gửi lại mã** nếu đã gửi trước đó. Xóa một người thì có **Hoàn tác**. Menu **⋮** của đợt có **Thêm người vào đợt này**, **Thu lại đợt này** và **Xóa cả đợt**. Khoản có ảnh biên lai thì app hỏi trước và không hoàn tác được.
10. **Thu lại:** với đợt trong **Đã xong**, bấm **Thu lại đợt này**. Người và số tiền giữ như lần trước. Sửa một người, app phải ghi số lần trước.
11. Mở chi tiết một khoản, menu **⋮** có **Đã nhận, không ghi vào Ví**, sao chép thông tin, biên lai và xóa. Sau khi nhận, sửa giao dịch trong Ví rồi kiểm tra F22 chặn hoàn tác để tránh xóa nhầm.
12. Khi SePay hoặc thông báo ngân hàng lệch số tiền, danh sách hiện **Kiểm tra** thay cho dấu tích. App mở chi tiết và bắt xác nhận riêng.
13. **Mã của tôi:** mở là có mã không kèm số tiền. Chọn **50k**, bấm **Đã nhận, ghi vào Ví**, kiểm tra Ví tăng 50.000 đ. Hoàn tác phải xóa cả khoản này.
14. **Tự ghi:** bật theo mục 2 của [f22-setup.md](f22-setup.md), kể cả **Tự ghi vào Ví**. Nhận một khoản nhỏ có mã SW khi app đang chạy nền. Phải có thông báo **Đã ghi thu** và đúng một khoản trong Ví. Với F16, trả một khoản có mã SX và kiểm tra **Đã ghi chi**. Chuyển thiếu tiền thì app phải hiện **Nhận thiếu** và không tự ghi.
15. Nhập số tiền 13 chữ số, app phải báo lỗi. Bấm quay lại rồi **Tiếp tục sửa**, dữ liệu còn nguyên.

### F18 · Ảnh và biên lai

1. Mở **Thư viện hóa đơn**. Kiểm tra khoản chi −70.000 đ và biên lai đã nhận +120.000 đ nằm cùng hàng thông tin.
2. Thử lần lượt **Tất cả**, **Hóa đơn**, **Biên lai**. Nhập `ca phe` trong tìm kiếm và so với ghi chú ở mục 2. Nhập chuỗi không có kết quả và chọn **Xem tất cả ảnh**.
3. Mở ảnh, chụm hai ngón hoặc dùng Ctrl và chuột trên máy ảo để phóng to. Xoay ảnh, thu nhỏ rồi vuốt sang ảnh khác. Quay về và kiểm tra vị trí cuộn.
4. Nhấn giữ một ảnh, chọn thêm ảnh khác và kiểm tra số lượng. Mở chia sẻ rồi quay lại trước khi chọn người nhận.
5. Chọn xóa, đọc số giao dịch và yêu cầu trả nợ bị ảnh hưởng, bấm **Hủy**. Cả hai ảnh phải còn nguyên.
6. Chuyển lưới sang danh sách rồi trở lại. Kiểm tra đầu mỗi tháng có số ảnh. Thêm một ảnh có ngày ở tháng trước để thử nhóm tháng. Gõ nhanh, xóa liên tiếp từ khóa và đổi bộ lọc khi bàn phím đang mở.
7. Chỉ trên ví thử, chọn hai ảnh vừa tạo và xác nhận xóa. Trở về **Giao dịch** và **Thu tiền bằng QR**, kiểm tra giao dịch lẫn yêu cầu còn nguyên và đã gỡ ảnh. Đóng hẳn ứng dụng rồi mở lại để xác minh lần nữa.

## 5. Màn hình nhỏ và kiểm tra cuối

1. Vào cài đặt hiển thị Android, bật giao diện tối, tăng chữ khoảng 130% rồi thử lại mục 2. Kiểm tra nút lưu, số tiền, nhãn và bàn phím không che nhau.
2. Bật giảm chuyển động trong cài đặt trợ năng. Các thao tác vẫn phải hoàn tất khi tắt animation.
3. Mở một bản nháp, chuyển ra màn hình chính Android rồi vào lại. Kiểm tra nội dung đã nhập. Sau khi bộ nhận diện tải xong, thử lại một ảnh khi tắt mạng.
4. Trả cỡ chữ, giao diện và mạng về thiết lập ban đầu. Khi báo lỗi, ghi rõ thiết bị, tên tệp mẫu, bước vừa làm, kết quả thực tế và ảnh màn hình đã che dữ liệu cá nhân.
