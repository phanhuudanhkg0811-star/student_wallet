# F22 · Thu tiền bằng QR trên Android

**M1 và M2 dùng được ngay khi chưa đăng ký dịch vụ.** Mọi bước thử dưới đây đều có thể thực hiện mà không chuyển tiền. Kiểm tra qua SePay (mục 6) là tùy chọn, chỉ có trong bản debug và mặc định tắt. App không đếm hạn mức 50 giao dịch và không tự xác nhận.

## 1. Thử trên ví mẫu

1. Vào Scanner → **Thu tiền bằng QR** → **Thêm tài khoản**. Có thể quét hoặc chọn ảnh mã QR nhận tiền của ngân hàng để khỏi gõ số tài khoản. Chỉ trên ví thử, chọn **Nhập tay**, Vietcombank, nhập DEMO0000 và TAI KHOAN MAU. Không chuyển tiền tới mã mẫu.
2. Chọn **Tạo khoản thu → Nhập từng người**, mức chung `100000`, thu tiền gì “Chia tiền ăn tối”, gõ An rồi bấm **Thêm**. Bấm **Tạo mã QR**. Muốn chia một hóa đơn cho nhiều người thì giữ **Chia một bill**. Mỗi người có một mã riêng và sửa được số tiền riêng.
3. Kiểm tra số tiền, tên chủ tài khoản và nội dung bắt đầu bằng SW cùng tám ký tự. Nội dung QR tối đa 25 ký tự, còn ghi chú gốc được giữ trong Ví. Yêu cầu cũ vẫn dùng mã QR cũ và xác nhận thủ công.
4. Chạm thẻ QR để phóng to. Bấm **Lưu ảnh QR**, dùng F16 đọc lại ảnh, kiểm tra số tiền cùng mã rồi thoát. Khi gửi, chỉ gửi cho người cần trả vì ảnh và lời nhắn có số tài khoản đầy đủ.
5. Trên ví thử, bấm **Đã nhận, ghi vào Ví**, đồng ý ở câu hỏi và kiểm tra chỉ có một khoản thu. Bấm **Hoàn tác**. Với khoản không muốn ghi sổ, mở menu **⋮** và chọn **Đã nhận, không ghi vào Ví**.
6. Với tiền thật, chỉ xác nhận sau khi kiểm tra lịch sử tài khoản nhận trong ứng dụng ngân hàng. Hình chụp, thông báo và QR không chứng minh tiền đã vào.

## 2. Bật đối chiếu trên điện thoại nhận tiền (tùy chọn)

1. Bật thông báo biến động số dư trong ứng dụng ngân hàng nếu đã có dịch vụ miễn phí. Không đăng ký SMS hoặc gói ngân hàng tính phí để thử tính năng này.
2. Trong **Thu tiền bằng QR**, mở menu **⋮ → Tự nhận ra tiền vào, tiền ra**. Màn chờ trả tiền của F16 cũng có lối vào này. Bấm **Mở cài đặt**, đọc cảnh báo của Android rồi cấp quyền cho Student Wallet. Đây là quyền rộng của hệ điều hành. Có thể thu hồi tại cùng màn hình.
3. Bật đúng ngân hàng bạn dùng. Màn này chỉ liệt kê ngân hàng và ví có trên máy, nguồn khác vẫn chọn được ở **Ngân sách → Nhận diện**. Nếu thấy **Máy chưa đưa thông báo cho Ví**, đợi vài giây vì app đang nối lại. Máy vivo, iQOO, OPPO và Xiaomi hay dừng app chạy nền, nên bật thêm **Tự khởi động** và cho dùng pin ở chế độ nền.
4. Khi có giao dịch tiền vào, giữ nguyên mã SW ở lời nhắn. Chỉ gợi ý nếu nguồn được chọn, có hướng tiền vào rõ ràng, có một mã hoàn chỉnh và thời điểm đăng thông báo từ lúc tạo yêu cầu. App không xác minh chủ tài khoản bằng thông báo.
5. Mở lại **Thu tiền bằng QR** và xử lý theo bảng. Không tạo thêm khoản thu riêng trong Ngân sách cho cùng giao dịch.
6. **Tự ghi vào Ví** mặc định tắt. Trên Android 13+, khi bật mới bạn cần cho phép thông báo (và thông báo ứng dụng, kênh **Tự ghi vào Ví** không bị chặn); nếu bị từ chối hoặc chặn, tùy chọn vẫn tắt. App chỉ tự ghi nếu số tiền, ứng dụng ngân hàng và mã SW hoặc SX đều khớp. Ghi xong, app gửi thông báo nếu quyền thông báo và kênh này vẫn đang bật. Nếu bạn tắt thông báo sau khi đã bật **Tự ghi vào Ví**, giao dịch khớp vẫn có thể tự ghi mà không hiện thông báo cho tới khi bạn tắt tùy chọn hoặc bật lại thông báo. Với F16, nếu thông báo ngân hàng thiếu mã SX, bạn phải xác nhận trước khi ghi chi, kể cả khi nội dung có số tài khoản người nhận. Muốn bỏ khoản thu đã tự ghi, bấm lại dấu tích trong F22. Khoản chi thì xóa ở mục Giao dịch.
7. Mỗi lần mở, app kiểm tra kết nối và đọc bù các tin còn trên thanh thông báo. Tin đã xóa thì không đọc lại được.

| Trạng thái | Thao tác |
|---|---|
| Chờ nhận | Kiểm tra lịch sử ngân hàng. Có thể thiếu quyền, sai nguồn, sai mã, thiếu nội dung hoặc định dạng chưa hỗ trợ. |
| Khớp thông báo | Đối chiếu tài khoản và số tiền, kiểm tra **Ghi vào Ví**, xác nhận. |
| Nhận thiếu / Nhận dư | Kiểm tra chênh lệch. Giữ chờ nếu chưa nhận đủ. Xác nhận thủ công chỉ ghi số tiền yêu cầu. |
| Cần kiểm tra | Có nhiều thông báo cùng mã. Tự kiểm tra từng giao dịch, không cộng tự động. |
| Đã nhận | Xem giao dịch nếu đã ghi vào Ví, thêm biên lai hoặc hoàn tác nếu giao dịch liên kết chưa bị sửa. |

Hộp thư giữ tối đa 50 thông báo chờ trên máy. Đây là giới hạn lưu cục bộ, độc lập với hạn mức tháng của SePay. Bộ đọc hiện chỉ nhận số tiền VND nguyên trong phạm vi của Ngân sách, có thể bỏ qua tin ẩn nội dung, OTP, tin mơ hồ hoặc mẫu ngân hàng chưa hỗ trợ. Mã QR không chứa mã SW hoặc giao dịch không có thông báo phù hợp vẫn dùng được theo cách thủ công.

## 3. Đăng ký SePay và chặn phí trước khi kết nối ngân hàng

1. Vào [trang đăng ký SePay](https://my.sepay.vn/register) trên trình duyệt. Nhập họ tên, số điện thoại, email, mật khẩu riêng và chọn đúng loại tài khoản. Đọc điều khoản rồi tạo tài khoản.
2. Tự nhập OTP từ Zalo hoặc SMS trên trang chính thức. Không gửi OTP, mật khẩu, khóa hay ảnh thông tin ngân hàng vào chat.
3. Vào [chọn gói](https://my.sepay.vn/company/plans). Chỉ chọn **FREE · 0 đ/tháng · 50 giao dịch/tháng**. Nếu không có gói này, có yêu cầu thanh toán, chuyển khoản hoặc dùng thử tự gia hạn, dừng lại. Kiểm tra lại ở Công ty → Gói dịch vụ. Xem [bảng giá](https://sepay.vn/bang-gia.html) và [hướng dẫn đăng ký](https://docs.sepay.vn/dang-ky-sepay.html).
4. **Trước khi thêm ngân hàng**, mở **Số dư** trên thanh trên cùng hoặc **Cấu hình Công ty → Hóa đơn → Số dư**. Tắt **Cho phép vượt gói**. Tùy chọn này mặc định bật theo [hướng dẫn quản lý số dư](https://docs.sepay.vn/so-du-tra-truoc.html). Nếu không thấy hoặc không tắt được, dừng và hỏi hỗ trợ SePay. Không dựa vào việc số dư bằng 0 để chặn phí.
5. Ở phần thanh toán tự động, giữ cả **Gia hạn gói** và **Phí vượt giao dịch** ở trạng thái tắt. Không nạp tiền hoặc mua thêm dịch vụ. Tải lại trang, kiểm tra cả ba công tắc vẫn tắt và gói vẫn là FREE.
6. **Dừng ở đây cho M1 và M2.** Chưa thêm tài khoản ngân hàng, chưa tạo webhook. Ở mốc sau cần xác minh ngân hàng, hình thức kết nối và biểu phí ngân hàng trước khi liên kết. Xem [điều kiện từng gói](https://docs.sepay.vn/goi-dich-vu.html).

Hạn mức tính các giao dịch tiền vào mà SePay ghi nhận, gồm cả khoản ngoài F22. Khi hết hạn mức và đã tắt vượt gói, ngân hàng vẫn nhận tiền, nhưng SePay ngừng ghi nhận và ngừng gửi webhook cho phần vượt, không tự bù các giao dịch bị bỏ qua. Đối chiếu trên máy vẫn có thể hoạt động nếu ngân hàng gửi thông báo phù hợp. Khi không có thông báo, tự kiểm tra lịch sử ngân hàng.

## 4. Đăng ký Cloudflare Free

1. Mở [Cloudflare Sign Up](https://dash.cloudflare.com/sign-up), nhập email và mật khẩu riêng, tạo tài khoản rồi xác minh email theo [hướng dẫn Cloudflare](https://developers.cloudflare.com/fundamentals/account/create-account/). Nên bật xác thực hai bước và cất mã dự phòng ở nơi riêng.
2. Trong Dashboard, mở **Workers & Pages**. Kiểm tra tài khoản dùng **Workers Free** ở phần gói hoặc Billing. Nếu thấy nút nâng cấp, bỏ qua. Không thêm thẻ, mua domain, kích hoạt Workers Paid hay đăng ký dịch vụ có thanh toán.
3. Cách tạo Worker và D1 nằm trong [README của máy chủ](../backend/f22/README.md). Xem [hạn mức Workers](https://developers.cloudflare.com/workers/platform/limits/) và [D1 Free](https://developers.cloudflare.com/d1/platform/pricing/). Nếu chạm hạn mức, giữ gói Free và dùng luồng trên máy.
4. Nếu màn hình hoặc giá khác hướng dẫn, không xác nhận trả phí. Giữ nguyên bản chạy cục bộ. Chi phí dịch vụ ngân hàng, dữ liệu di động và phí tài khoản Google Play do từng bên quy định riêng.

## 5. Kiểm thử không cần tiền thật

Bộ kiểm thử BankNotificationParserTest và BankInboxQrTest dùng nguồn giả cho các trường hợp tin trùng, tiền ra, thiếu mã, OTP và tắt nguồn. DebtReviewTest kiểm tra mã, số tiền và dữ liệu cũ. DebtWalletTest chạy trên Android với Room tạm, kiểm tra hoàn tác, ghi trùng, lỗi lưu và ảnh QR. Cần điện thoại có ứng dụng ngân hàng thật để xác minh nội dung thông báo, quyền nền và độ trễ của từng ngân hàng.

## 6. Kiểm tra qua SePay (tùy chọn, bản debug)

Cần máy chủ F22 đang chạy. Tài khoản nhận trong app phải trùng ngân hàng và số tài khoản cấu hình trên máy chủ.

1. Vào **Thu tiền bằng QR → ⋮ → Kết nối SePay**. Nhập địa chỉ máy chủ và mã kết nối (`CLIENT_TOKEN`), bấm **Kết nối**. Máy chủ trên máy tính dùng `http://10.0.2.2:8787` từ máy ảo. Mọi địa chỉ khác phải là HTTPS.
2. Tạo hoặc mở một khoản chờ nhận. App hỏi máy chủ ngay, rồi sau 5, 10, 20, 40 và 60 giây. App dừng khi có kết quả, khi đóng màn hình, khi vào nền hoặc sau ba phút. Bấm **Kiểm tra lại** để hỏi tiếp.
3. Khi có kết quả, đối chiếu tại ngân hàng rồi mới xác nhận. App hỏi lại máy chủ ngay trước khi ghi. Nếu kết quả đã đổi, app không ghi và yêu cầu xem lại.

| App hiển thị | Ý nghĩa |
|---|---|
| SePay đã báo nhận | Đúng mã, đúng tiền, một giao dịch. Vẫn cần bạn xác nhận. |
| Nhận thiếu / Nhận dư | Có một giao dịch nhưng khác số tiền. |
| Cần kiểm tra | Nhiều giao dịch cùng mã, ngoài thời hạn, hoặc SePay và thông báo khác nhau. |
| SePay chưa báo tiền vào | Có thể chưa trả, trễ, sai nội dung, hết hạn mức hoặc giao dịch đến trước khi app đăng ký mã. |
| Chưa kết nối được máy chủ | Vẫn dùng được đối chiếu thông báo và xác nhận tay. |

App chỉ gửi mã yêu cầu, mã SW, số tiền và tài khoản nhận. Mã kết nối lưu riêng trên máy và không vào bản sao lưu Android. Khoản trả qua ngân hàng của F16 dùng chung kết nối này và chỉ gửi mã yêu cầu, mã SX, số tiền cùng ngân hàng trả. Bấm **Ngắt kết nối** để xóa. Bản release không có tính năng này vì một mã dùng chung không an toàn cho nhiều người.

## 7. Demo và chuẩn bị phát hành

**Khi chiếu lên màn hình lớn:** mở khoản chờ nhận, chạm vào QR để phóng to. Thử quét từ vị trí người xem trước buổi demo. Dùng tài khoản mẫu và nhắc mọi người không chuyển tiền.

**Trước khi phát hành công khai:**

- [ ] Bản release không có mục **Kết nối SePay**.
- [ ] `network_security_config.xml` của `:app` không còn cho phép HTTP tới mọi địa chỉ ở bản release. Riêng F22 luôn đòi HTTPS, trừ máy chủ chạy trên máy tính.
- [ ] [Chính sách quyền riêng tư](privacy-policy.html) khớp với tính năng thật, kể cả Gemini, Firebase và sao lưu Android.
- [ ] Mục Data safety trên Play Console khai đúng dữ liệu gửi cho Google khi dùng Gemini, Firebase và ML Kit.
- [ ] Quyền đọc thông báo có giải thích trước khi mở Cài đặt, và app vẫn dùng được khi bị từ chối hoặc thu hồi.
- [ ] Không dùng tài khoản nhận tiền của thành viên nào làm mặc định.
- [ ] `google-services.json` có cấu hình cho `vn.studentwallet.app`.
