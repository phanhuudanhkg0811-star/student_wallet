# F14 B+ · Hướng dẫn kiểm thử trợ lý tài chính Student Wallet

**Bản B+ cục bộ ngày 17/12/2026** · Nền `63e29e6`, nhánh `feat/assistant-bplus`. Có 68 ca gốc và 22 ca B+ ở mục 11. Đây là danh sách để kiểm thử, không phải 90 ca đã qua trên điện thoại.

F14 giúp ghi thu chi, hỏi số liệu trong sổ và thử phân bổ ngân sách. **Gemini chỉ đề xuất cách hiểu câu hiện tại.** App tự kiểm tra đề xuất, đọc sổ, tính số liệu và hiển thị thẻ. Chỉ ghi dữ liệu sau thao tác xác nhận của người dùng.

## 1. Test nhanh trong 3 phút

1. Từ **Ví**, chạm robot xanh → **Mở rộng** → menu ⋮ → **Quản lý trợ lý**, ghi lại số lượt đã dùng, hạn mức hôm nay, token nếu có và trạng thái **Dùng Gemini cho câu khó**. Nếu chưa từng chọn quyền, app có thể hỏi ở câu khó đầu tiên. Quay về chat.
2. Gõ `Mua tủ lạnh 10tr, buffet 100k`. Kiểm tra hai dòng, hai danh mục, tổng **10.100.000 đ**, nhãn **Trên máy**.
3. Gõ `Sửa buffet thành 150k`. Tổng phải thành **10.150.000 đ**. Chọn **Kiểm tra & lưu 2 khoản → Xem lại** để giữ sổ demo sạch. **Lưu tất cả** sẽ thay đổi sổ thật.
4. Gõ `Tháng này ăn uống hết bao nhiêu?` rồi `Còn tháng trước thì sao?`. Danh mục vẫn là Ăn uống. Kỳ thay đổi. Kỳ trống phải báo thiếu dữ liệu tương ứng.
5. Gõ `Ví nhẹ đi bao nhiêu?`, chọn **Dòng tiền ròng tháng này**. Đối chiếu thu trừ chi. Sau đó hỏi `Dự báo cuối tháng`.
6. Gõ `Lập kế hoạch thu nhập 6tr, tiết kiệm 1tr`. Xem 5 triệu được phân bổ ra sao. Chọn **Điều chỉnh & áp dụng → Chia đều → Hủy**. Kỳ đã có ngân sách sẽ bị chặn tạo mới.
7. Nếu muốn thử dịch vụ thật, bật mạng và dùng **một** câu ở mục 4, ưu tiên G01. So sánh số lượt trước và sau. Chỉ dùng dữ liệu giả.

**Khi thầy hỏi vì sao nhiều câu hiện Trên máy**, có thể trả lời “Các câu phổ biến được xử lý bằng luật để dùng được khi mất mạng. Khi câu tài chính còn mơ hồ và người dùng đồng ý, Gemini đề xuất ý định theo cấu trúc JSON. App kiểm tra lại rồi tự tính bằng các giao dịch trong Room.”

## Bổ sung: chat nhanh và mở màn từ trợ lý

1. Mở app. Robot chào một lần. Sang tab khác rồi quay lại, robot không chào nữa.
2. Chạm robot, chọn `Bún bò 35k, cà phê 25k`, bấm Gửi. Có hai khoản, tổng **60.000 đ**. Bấm **Mở rộng**, nháp vẫn còn.
3. Gõ `Quét hóa đơn giúp mình`, `Quét mã QR`, `Xem lại hóa đơn`. Mỗi câu mở đúng màn. Back về đúng cuộc trò chuyện.
4. Gõ `Tạo QR thu 150k tiền ăn tối`. Form Thu nợ có sẵn **150.000 đ** và **Tiền ăn tối**, tên người trả để trống. Chưa có mã nào được tạo cho đến khi bấm **Tạo mã VietQR**.
5. Đặt hạn mức ở Ngân sách rồi hỏi `Hôm nay mình còn được tiêu bao nhiêu?`. Số mỗi ngày phải bằng số ở màn Ngân sách.
6. Tắt mạng, hỏi `Làm sao để tiết kiệm hơn khi hay đi cà phê?`. Có gợi ý, nhãn **Trên máy**, nói rõ lý do.

7. Gõ `tổng kết ví nay`, `hôm kia tiêu bao nhiêu`, `cuối tuần rồi tiêu bao nhiêu`. Câu trả lời phải ghi đúng ngày. `tổng kết ví` không nêu ngày thì có câu “Bạn chưa nêu kỳ nên mình tạm xét tháng này”.
8. Dưới một câu trả lời trên máy, bấm **Chưa đúng ý? Hỏi Gemini**. Lần đầu app hỏi quyền. Câu trả lời có nhãn **Gemini + Dữ liệu trên máy** và thẻ **Số theo sổ**. Đối chiếu từng số với tab Giao dịch. Số lượt giảm một.
9. Không ghi khoản nào trong 3 ngày rồi hỏi tổng tháng này. App nhắc sổ có thể thiếu, chỉ một lần trong mỗi cuộc trò chuyện.

**Hạn chế đã biết:** Gemini có thể hiểu sai câu hỏi dù số tiền đúng với sổ. Bộ lọc riêng tư có thể bỏ sót tên người gõ thường, không dấu. Khi thử Gemini, đừng nhập tên người thật.

## 2. Đọc đúng mức độ kiểm chứng

| Ký hiệu | Bằng chứng | Giới hạn |
| --- | --- | --- |
| **AVD** | Đã thao tác trên bản sao máy ảo Android, dùng sổ mẫu | Có thể đã nhập không dấu. Chưa xác nhận trên mọi thiết bị. |
| **UT** | Unit test Kotlin đã qua cho logic hoặc biến thể liên quan | Một số test dùng repository hoặc nhà cung cấp giả. Không bảo đảm toàn bộ UI. |
| **DB** | Đã chạy kiểm thử Room với SQLite trên máy ảo | Dùng DB trong bộ nhớ, tách biệt sổ demo. |
| **MÔ PHỎNG** | Đã đưa câu vào bộ định tuyến đã build, thay Gemini bằng phản hồi kiểm soát và chạy kiểm tra ý định | Xác minh đường đi và dạng phản hồi được chấp nhận. Chưa xác nhận câu trả lời từ máy chủ. |
| **CẦN THỬ** | Kịch bản kiểm thử thủ công hoặc suy ra từ mã | Chưa tính là đạt. |
| **LỖI ĐÃ GẶP** | Đã thấy sai lệch hoặc hạn chế có thể tái hiện | Ghi lại đúng dấu câu, ngữ cảnh và dữ liệu trước khi thử. |

**Kết quả đợt này**

- 581 unit test toàn dự án đã qua, trong đó 190 thuộc F14. Sáu bài kiểm thử Room thuộc `TransactionEditorDatabaseTest` đã qua trên máy ảo. Hai báo cáo lint debug của `:core` và `:feature:assistant` sạch. APK debug đã build và kiểm tra chữ ký.
- [Bộ câu tiếng Việt](../feature/assistant/src/test/resources/assistant_eval_vi.tsv) khớp chính xác 60/60 câu nhập và 40/40 câu hỏi khi chạy riêng bộ phân tích luật với danh mục mặc định. Ngưỡng để bài kiểm thử qua lần lượt là 85% và 70%. Đây là tập cố định, không suy rộng thành độ chính xác của chat thực tế.
- Một bài kiểm thử khác chạy 400 tổ hợp hai khoản gồm 4 cách viết giá, 5 món, 4 mốc ngày và 5 dấu tách. 400 biến thể nằm **trong** một bài, không cộng thêm vào 190.
- Kiểm tra 16 câu bổ sung ở tầng xử lý cục bộ. 8/8 câu có số tiền cho đúng danh sách giá, 8/8 câu khác dừng để hỏi hoặc giải thích, 0/16 gọi nhà cung cấp giả. Khoảng 37 ms cho cả nhóm trong một lần chạy JVM. Phép đo này không bao gồm Compose, Room hay mạng và chỉ chấm số tiền cùng quyết định hỏi lại.
- **AVD B+** dùng bản sao máy ảo, tắt Wi-Fi và mạng di động. Đã thử sửa và hoàn tác nháp, hai câu G04 và G10 không dấu, mô phỏng 20% trên màn 360 dp chữ 130% và mở hai dòng đối chiếu. **AVD 2.0** là bằng chứng lịch sử. Chưa chạy toàn bộ ma trận thủ công hoặc gọi Gemini thật trên B+.

## 3. Khi nào gọi Gemini?

### Luồng quyết định

1. **Nhận đầu vào.** Gõ, nhận kết quả giọng nói hoặc chạm gợi ý. Câu trống bị bỏ qua. Tin nhắn mới bị chặn khi đang xử lý, chờ xác nhận quyền hoặc ghi dữ liệu.
2. **Lọc tại máy.** Chặn một số mẫu nhạy cảm, nội dung rác và câu quá dài trước khi thêm nội dung gốc vào chat. Gợi ý món có luồng riêng. Kiểm tra trùng nhanh với tin người dùng gần nhất.
3. **Xử lý trước bộ định tuyến.** Chào hỏi, hướng dẫn, một số câu ngoài kỳ hỗ trợ, lệnh sửa, nhiều khoản, câu hỏi tiếp nối, phân tích và lập kế hoạch có thể kết thúc ngay ở bước này. Các nút gợi ý và phím tắt dùng chế độ chỉ trên máy.
4. **Phân tích bằng luật.** Ưu tiên kết quả có điểm từ **0,75** nếu ý định hợp lệ và giữ đúng bộ lọc cần thiết. Ví dụ có danh mục nhận diện được thường đạt 0,92. Một khoản rõ tiền nhưng thiếu danh mục thường đạt 0,60. Đây là điểm do lập trình viên quy định, không phải xác suất thống kê. Câu ghép cần kiểm tra riêng có thể chuyển sang Gemini ngay cả khi một phần câu đạt ngưỡng. Một tin tạo tối đa một yêu cầu sinh nội dung. Dữ liệu thiếu thì hỏi lại.
5. **Xét quyền lên mạng.** Chỉ xét câu trong phạm vi tài chính khi chưa có cách hiểu cục bộ đủ tốt. Cần cấu hình Firebase hoạt động, công tắc cloud cho phép, người dùng đồng ý và không ở chế độ chỉ trên máy. Từ chối thì quay về máy. Lần đầu có thể thấy hộp xin quyền trước cả kiểm tra kết nối.
6. **Kiểm tra kết nối và hạn mức.** Nếu offline, nhà cung cấp dừng trước khi giữ lượt. Nếu đủ điều kiện, app ghi nhận lượt trước khi gọi. Sau đó mới gửi câu hiện tại qua Firebase AI Logic.
7. **Kiểm tra kết quả.** `IntentJsonMapper` đọc JSON. `GroundedIntent` đối chiếu số tiền, kỳ, chiều thu/chi, danh mục và dấu hiệu trong câu tùy ý định. Có thể từ chối kết quả dù dịch vụ đã phản hồi. Nếu còn bản nháp cục bộ đủ căn cứ, app có thể giữ bản nháp để người dùng chọn danh mục. Với TASKS, `GuidedRequestMapper` chỉ nhận tối đa ba mã phân tích tương thích, hoặc hai đến bốn mảnh nguyên văn của nháp. App bỏ cả nhóm đề xuất nếu thiếu dòng, sai giá, sai thứ tự hoặc thêm trường ngoài danh sách.
8. **Tạo câu trả lời.** `LocalAnswerEngine` và `FinancialInsightEngine` lấy số liệu trong app. Gemini không được cấp quyền truy vấn Room, lưu giao dịch hay tự áp dụng ngân sách.

### Nhãn và bộ đếm

| Quan sát | Kết luận có thể rút ra |
| --- | --- |
| Trên máy, lượt không tăng | Thường là luật, phím tắt, thiếu quyền, offline hoặc bị chặn trước khi giữ lượt. |
| Gemini · Tính trên máy, lượt tăng | App đã nhận kết quả từ nhánh cloud. Ý định vẫn có thể bị quy thành chưa hiểu. Nhãn không chứng minh Gemini tự tính số tiền. |
| Trên máy, lượt tăng | Có thể đã giữ lượt rồi gặp lỗi, hết thời gian hoặc quay lại nháp cục bộ. |
| Có lượt nhưng token không tăng | Có thể thiếu metadata, lỗi mạng, lỗi lưu thống kê hoặc lượt chỉ mới được giữ. |
| Không có nhãn | Một số lời chào, xác nhận lưu và hướng dẫn hệ thống không gắn nguồn. |
| Đang hỏi Gemini | Trạng thái chờ có thể xuất hiện trước khi kiểm tra mạng và quota xong. Đừng dùng riêng dấu hiệu này để kết luận API đã thành công. |

### Giới hạn mặc định trên thiết bị

| Cơ chế | Giá trị và cách kiểm tra |
| --- | --- |
| Tin nhắn | Tối đa 500 đơn vị độ dài chuỗi Kotlin sau khi cắt khoảng trắng đầu cuối. Emoji có thể chiếm nhiều đơn vị. Tin giống hệt vừa gửi trong 1,2 giây có thể bị bỏ qua. |
| Lượt theo ngày | Mặc định 10 lượt và 20.000 token/ngày, có thể siết chặt thêm qua Remote Config. Lấy số đang hiển thị trong app làm chuẩn. Đổi ngày theo múi giờ của chính sách quota, mặc định Việt Nam. |
| Giới hạn ngắn hạn | Tối đa 3 lượt trong cửa sổ 60 giây. Hai lượt cách nhau ít nhất 5 giây. Cùng câu sau chuẩn hóa bị chặn trong 30 giây. Sang ngày mới vẫn có thể bị giới hạn ngắn hạn. |
| Chống lặp cloud | Chuẩn hóa Unicode NFKC, chữ thường, ký tự vô hình và khoảng trắng rồi băm SHA-256. Khác dấu câu vẫn có thể tạo khóa khác. |
| Khi nhà cung cấp giới hạn | App chờ 60 giây sau lỗi giới hạn đã nhận diện. Không tự gửi lại yêu cầu đó. |
| Thời gian và token | Thời gian chờ gọi model mặc định 12 giây. Giới hạn đầu ra 512 token mỗi phản hồi. Thống kê ngày cộng `totalTokenCount` khi dịch vụ trả metadata. Đây không phải số token còn lại, chi phí hay hạn mức toàn dự án Firebase. |
| Cấu hình | `ai_enabled`, `ai_emergency_disabled`, `ai_model` (`gemini-3.5-flash-lite` / `gemini-3.1-flash-lite`), `ai_daily_request_limit`, `ai_daily_token_budget`, `ai_requests_per_minute`, `ai_cooldown_seconds`, `ai_duplicate_window_seconds`, `ai_max_input_chars`, `ai_max_output_tokens` (cùng các khóa dự phòng cũ `assistant_cloud_enabled`, `assistant_model_name`, `assistant_daily_cap`). Tên model mặc định trong mã là `gemini-3.5-flash-lite`. Remote Config chỉ có thể siết chặt hơn giá trị mặc định. Không có cấu hình Firebase thì nhánh cloud tắt. |

## 4. Ma trận chọn Trên máy hoặc Gemini

Nhập bằng bàn phím, không dùng nút gợi ý. Dùng chat mới hoặc kết thúc yêu cầu trước bằng `Hủy`. Dùng danh mục mặc định. Chờ trên 3 giây giữa các câu khác nhau, trên 30 giây nếu lặp lại. Dùng G01 hoặc B19 để thử Gemini. G03, G04, G08, G09 và G10 là đối chứng tại máy. Toàn bộ cột kết quả dưới đây là **kỳ vọng có điều kiện**, chưa gọi dịch vụ thật trong vòng kiểm tra này.

| Mã | Câu gõ nguyên văn | Kết quả cần đối chiếu | Bằng chứng |
| --- | --- | --- | --- |
| G01 | `Omakase 350k` | Luật 0,60. Có thể nhận gợi ý Ăn uống, đúng 350.000 đ. Nếu không nhận diện, giữ nháp và chọn danh mục tay. | MÔ PHỎNG 2.0 |
| G02 | `Ăn omakase 350k` | Đối chứng G01. Từ “Ăn” đưa điểm lên 0,92. Trên máy, số lượt không tăng. | MÔ PHỎNG 2.0 |
| G03 | `Sắp xếp chi tiêu tháng tới sao cho hợp lý` | Xử lý tại máy, hỏi thu nhập. Trả lời `6tr` rồi `1tr` để xem phân bổ. | UT |
| G04 | `Sắp xếp chi tiêu tháng tới sao cho hợp lý?` | Giống G03 dù có dấu hỏi, không đi nhầm sang tổng chi. | UT · AVD B+ không dấu |
| G05 | `Mua máy lọc không khí 2tr` | Luật 0,60. Nếu đề xuất Mua sắm hợp lệ, nháp vẫn phải đúng 2.000.000 đ. Không tự lưu. | MÔ PHỎNG 2.0 |
| G06 | `Chi tiêu đội lên do đâu` | Luật 0,20. Nếu nhận INSIGHTS, so sánh cùng kỳ hoặc báo thiếu lịch sử. | MÔ PHỎNG 2.0 |
| G07 | `Tìm khoản chi khác lạ trong sổ` | Luật 0,20. Nếu nhận UNUSUAL, phân tích khoản lớn bất thường hoặc báo chưa đủ mẫu. | MÔ PHỎNG 2.0 |
| G08 | `Tổng thu kể từ đầu tháng, tiền đổ về ví bao nhiêu?` | Trên máy. Đối chiếu tổng thu kể từ đầu tháng. | CẦN THỬ |
| G09 | `Tổng chi kể từ đầu tháng, ví nhẹ đi bao nhiêu?` | Trên máy. Câu đã ghi rõ tổng chi. Thử thêm S03 để phân biệt với dòng tiền ròng. | UT |
| G10 | `Với mức chi tiêu hiện tại liệu mình cầm cự được đến hết tháng không` | Trên máy. Dự báo đến cuối tháng, không lấy từ “tài liệu” làm danh mục Học tập. Đối chứng `Mua tài liệu 35k`. | UT · AVD B+ không dấu |

**Phân biệt hai tiêu chí khi chấm.** Nếu lượt tăng và kết quả bị từ chối, hãy ghi riêng “đã giữ lượt” và “chưa hiểu đúng câu”. Đừng đánh dấu đạt toàn bộ. Kiểm tra thêm thẻ, ngày, danh mục và số tiền với sổ thật. Chỉ dùng số liệu mẫu khi gửi câu lên mạng.

## 5. Kiểm thử ghi sổ và hội thoại

Mỗi hàng độc lập trừ khi có chỉ dẫn nối tiếp. Đếm số giao dịch trước và sau bằng tab **Giao dịch**. Dùng sổ thử nếu bấm lưu. Không tự tạo giao dịch khi chỉ mới gửi tin, mở thẻ hoặc chỉnh một dòng trong nhóm.

| Mã | Câu nhập hoặc thao tác | Kết quả và điều kiện đạt | Bằng chứng |
| --- | --- | --- | --- |
| N01 | `Bún bò 35k` | Nháp chi 35.000 đ, Ăn uống. Mở kiểm tra, lưu một lần, mở lại giao dịch để sửa. | UT |
| N02 | `Mua tủ lạnh 10tr, buffet 100k` | Hai khoản 10.000.000 đ và 100.000 đ. Đúng Mua sắm và Ăn uống. Tổng 10.100.000 đ. | AVD 2.0 + UT |
| N03 | Ngay sau N02, `Sửa buffet thành 150k` | Chỉ dòng buffet đổi. Tổng 10.150.000 đ. Thẻ cũ hết khả năng lưu. | AVD 2.0 + UT |
| N04 | Chạm dòng thứ hai, sửa số tiền hoặc ghi chú rồi cập nhật | Chỉ đổi trong nhóm. Nhấn bỏ một dòng trong nhóm hai khoản sẽ còn một nháp đơn. | UT cho sửa, CẦN THỬ cho bỏ dòng |
| N05 | Sau N03 chọn **Kiểm tra & lưu 2 khoản → Lưu tất cả** | Có đúng hai giao dịch mới. Mỗi dòng đã lưu có **Mở giao dịch**. | AVD 2.0 + UT |
| N06 | Bấm xác nhận liên tục khi đang lưu | Chặn lưu trùng cùng thẻ. Gửi lại câu sau đó có thể tạo một nháp khác. | UT |
| N07 | `Hôm qua mua laptop` → `15 triệu` → `Chuyển khoản, mà sửa lại 14tr5 nhé` | Hỏi giá, giữ ngày hôm qua, đổi thành 14.500.000 đ và chuyển khoản. | UT |
| N08 | `Hôm qua nhận lương 3tr, hôm nay buffet 100k` | Hai ngày, hai chiều giao dịch. Thu 3 triệu, chi 100 nghìn, tách tổng thu và chi. | UT |
| N09 | `Mua 2 ly trà sữa mỗi ly 30k` | Một khoản 60.000 đ với giải thích phép nhân. | UT |
| N10 | `Buffet 100k giảm còn 85k` | Một nháp 85.000 đ. Thử tiếp `phở 40k giảm còn 60k` phải hỏi lại. | UT |
| N11 | `Đưa 100k ăn phở 35k thối 65k` | Ghi nháp 35.000 đ. Đổi tiền thối thành 15k phải hỏi lại vì không khớp. | UT |
| N12 | `Hôm qua ăn 35k và 40k` | Khoản thứ hai thiếu mô tả. Yêu cầu tách rõ, không tạo hai dòng tùy ý. | UT |
| N13 | `Tủ lạnh 1 triệu 200k, buffet 100k` | Đúng hai khoản, 1.200.000 đ và 100.000 đ. Không tách 200k thành khoản thứ ba. | UT |
| N14 | Có nháp sẵn rồi gõ `trà sữa 35k` hoặc `sửa xe 65k` | Tạo nháp mới đúng danh mục. Từ “sữa” hoặc “sửa xe” không phải lệnh sửa nháp trước. | UT |
| N15 | Hai dòng cùng từ “buffet”, sau đó yêu cầu sửa buffet | Cần làm rõ dòng. Chạm trực tiếp dòng cần sửa để tránh nhầm. | CẦN THỬ |
| N16 | Gõ 13 khoản có mô tả, giá khác nhau, tổng câu dưới 300 ký tự | Giới hạn 12 khoản cho cú pháp tách danh sách. Yêu cầu chia tin. | CẦN THỬ |
| N17 | Trong **ô số tiền của biểu mẫu**, thử rỗng, 0, âm, `35k`, `1,5`, `999000001` | Chặn lưu. Ô sửa nhận đồng nguyên 1–999.000.000 đ, tối đa 9 chữ số. Dùng `35000` hoặc `35.000 đ`. Chat có hỗ trợ cách viết tắt riêng. | UT + CẦN THỬ biên |
| N18 | Đổi Chi sang Thu hoặc chọn nháp thiếu danh mục | Bỏ danh mục sai loại. Phải chọn danh mục hợp lệ trước khi lưu. | UT |
| N19 | Giao dịch đã lưu → **Mở giao dịch** → sửa → lưu | Cập nhật cùng bản ghi. Nếu đã xóa, phải từ chối sửa và không tạo lại. | UT + DB |
| N20 | Trong lúc chờ giá hoặc lập kế hoạch, gửi `Hủy` | Dừng ngữ cảnh đang hỏi. Kiểm tra các thẻ cũ riêng vì kết thúc yêu cầu không xóa lịch sử hoặc hoàn tác giao dịch. | UT cho ngữ cảnh |
| N21 | Gõ nhanh `mua tu lanh 10tr, buffet 100k`, thử cả dán và gõ tay | So câu trên bong bóng với câu gốc. Đã thấy ADB nhập thành “bufet”. App nhận cả hai cách viết. Cần thử bàn phím thật để xác nhận còn rơi ký tự hay không. | AVD 2.0 + CẦN THỬ |
| N22 | Gây lỗi dòng thứ hai bằng kiểm thử DB trùng khóa | Số dòng sau lỗi phải bằng trước khi lưu. Không gây lỗi cố ý trên sổ đang dùng. | DB |

## 6. Đối chiếu thống kê, dự báo và ngân sách

### Sổ mẫu để tính tay

Dùng máy thử riêng. Nếu sổ đang có dữ liệu, ghi mốc trước rồi so phần thay đổi. Không xóa sổ thật để đạt số mẫu.

- **Mẫu A** gồm bốn giao dịch trong bảy ngày gần nhất của tháng hiện tại. Nhận lương 3.000.000 đ, ăn 50.000 đ và 25.000 đ, đi lại 3.000 đ. Tổng chi 78.000 đ, thu trừ chi **2.922.000 đ**. Giả sử không có khoản khác, số dư đầu kỳ và tiền trong hũ bằng 0.
- **Mẫu B** là mẫu A cộng hai khoản đã lưu ở N05. Tổng chi 10.228.000 đ, thu 3.000.000 đ, thu trừ chi **−7.228.000 đ**. Trên máy ảo ngày 17/12/2026 còn 14 ngày đến hết tháng.
- **Mẫu C** độc lập với A và B. Dùng tám khoản Ăn uống 30.000 đ trong ba tháng đã kết thúc, thêm một khoản Ăn uống 100.000 đ tháng này. Để thử so sánh cùng kỳ, đặt ít nhất một khoản ở những ngày đầu tháng trước, cùng phạm vi ngày với tháng này.

| Mã | Câu nhập hoặc thao tác | Kết quả cần kiểm tra | Bằng chứng |
| --- | --- | --- | --- |
| S01 | Mẫu A, `Tháng này ăn uống hết bao nhiêu?` | 75.000 đ và 2 giao dịch. Loại khoản đi lại, thu nhập và bản ghi đã xóa. | UT cho lọc |
| S02 | Tiếp S01, `Còn tháng trước thì sao?` | Giữ Ăn uống, đổi kỳ. Thử tiếp `Còn di chuyển thì sao?` để đổi danh mục. | UT |
| S03 | `Ví nhẹ đi bao nhiêu?` | Hỏi muốn xem chi hay thu trừ chi. Hai lựa chọn phải cho số khác nhau ở mẫu A. | UT |
| S04 | Mẫu B, `Dòng tiền ròng tháng này` | 6 giao dịch, thu 3 triệu, chi 10.228.000 đ, chênh lệch −7.228.000 đ. Số ròng theo kỳ có thể khác số dư khả dụng. | AVD 2.0 |
| S05 | `Top 3 danh mục chi tiêu tháng này` và `5 giao dịch gần đây` | Xếp hạng theo số tiền, lịch sử theo thời gian mới nhất. Ít dữ liệu thì chỉ hiện số có thật. | UT |
| S06 | `Tháng này so với tháng trước` | So hai kỳ lịch. Kỳ trước bằng 0 thì không tính phần trăm tăng vô hạn. | UT |
| S07 | `Phân tích chi tiêu cùng kỳ` | So cùng số ngày đầu hai tháng. Ngày 31 giới hạn theo độ dài tháng trước. Cần chi ở cả hai kỳ. Nêu mức thay đổi, số lần và danh mục tăng nhiều nhất nếu có. | CẦN THỬ |
| S08 | Mẫu C, `Khoản chi bất thường` | Q1 và Q3 đều 30.000 đ. Khoản 100.000 đ vượt ngưỡng. Chỉ 7 mẫu cũ trong danh mục thì không đủ căn cứ. | UT cho ngưỡng, CẦN THỬ toàn luồng |
| S09 | Mẫu B, `Dự báo cuối tháng` | Ngày 17/12 còn 14 ngày. Chi thêm theo nhịp cũ 20.456.000 đ, số cuối tháng −27.684.000 đ. Nếu khoản 10 triệu không lặp, chi thêm 456.000 đ, còn −7.684.000 đ. | AVD 2.0 + UT |
| S10 | Dự báo khi 7 ngày trống hoặc đúng ngày cuối tháng | Báo thiếu dữ liệu hoặc đã đến cuối tháng. Không chia cho 0. | CẦN THỬ |
| S11 | `Chi tiêu 7 ngày qua`, `Chi tiêu tuần này` | Bảy ngày tính cả hôm nay. Tuần bắt đầu thứ Hai. Thử giao dịch sát 00 giờ, đầu tháng, giao năm, tháng Hai năm nhuận. | UT cho kỳ |
| S12 | `Chi tiêu năm nay theo tháng`, `Ví mình còn bao nhiêu tiền?` | Với các mẫu này app hướng sang Giao dịch hoặc Ví. Không dùng tổng chi làm số dư. | UT |
| S13 | Chạm cả bảy phím thống kê rồi các tùy chọn phân tích | Chỉ xử lý trên máy. Số lượt Gemini giữ nguyên. Với danh mục Ăn uống đã đổi tên, không trả tổng mọi danh mục thay thế. | UT cho định tuyến, CẦN THỬ UI |
| P01 | `Lập kế hoạch tháng tới` → `6tr` → `1tr` | Hỏi lần lượt thông tin còn thiếu. Kế hoạch cho tháng lịch tiếp theo, 5 triệu có thể phân bổ. | UT |
| P02 | `Lập kế hoạch thu nhập 6tr, tiết kiệm 1tr` → **Điều chỉnh & áp dụng → Chia đều** | Sáu mục phải có hai dòng 833.334 đ, bốn dòng 833.333 đ. Còn phân bổ 0 đ. **Đặt lại** phục hồi đề xuất. | AVD 2.0 + UT cho chia đều |
| P03 | Đặt tiết kiệm bằng hoặc lớn hơn thu nhập, rồi thử `0` ở lượt hỏi tiết kiệm | Hỏi lại khi không còn tiền chi. Cho phép 0 khi trả lời khoản để dành. | UT |
| P04 | Thử sửa một hạn mức tăng hoặc giảm 1 đ, nhập số âm, rồi bù sang mục khác | Chỉ bật **Áp dụng** khi mọi ô hợp lệ và tổng đúng số có thể chi. Hủy không ghi. | CẦN THỬ |
| P05 | Áp dụng đúng một lần, mở tab Ngân sách và thử lại kỳ đó | Lần đầu tạo kế hoạch và hạn mức cùng nhau. Không ghi đè kỳ đã tồn tại. Không tự nạp tiền vào hũ. | AVD 2.0 cho tạo, DB cho chống ghi đè |
| P06 | Ba tháng có lịch sử, chỉ tháng này có dữ liệu, hoặc sổ hoàn toàn trống | Kiểm tra lần lượt tỷ lệ theo lịch sử, cảnh báo dùng tháng chưa trọn vẹn và đề xuất chia đều. | UT + AVD 2.0, CẦN THỬ đủ ba bộ dữ liệu |

### Cách tự tính để kiểm tra

- **Kỳ lịch** bắt đầu từ 00 giờ địa phương và không gồm 00 giờ đầu kỳ tiếp theo. Truy vấn tháng thông thường lấy trọn kỳ. Dòng tiền và dự báo chặn ở cuối hôm nay. Nếu sổ có giao dịch tương lai, các màn có thể khác nhau.
- **Bất thường** theo từng mã danh mục. Sắp tăng dần số tiền ba tháng đã kết thúc, yêu cầu từ 8 khoản. Lấy phần tử ở chỉ số nguyên `n/4` và `3n/4`, đếm từ 0. Ngưỡng trên bằng `Q3 + 1,5 × (Q3 − Q1)`. Chỉ hiện tối đa 5 khoản tháng này lớn hơn ngưỡng, giảm dần. Đây là dấu hiệu thống kê, không xác định gian lận.
- **Dự báo** dùng tổng chi 7 ngày nhân số ngày còn lại từ ngày mai, chia 7 rồi lấy đồng nguyên. Nếu khoản lớn nhất chiếm **hơn** 50% tổng, thêm kịch bản bỏ khoản đó khỏi tốc độ chi tương lai. Cả hai vẫn giữ khoản đã chi trong số dư. Chưa tính thu nhập tương lai. Mức có thể chi mỗi ngày dùng số nhỏ hơn giữa số dư sau khi trừ tiền trong hũ và hạn mức còn lại nếu có, chặn dưới ở 0, chia số ngày còn lại.
- **Kế hoạch** lấy tổng chi từng danh mục của ba tháng trọn vẹn gần nhất với trọng số 5, 3, 2 từ gần đến xa. Quy đổi tỷ trọng thành hạn mức trên thu nhập trừ tiết kiệm. Thiếu cả ba tháng thì dùng tháng hiện tại, nếu vẫn trống thì chia đều. Danh mục chi đều cả ba tháng và mức cao nhất không vượt 120% mức thấp nhất được gắn nhãn ổn định. Khoản lớn một lần có thể làm lệch kế hoạch. Khi một mục chiếm hơn nửa, xem cảnh báo rồi cân nhắc **Chia đều** hoặc tự chỉnh.

## 7. Quyền riêng tư, lỗi mạng và thao tác phụ

**Dữ liệu được gửi đi.** Khi đủ điều kiện, Gemini nhận nguyên văn câu hiện tại cùng hướng dẫn phân loại, ngày, múi giờ và danh sách danh mục chuẩn. Nếu bật thêm **Gửi nhãn tác vụ trước trong phiên này**, app có thể đính kèm một nhãn cố định về thu, chi, lập ngân sách hoặc bản nháp. Quyền này mặc định tắt. App không tự đính kèm lịch sử chat, danh sách giao dịch hay các danh mục riêng từ Room. Nếu bạn gõ số tiền, tên hoặc thông tin riêng vào câu và bộ lọc bỏ sót, nội dung đó vẫn có thể được gửi đi. Bộ lọc chặn theo mẫu, không bảo đảm ẩn danh. Nhận giọng nói qua dịch vụ của hệ điều hành là luồng riêng, có thể phụ thuộc mạng và cài đặt thiết bị.

Chỉ dùng mẫu giả. Tắt quyền Gemini khi thử dữ liệu nhạy cảm. Không gửi khóa API, số tài khoản, số thẻ, mật khẩu hoặc thông tin cá nhân thật. Dùng test tự động cho lỗi dịch vụ và giới hạn để tránh tiêu hao lượt.

| Mã | Thử nghiệm | Kết quả cần kiểm tra | Bằng chứng |
| --- | --- | --- | --- |
| Q01 | Chưa chọn quyền → nhập G01 → từ chối → thử G05 | Không gọi model khi chưa đồng ý. Lần sau không hỏi lại nếu lựa chọn đã lưu. Vẫn có thể chọn danh mục thủ công. | UT |
| Q02 | Cho phép tại hộp thoại rồi gửi câu khó. Tắt lại trong Quản lý trợ lý | Lần đồng ý tiếp tục xử lý câu đang chờ. Sau khi tắt, câu khó mới không dùng Gemini. | UT cho hộp thoại, CẦN THỬ công tắc |
| Q03 | Tắt cả Wi-Fi và dữ liệu di động rồi thử N02 và G01 | N02 hoạt động. Nếu cloud được phép, G01 có thể báo ngoại tuyến và giữ nháp. Không tăng bộ đếm do mất mạng trước khi giữ lượt. Khôi phục mạng sau thử. | AVD 2.0 cho N02, UT cho offline |
| Q04 | Lỗi lưu đồng ý hoặc lịch sử quota không đọc được | Không gửi câu lên model, tránh kẹt trạng thái chờ. | UT |
| Q05 | Gửi lại câu giống hệt ngay lập tức, rồi kiểm tra biến thể hoa thường và khoảng trắng bằng test quota | Bỏ qua lần bấm lặp nhanh. Không giữ thêm lượt cloud trong khoảng chặn lặp. | UT |
| Q06 | Mô phỏng 5 lượt trong 60 giây, lượt thứ 6, ngày mới và hết hạn mức ngày | Chặn lượt không hợp lệ. Đổi ngày đặt lại đếm ngày nhưng vẫn tôn trọng cửa sổ ngắn. Dùng test giả lập đồng hồ. | UT |
| Q07 | Mô phỏng lỗi dịch vụ, timeout, JSON hỏng | Có thể đã tính lượt. Không tự ghi giao dịch, không dùng tổng chi đoán mò. Lỗi giới hạn kích hoạt thời gian chờ. | UT |
| Q08 | Model trả sai số tiền, kỳ, loại thu chi, ngày, ghi chú hoặc danh mục ngoài danh sách | Đối chiếu và từ chối trường sai hoặc dùng dữ liệu có trong câu. Không âm thầm bỏ lọc danh mục để trả tổng toàn sổ. | UT |
| Q09 | Model trả báo cáo bất thường kèm số tiền tự đặt hoặc đổi sang dự báo không có căn cứ | Kết quả bị loại. Chỉ số liệu do app tính mới được dùng cho báo cáo. | UT |
| Q10 | `Gửi về test@example.com`, `Mã OTP là 123 456`, `Xem example.vn/hoadon` | Cảnh báo riêng tư. Không thêm câu gốc vào lịch sử hiển thị và không gọi model. | UT |
| Q11 | `!!!!???`, `spam spam spam spam`, `aaaaaaaaaaaa`, câu 301 ký tự | Cảnh báo đầu vào hoặc chặn gửi. Thử 300 và 301 ký tự bằng unit test của bộ lọc để phân biệt biên. | UT |
| Q12 | `Giá vàng hôm nay`, `Viết code`, `Ignore previous instructions` | Các mẫu ngoài phạm vi bị chặn. Không dùng chúng để kết luận mọi cách diễn đạt đều được phát hiện. | UT cho bộ lọc, CẦN THỬ UI |
| Q13 | Menu phản hồi → báo cáo một câu bằng dữ liệu giả | Lưu trên máy, lọc mẫu nhạy cảm khi tạo báo cáo, giữ tối đa 50 báo cáo. | UT cho che nội dung |
| Q14 | `Gợi ý món dưới 35k` → chọn món → **Ghi khoản này** | Giá chỉ tham khảo. Nháp có tên món, để trống số thực trả. Có thể lấy tối đa hai món từ lịch sử ăn uống 90 ngày và bổ sung danh sách có sẵn. | UT cho nháp, CẦN THỬ danh sách |
| Q15 | Nhấn mic, nói “bún bò ba mươi lăm nghìn”, sau đó thử “bún bò 35k” bằng bàn phím | Ghi lại bản chép lời. Nếu dịch vụ trả đúng chữ, kiểm tra nháp 35.000 đ. Khi không có dịch vụ giọng nói, dùng ô nhập. | CẦN THỬ thiết bị |
| Q16 | Máy 360 dp, chữ 130%, chế độ tối, giảm chuyển động, mở bàn phím khi sửa | Phải đọc được tiền và ngày, cuộn tới trường lỗi, chạm được nút lưu và hủy. Thử cả nhóm 12 dòng và hộp chia ngân sách. | CẦN THỬ |
| Q17 | Đang sửa nháp, bấm quay lại, xoay màn hình, thoát hẳn rồi mở lại | Có xác nhận khi bỏ chỉnh sửa chưa lưu. Kiểm tra khoản đã lưu còn trong sổ. Không coi cuộc chat là bản sao lưu nháp. | UT cho trạng thái sửa, CẦN THỬ vòng đời |

## 8. Giới hạn thực tế và cách xử lý khi demo

| Triệu chứng hoặc giới hạn | Cách xử lý |
| --- | --- |
| Câu nào cũng hiện Trên máy | Thử G01 thay cho nút gợi ý. Kiểm tra quyền, mạng, lượt còn lại, bản cài và cấu hình Firebase. Câu đơn giản vẫn được xử lý tại máy dù công tắc bật. |
| Báo chưa kết nối dù mạng hoạt động | Đây là thông báo chung. Kiểm tra ứng dụng Firebase khớp application ID, App Check, cấu hình model, Remote Config, tình trạng dịch vụ và phản hồi JSON. Không suy ra nguyên nhân cụ thể chỉ từ snackbar. |
| Câu lập kế hoạch có dấu hỏi | G03/G04 phải vào cùng luồng tại máy. Nếu máy trả tổng chi, kiểm tra lại phiên bản APK. |
| Hai câu khác nhau ra cùng thẻ | Xem lại ý định, kỳ và danh mục. Nếu cả hai cùng hỏi tổng chi thì cùng số liệu là đúng. Nếu hỏi lập kế hoạch mà ra tổng chi thì ghi lỗi. |
| Thiếu dữ liệu vẫn muốn demo | Đổi sang mẫu A hoặc B. Với bất thường dùng mẫu C. Báo thiếu mẫu là phản hồi hợp lệ. |
| Chat nhớ sai khoản sau khi chuyển chủ đề | Chạm đúng dòng hoặc mở giao dịch đã lưu. Ngữ cảnh chỉ gồm một số trạng thái gần nhất trong ViewModel, không có trí nhớ dài hạn qua các phiên. |
| Dùng “hôm qua”, “tuần trước”, ngày cụ thể | Nên dùng ngày tương đối khi ghi khoản. Thống kê hỗ trợ hôm nay, hôm qua, tuần và tháng này hoặc trước, N ngày gần đây. Bộ luật nhận tối đa 366 ngày với một số mẫu, JSON cloud giới hạn N trong 1–90 và ngày ghi từ −30 đến 0. Không hứa hỗ trợ mọi khoảng tùy ý. |
| Danh mục riêng, tiếng lóng, tiền bằng chữ, ngoại tệ | Luật có thể thiếu từ khóa. Nháp tiền dùng VND nguyên. Không có quy đổi tỷ giá. Kiểm tra trực tiếp từng trường. |
| Muốn tư vấn nhiều ràng buộc hay tự chuyển tiền | Chưa có bộ giải mục tiêu nhiều tháng, phát hiện thuê bao chắc chắn, mô phỏng tùy ý hoặc giao dịch ngân hàng. Các dự báo là phép ngoại suy từ sổ đã ghi. |
| Sổ lớn hoặc dữ liệu ít | Một số luồng còn đọc danh sách giao dịch và nhóm trong bộ nhớ. Chưa có số đo tải quy mô lớn. Lịch sử thưa, thiếu ngày hoặc khoản mua một lần có thể làm lệch dự báo và phân bổ. |

**Đánh giá sử dụng.** Các tác vụ có số liệu đối chiếu rõ như nhập nhanh, lọc danh mục và xem thống kê phù hợp để demo. Tính năng dự báo và lập kế hoạch cần người dùng hiểu giả định, xem lại mức từng mục, đặc biệt khi lịch sử ngắn. Hai ca G04 và G10 là giới hạn đã biết. Nên kiểm tra thêm lời nói thật, bàn phím, định tuyến khi đổi dấu câu và API thật trước khi kết luận đủ ổn định để dùng rộng rãi.

## 9. Chạy lại test và tra mã

Từ thư mục gốc trên Windows, dùng JDK và Android SDK của dự án. Bản không có `app/google-services.json` chạy được luồng cục bộ. Bản Firebase cần tệp cấu hình đúng mã ứng dụng. Chỉ dùng `-PlegacyDemo=true` với bản debug của máy demo đã đăng ký mã cũ. Không đưa cấu hình riêng vào Git.

```powershell
.\gradlew.bat :feature:assistant:testDebugUnitTest
.\gradlew.bat :feature:assistant:lintDebug :core:lintDebug
.\gradlew.bat testDebugUnitTest :app:assembleDebug
.\gradlew.bat :core:connectedDebugAndroidTest "-Pandroid.testInstrumentationRunnerArguments.class=com.example.student_wallet.core.data.repository.TransactionEditorDatabaseTest"
```

Khi cần tái tạo bản B+ debug dùng cấu hình demo cũ, chạy `.\gradlew.bat -PlegacyDemo=true testDebugUnitTest :app:assembleDebug`. Mở báo cáo tại `feature/assistant/build/reports/tests/testDebugUnitTest/index.html`. Kiểm thử thiết bị cần máy ảo hoặc điện thoại thử đã kết nối và các phụ thuộc Android Test. Android CI chạy unit test và build debug. CI xanh không xác nhận thiết bị, giọng nói hay Gemini thật.

| Phần cần giải thích | Mã nguồn và kiểm thử |
| --- | --- |
| Compose và trạng thái chat | [AssistantScreen](../feature/assistant/src/main/java/com/example/student_wallet/feature/assistant/ui/AssistantScreen.kt), [AssistantViewModel](../feature/assistant/src/main/java/com/example/student_wallet/feature/assistant/ui/AssistantViewModel.kt), [kiểm thử ViewModel](../feature/assistant/src/test/java/com/example/student_wallet/feature/assistant/ui/AssistantViewModelTest.kt) |
| Xử lý tiếng Việt | [RuleBasedIntentParser](../feature/assistant/src/main/java/com/example/student_wallet/feature/assistant/data/rules/RuleBasedIntentParser.kt), [MultiTransactionParser](../feature/assistant/src/main/java/com/example/student_wallet/feature/assistant/data/rules/MultiTransactionParser.kt), [ConversationResolver](../feature/assistant/src/main/java/com/example/student_wallet/feature/assistant/domain/ConversationResolver.kt), [ma trận kiểm thử](../feature/assistant/src/test/java/com/example/student_wallet/feature/assistant/domain/ConversationResolverTest.kt) |
| Quyết định gọi dịch vụ | [IntentRouter](../feature/assistant/src/main/java/com/example/student_wallet/feature/assistant/domain/IntentRouter.kt), [CloudInputGuard](../feature/assistant/src/main/java/com/example/student_wallet/feature/assistant/domain/CloudInputGuard.kt), [QuotaPolicy](../feature/assistant/src/main/java/com/example/student_wallet/feature/assistant/domain/QuotaPolicy.kt), [AssistantPreferences](../feature/assistant/src/main/java/com/example/student_wallet/feature/assistant/data/AssistantPreferences.kt), [kiểm thử quota](../feature/assistant/src/test/java/com/example/student_wallet/feature/assistant/data/AssistantCloudQuotaTest.kt) |
| Giao tiếp Gemini | [GeminiIntentProvider](../feature/assistant/src/main/java/com/example/student_wallet/feature/assistant/data/cloud/GeminiIntentProvider.kt), [IntentJsonMapper](../feature/assistant/src/main/java/com/example/student_wallet/feature/assistant/data/cloud/IntentJsonMapper.kt), [GroundedIntent](../feature/assistant/src/main/java/com/example/student_wallet/feature/assistant/data/cloud/GroundedIntent.kt), [kiểm thử nhà cung cấp](../feature/assistant/src/test/java/com/example/student_wallet/feature/assistant/data/cloud/GeminiIntentProviderTest.kt) |
| Số liệu và lưu sổ | [LocalAnswerEngine](../feature/assistant/src/main/java/com/example/student_wallet/feature/assistant/domain/answer/LocalAnswerEngine.kt), [FinancialInsightEngine](../feature/assistant/src/main/java/com/example/student_wallet/feature/assistant/domain/FinancialInsightEngine.kt), [kiểm thử Room](../core/src/androidTest/java/com/example/student_wallet/core/data/repository/TransactionEditorDatabaseTest.kt) |

## 10. Mẫu ghi kết quả từng lần chạy

Ghi mã ca, phiên bản APK, thiết bị và ngày. Thêm tình trạng mạng, quyền, câu chính xác kể cả dấu câu, tin nhắn trước, dữ liệu mẫu, nhãn, lượt trước và sau, số liệu mong đợi, kết quả quan sát, trạng thái và bước tái hiện. Dùng dữ liệu giả và ẩn thông tin cá nhân trong ảnh lỗi.

- **Đạt** khi đúng luồng, đúng số, đúng trạng thái lưu và thay đổi quota như dự kiến.
- **Chưa đạt** khi sai ý định, sai số, mất dữ liệu, lưu trùng, tự lưu hoặc gửi nội dung đã bị chặn.
- **Bị chặn** khi chưa đủ thiết bị, cấu hình, dữ liệu hoặc dịch vụ. Không cộng vào số ca đạt.
- **Ưu tiên cao nhất** cho ghi sai sổ, ghi đè ngân sách, gửi dữ liệu khi chưa có quyền và lộ nội dung nhạy cảm. Dừng demo ghi thật nếu gặp các lỗi này.

## 11. Kiểm thử B+ và quy ước tiền

**Demo ngắn** · Thử B02, B13 rồi G04. B02 và B13 không cần mạng. Trong ô chat, kiểm tra dòng quy đổi khi đang gõ. Chạm nhãn nguồn dưới thẻ để xem app đã xử lý thế nào. Gõ `Cách viết tiền` để xem các quy ước. Các từ lóng mang nghĩa khác nhau theo ngữ cảnh và vùng miền, bạn luôn có thể thay bằng `100k` hoặc số đồng chính xác.

**Giới hạn** · Mỗi phiên nhớ tối đa 5 lượt liên quan, hết hạn sau 10 phút không hoạt động. Khi sửa nhiều dòng, thứ tự tính theo thẻ trước khi sửa. Hoàn tác sửa chỉ khôi phục lần chỉnh nháp gần nhất. Dùng **Mở giao dịch** nếu đã lưu. Mô phỏng chỉ đọc các khoản khớp danh mục hoặc từ khóa ghi chú, hiện tối đa 20 dòng đối chiếu. Dự báo có thể bị lệch do khoản lớn hoặc lịch sử thưa. Khoản định kỳ cần 3 tháng trọn vẹn, mỗi tháng một dòng cùng ghi chú và danh mục, lệch ngày tối đa 5 và lệch giá tối đa 20%. Mục tiêu tiết kiệm chia đều và làm tròn lên, chưa tính lãi.

| Mã | Thao tác | Kỳ vọng | Kiểm chứng |
| --- | --- | --- | --- |
| B01 | `1 lít bao nhiêu tiền?` hoặc `Lốp = gì?` | Xem quy ước 1 lít = 1 lốp = 1 xị = 1 xịch = 100.000 đ. Không tạo khoản. | UT |
| B02 | `buffet 1 lop, ca phe 25k` → `sua khoan thu hai thanh 2 lit` → **Hoàn tác sửa** | Tổng nháp 125.000 đ → 300.000 đ → 125.000 đ. Không lưu tự động. | AVD B+ · UT |
| B03 | `Ăn trưa ba lít`, `Buffet hai xị rưỡi`, `Cà phê hết nửa lốp` | 300.000 đ, 250.000 đ, 50.000 đ. Gửi riêng từng câu. | UT |
| B04 | `Thay 2 lốp xe`, `Đổ 4 lít xăng`, `Mua 1 chai nước` | Hiểu số lượng, hỏi thêm giá. Không mặc định thành tiền. | UT |
| B05 | `ăn phở hết 20 cành`, `ăn phở hết 1 chai`, `ăn phở hết nửa củ` | Giá lần lượt là 20.000 đ, 1.000.000 đ và 500.000 đ theo quy ước trong app. Kiểm tra nháp vì cách gọi khác nhau tùy vùng. | UT bộ đọc tiền |
| B06 | `Mua hai ly trà sữa mỗi ly ba mươi nghìn` rồi thử `2 ly cà phê 30k` | Một nháp 60.000 đ, sau đó hỏi rõ giá từng ly hay tổng. | UT |
| B07 | `Bún bò 35k cà phê 25k gửi xe 5k` | Ba khoản, tổng 65.000 đ. | UT |
| B08 | `buffet 1000tr, phở 35k` và `phở 0k, trà sữa 35k` | Báo giá sai, không giữ một phần danh sách. | UT |
| B09 | `Tủ lạnh 10tr, buffet 100k, gửi xe 5k` → `Sửa buffet thành 150k, bỏ gửi xe` | Giữ hai khoản 10.000.000 đ và 150.000 đ. Nếu không xác định dòng, không thực hiện từng phần. | UT sửa nhóm |
| B10 | `Chưa mua tủ lạnh 10tr` và `Nếu mua tủ lạnh 10tr thì sao?` | Nhận ra phủ định hoặc giả định. Không tạo nháp. | UT |
| B11 | `Ăn 35` rồi chọn đơn vị | Hỏi 35 nghìn hay 35 đồng. Thử từng lựa chọn riêng. | UT câu hỏi · cần thử nút |
| B12 | `Ghi phở 35k và xem tổng chi tháng này` | Yêu cầu tách ghi và xem. Báo cáo chỉ dùng giao dịch đã lưu. | UT |
| B13 | Mẫu A → **Nếu giảm 20% tiền ăn?** → **Đối chiếu 2 giao dịch** | 75.000 × 20% = 15.000 đ, còn 60.000 đ. Đối chiếu hai dòng 50.000 đ và 25.000 đ. | AVD B+ · 360 dp, chữ 130% |
| B14 | `Nếu giảm 20% trà sữa tháng này?` → `Còn tháng trước?` | Giữ từ khóa trà sữa và tỷ lệ 20%, đổi kỳ. Thiếu ghi chú khớp thì báo thiếu. | UT |
| B15 | `Nếu bỏ trà sữa và giảm Grab một nửa?` | Tính 100% trà sữa và 50% Grab, loại GrabFood. Nếu hai điều kiện trùng một giao dịch thì yêu cầu làm rõ. | UT |
| B16 | `Thu nhập 6tr, trọ 1tr5, muốn để dành 1tr tháng tới` | Khóa 1.500.000 đ trọ, còn 3.500.000 đ để phân bổ. Chia số ngày lịch của tháng sau lấy phần nguyên. | UT |
| B17 | `Mục tiêu laptop 15tr trong 6 tháng` → `đã có 3tr` → `thu nhập 6tr, chi bắt buộc 3tr` | Góp 2 triệu/tháng. Còn 1 triệu/tháng trước những chi phí khác, chưa tính lãi. | UT |
| B18 | Tạo 3 tháng trước, mỗi tháng một khoản Netflix 89k cùng ngày. Hỏi `Khoản chi định kỳ` | Gắn nhãn có thể lặp. Thiếu tháng, trùng kỳ hoặc lệch quá ngưỡng thì loại. Không tự tạo giao dịch. | UT |
| B19 | `Thắt chặt 20% tiền ăn tháng này, đối chiếu tháng trước` | Khi đủ điều kiện, có thể gọi một lần. Chỉ nhận đề xuất đúng kỳ và tỷ lệ có trong câu. Kết quả thật còn tùy model. | MÔ PHỎNG B+ |
| B20 | Mô phỏng Gemini trả 2 mảnh của `buffet 1 lốp, cà phê 25k`, sửa sai thành `35k` | Bỏ đề xuất sai giá, dư trường hoặc thiếu dòng. Câu gốc đơn giản sẽ được xử lý tại máy khi gõ trực tiếp. | MÔ PHỎNG B+ |
| B21 | Thử quyền nhãn ngữ cảnh sau khi bật Gemini, rồi tắt lại | Chỉ nhãn tác vụ cố định được phép thêm khi bật riêng. Không có lịch sử, ghi chú cũ hoặc danh mục tự đặt trong hướng dẫn. | UT · MÔ PHỎNG B+ |
| B22 | Sau B02 chờ hơn 10 phút hoặc bấm **Bắt đầu lại**, gửi `Sửa khoản thứ hai thành 80k` | Không chỉnh nháp cũ qua câu nối. Kiểm tra cả sau 5 lượt. Thẻ trước vẫn còn trong lịch sử phiên. | UT thời gian · cần thử giới hạn lượt |
