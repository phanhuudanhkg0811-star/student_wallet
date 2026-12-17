# F14 · Hướng dẫn kiểm thử trợ lý tài chính Student Wallet

**Bản kiểm tra ngày 17/12/2026** · Mã ứng dụng tại `7407b53`, gồm phần Room tại `4bdbacc`. Dùng danh mục mặc định, tiền VND. Các bản khác có thể thay đổi cách phân loại.

F14 giúp ghi thu chi, hỏi số liệu trong sổ và thử phân bổ ngân sách. **Gemini chỉ đề xuất cách hiểu câu hiện tại.** App tự kiểm tra đề xuất, đọc sổ, tính số liệu và hiển thị thẻ. Chỉ ghi dữ liệu sau thao tác xác nhận của người dùng.

## 1. Test nhanh trong 3 phút

1. Từ **Ví**, chạm robot xanh → **Thống kê nhanh**. Kéo xuống cuối, ghi lại số lượt đã dùng, hạn mức hôm nay, token nếu có và trạng thái **Dùng Gemini cho câu khó**. Nếu chưa từng chọn quyền, app có thể hỏi ở câu khó đầu tiên. Quay về chat.
2. Gõ `Mua tủ lạnh 10tr, buffet 100k`. Kiểm tra hai dòng, hai danh mục, tổng **10.100.000 đ**, nhãn **Trên máy**.
3. Gõ `Sửa buffet thành 150k`. Tổng phải thành **10.150.000 đ**. Chọn **Kiểm tra & lưu 2 khoản → Xem lại** để giữ sổ demo sạch. **Lưu tất cả** sẽ thay đổi sổ thật.
4. Gõ `Tháng này ăn uống hết bao nhiêu?` rồi `Còn tháng trước thì sao?`. Danh mục vẫn là Ăn uống. Kỳ thay đổi. Kỳ trống phải báo thiếu dữ liệu tương ứng.
5. Gõ `Ví nhẹ đi bao nhiêu?`, chọn **Dòng tiền ròng tháng này**. Đối chiếu thu trừ chi. Sau đó hỏi `Dự báo cuối tháng`.
6. Gõ `Lập kế hoạch thu nhập 6tr, tiết kiệm 1tr`. Xem 5 triệu được phân bổ ra sao. Chọn **Điều chỉnh & áp dụng → Chia đều → Hủy**. Kỳ đã có ngân sách sẽ bị chặn tạo mới.
7. Nếu muốn thử dịch vụ thật, bật mạng và dùng **một** câu ở mục 4, ưu tiên G01. So sánh số lượt trước và sau. Chỉ dùng dữ liệu giả.

**Khi thầy hỏi vì sao nhiều câu hiện Trên máy**, có thể trả lời “Các câu phổ biến được xử lý bằng luật để dùng được khi mất mạng. Khi câu tài chính còn mơ hồ và người dùng đồng ý, Gemini đề xuất ý định theo cấu trúc JSON. App kiểm tra lại rồi tự tính bằng các giao dịch trong Room.”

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

- 565 unit test toàn dự án đã qua, trong đó 174 thuộc F14. Sáu bài kiểm thử Room thuộc `TransactionEditorDatabaseTest` đã qua trên máy ảo. Hai báo cáo lint debug của `:core` và `:feature:assistant` sạch. APK debug đã build và kiểm tra chữ ký.
- [Bộ câu tiếng Việt](../feature/assistant/src/test/resources/assistant_eval_vi.tsv) khớp chính xác 60/60 câu nhập và 40/40 câu hỏi khi chạy riêng bộ phân tích luật với danh mục mặc định. Ngưỡng để bài kiểm thử qua lần lượt là 85% và 70%. Đây là tập cố định, không suy rộng thành độ chính xác của chat thực tế.
- Một bài kiểm thử khác chạy 400 tổ hợp hai khoản gồm 4 cách viết giá, 5 món, 4 mốc ngày và 5 dấu tách. 400 biến thể nằm **trong** một bài, không cộng thêm vào 174.
- Các thao tác AVD được chạy qua nhiều bản debug trong quá trình phát triển. Bước cuối kiểm tra lại chia đều và áp dụng ngân sách. Chưa chạy toàn bộ ma trận trên điện thoại thật. Các tuyến Gemini mới chưa được xác minh bằng API thật trong đợt này.

## 3. Khi nào gọi Gemini?

### Luồng quyết định

1. **Nhận đầu vào.** Gõ, nhận kết quả giọng nói hoặc chạm gợi ý. Câu trống bị bỏ qua. Tin nhắn mới bị chặn khi đang xử lý, chờ xác nhận quyền hoặc ghi dữ liệu.
2. **Lọc tại máy.** Chặn một số mẫu nhạy cảm, nội dung rác và câu quá dài trước khi thêm nội dung gốc vào chat. Gợi ý món có luồng riêng. Kiểm tra trùng nhanh với tin người dùng gần nhất.
3. **Xử lý trước bộ định tuyến.** Chào hỏi, hướng dẫn, một số câu ngoài kỳ hỗ trợ, lệnh sửa, nhiều khoản, câu hỏi tiếp nối, phân tích và lập kế hoạch có thể kết thúc ngay ở bước này. Các nút gợi ý và phím tắt dùng chế độ chỉ trên máy.
4. **Phân tích bằng luật.** Ưu tiên kết quả có điểm từ **0,75** nếu ý định hợp lệ và giữ đúng bộ lọc cần thiết. Ví dụ có danh mục nhận diện được thường đạt 0,92. Một khoản rõ tiền nhưng thiếu danh mục thường đạt 0,60. Đây là điểm do lập trình viên quy định, không phải xác suất thống kê.
5. **Xét quyền lên mạng.** Chỉ xét câu trong phạm vi tài chính khi chưa có cách hiểu cục bộ đủ tốt. Cần cấu hình Firebase hoạt động, công tắc cloud cho phép, người dùng đồng ý và không ở chế độ chỉ trên máy. Từ chối thì quay về máy. Lần đầu có thể thấy hộp xin quyền trước cả kiểm tra kết nối.
6. **Kiểm tra kết nối và hạn mức.** Nếu offline, nhà cung cấp dừng trước khi giữ lượt. Nếu đủ điều kiện, app ghi nhận lượt trước khi gọi. Sau đó mới gửi câu hiện tại qua Firebase AI Logic.
7. **Kiểm tra kết quả.** `IntentJsonMapper` đọc JSON. `GroundedIntent` đối chiếu số tiền, kỳ, chiều thu/chi, danh mục và dấu hiệu trong câu tùy ý định. Có thể từ chối kết quả dù dịch vụ đã phản hồi. Nếu còn bản nháp cục bộ đủ căn cứ, app có thể giữ bản nháp để người dùng chọn danh mục.
8. **Tạo câu trả lời.** `LocalAnswerEngine` và `FinancialInsightEngine` lấy số liệu trong app. Gemini không được cấp quyền truy vấn Room, lưu giao dịch hay tự áp dụng ngân sách.

### Nhãn và bộ đếm

| Quan sát | Kết luận có thể rút ra |
| --- | --- |
| Trên máy, lượt không tăng | Thường là luật, phím tắt, thiếu quyền, offline hoặc bị chặn trước khi giữ lượt. |
| Gemini, lượt tăng | App đã nhận kết quả từ nhánh cloud. Ý định vẫn có thể bị quy thành chưa hiểu. Nhãn không chứng minh Gemini tự tính số tiền. |
| Trên máy, lượt tăng | Có thể đã giữ lượt rồi gặp lỗi, hết thời gian hoặc quay lại nháp cục bộ. |
| Có lượt nhưng token không tăng | Có thể thiếu metadata, lỗi mạng, lỗi lưu thống kê hoặc lượt chỉ mới được giữ. |
| Không có nhãn | Một số lời chào, xác nhận lưu và hướng dẫn hệ thống không gắn nguồn. |
| Đang hỏi Gemini | Trạng thái chờ có thể xuất hiện trước khi kiểm tra mạng và quota xong. Đừng dùng riêng dấu hiệu này để kết luận API đã thành công. |

### Giới hạn mặc định trên thiết bị

| Cơ chế | Giá trị và cách kiểm tra |
| --- | --- |
| Tin nhắn | Tối đa 300 đơn vị độ dài chuỗi Kotlin sau khi cắt khoảng trắng đầu cuối. Emoji có thể chiếm nhiều đơn vị. Tin giống hệt vừa gửi trong 1,2 giây có thể bị bỏ qua. |
| Lượt theo ngày | Mặc định 20 lượt, có thể đổi qua Remote Config. Lấy số đang hiển thị trong app làm chuẩn. Đổi ngày theo múi giờ của chính sách quota, mặc định Việt Nam. |
| Giới hạn ngắn hạn | Tối đa 5 lượt trong cửa sổ 60 giây. Hai lượt cách nhau ít nhất 3 giây. Cùng câu sau chuẩn hóa bị chặn trong 30 giây. Sang ngày mới vẫn có thể bị giới hạn ngắn hạn. |
| Chống lặp cloud | Chuẩn hóa Unicode NFKC, chữ thường, ký tự vô hình và khoảng trắng rồi băm SHA-256. Khác dấu câu vẫn có thể tạo khóa khác. |
| Khi nhà cung cấp giới hạn | App chờ 60 giây sau lỗi giới hạn đã nhận diện. Không tự gửi lại yêu cầu đó. |
| Thời gian và token | Thời gian chờ gọi model mặc định 12 giây. Giới hạn đầu ra 1.024 token mỗi phản hồi. Thống kê ngày cộng `totalTokenCount` khi dịch vụ trả metadata. Đây không phải số token còn lại, chi phí hay hạn mức toàn dự án Firebase. |
| Cấu hình | `assistant_cloud_enabled`, `assistant_model_name`, `assistant_daily_cap`. Tên model mặc định trong mã là `gemini-3.5-flash-lite`. Remote Config có thể thay đổi giá trị. Không có cấu hình Firebase thì nhánh cloud tắt. |

## 4. Ma trận Gemini thật

Nhập bằng bàn phím, không dùng nút gợi ý. Dùng chat mới hoặc kết thúc yêu cầu trước bằng `Hủy`. Dùng danh mục mặc định. Chờ trên 3 giây giữa các câu khác nhau, trên 30 giây nếu lặp lại. Ưu tiên G01 và G03 để thử nhanh. Toàn bộ cột kết quả dưới đây là **kỳ vọng có điều kiện**, chưa gọi dịch vụ thật trong vòng kiểm tra này.

| Mã | Câu gõ nguyên văn | Kết quả cần đối chiếu | Bằng chứng |
| --- | --- | --- | --- |
| G01 | `Omakase 350k` | Luật 0,60. Có thể nhận gợi ý Ăn uống, đúng 350.000 đ. Nếu không nhận diện, giữ nháp và chọn danh mục tay. | MÔ PHỎNG |
| G02 | `Ăn omakase 350k` | Đối chứng G01. Từ “Ăn” đưa điểm lên 0,92. Trên máy, số lượt không tăng. | MÔ PHỎNG |
| G03 | `Sắp xếp chi tiêu tháng tới sao cho hợp lý` | Luật 0,20. Nếu nhận PLAN_BUDGET, app hỏi thu nhập tháng tới. Trả lời `6tr` rồi `1tr` để tạo đề xuất cục bộ. | MÔ PHỎNG |
| G04 | `Sắp xếp chi tiêu tháng tới sao cho hợp lý?` | Thêm dấu hỏi khiến luật đạt 0,75 và có thể trả tổng chi tháng này. Dùng `Lập kế hoạch tháng tới` để đi đúng luồng trên máy. | LỖI ĐÃ GẶP |
| G05 | `Mua máy lọc không khí 2tr` | Luật 0,60. Nếu đề xuất Mua sắm hợp lệ, nháp vẫn phải đúng 2.000.000 đ. Không tự lưu. | MÔ PHỎNG |
| G06 | `Chi tiêu đội lên do đâu` | Luật 0,20. Nếu nhận INSIGHTS, so sánh cùng kỳ hoặc báo thiếu lịch sử. | MÔ PHỎNG |
| G07 | `Tìm khoản chi khác lạ trong sổ` | Luật 0,20. Nếu nhận UNUSUAL, phân tích khoản lớn bất thường hoặc báo chưa đủ mẫu. | MÔ PHỎNG |
| G08 | `Tổng thu kể từ đầu tháng, tiền đổ về ví bao nhiêu?` | Luật 0,45. Nếu nhận đúng ý định, đối chiếu tổng thu với sổ. | MÔ PHỎNG |
| G09 | `Tổng chi kể từ đầu tháng, ví nhẹ đi bao nhiêu?` | Luật 0,45. Cùng thẻ với câu hỏi tổng chi trực tiếp là hợp lý vì cùng phép tính. | MÔ PHỎNG |
| G10 | `Với mức chi tiêu hiện tại liệu mình cầm cự được đến hết tháng không` | Đã đến nhánh cloud nhưng kiểm tra phản hồi FORECAST giả lập trả Unknown. Dùng `Dự báo cuối tháng` để đối chứng trên máy. | LỖI ĐÃ GẶP |

**Phân biệt hai tiêu chí khi chấm.** Nếu lượt tăng và kết quả bị từ chối, hãy ghi riêng “đã giữ lượt” và “chưa hiểu đúng câu”. Đừng đánh dấu đạt toàn bộ. Kiểm tra thêm thẻ, ngày, danh mục và số tiền với sổ thật. Chỉ dùng số liệu mẫu khi gửi câu lên mạng.

## 5. Kiểm thử ghi sổ và hội thoại

Mỗi hàng độc lập trừ khi có chỉ dẫn nối tiếp. Đếm số giao dịch trước và sau bằng tab **Giao dịch**. Dùng sổ thử nếu bấm lưu. Không tự tạo giao dịch khi chỉ mới gửi tin, mở thẻ hoặc chỉnh một dòng trong nhóm.

| Mã | Câu nhập hoặc thao tác | Kết quả và điều kiện đạt | Bằng chứng |
| --- | --- | --- | --- |
| N01 | `Bún bò 35k` | Nháp chi 35.000 đ, Ăn uống. Mở kiểm tra, lưu một lần, mở lại giao dịch để sửa. | UT |
| N02 | `Mua tủ lạnh 10tr, buffet 100k` | Hai khoản 10.000.000 đ và 100.000 đ. Đúng Mua sắm và Ăn uống. Tổng 10.100.000 đ. | AVD + UT |
| N03 | Ngay sau N02, `Sửa buffet thành 150k` | Chỉ dòng buffet đổi. Tổng 10.150.000 đ. Thẻ cũ hết khả năng lưu. | AVD + UT |
| N04 | Chạm dòng thứ hai, sửa số tiền hoặc ghi chú rồi cập nhật | Chỉ đổi trong nhóm. Nhấn bỏ một dòng trong nhóm hai khoản sẽ còn một nháp đơn. | UT cho sửa, CẦN THỬ cho bỏ dòng |
| N05 | Sau N03 chọn **Kiểm tra & lưu 2 khoản → Lưu tất cả** | Có đúng hai giao dịch mới. Mỗi dòng đã lưu có **Mở giao dịch**. | AVD + UT |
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
| N21 | Gõ nhanh `mua tu lanh 10tr, buffet 100k`, thử cả dán và gõ tay | So câu trên bong bóng với câu gốc. Đã thấy ADB nhập thành “bufet”. App nhận cả hai cách viết. Cần thử bàn phím thật để xác nhận còn rơi ký tự hay không. | AVD + CẦN THỬ |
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
| S04 | Mẫu B, `Dòng tiền ròng tháng này` | 6 giao dịch, thu 3 triệu, chi 10.228.000 đ, chênh lệch −7.228.000 đ. Số ròng theo kỳ có thể khác số dư khả dụng. | AVD |
| S05 | `Top 3 danh mục chi tiêu tháng này` và `5 giao dịch gần đây` | Xếp hạng theo số tiền, lịch sử theo thời gian mới nhất. Ít dữ liệu thì chỉ hiện số có thật. | UT |
| S06 | `Tháng này so với tháng trước` | So hai kỳ lịch. Kỳ trước bằng 0 thì không tính phần trăm tăng vô hạn. | UT |
| S07 | `Phân tích chi tiêu cùng kỳ` | So cùng số ngày đầu hai tháng. Ngày 31 giới hạn theo độ dài tháng trước. Cần chi ở cả hai kỳ. Nêu mức thay đổi, số lần và danh mục tăng nhiều nhất nếu có. | CẦN THỬ |
| S08 | Mẫu C, `Khoản chi bất thường` | Q1 và Q3 đều 30.000 đ. Khoản 100.000 đ vượt ngưỡng. Chỉ 7 mẫu cũ trong danh mục thì không đủ căn cứ. | UT cho ngưỡng, CẦN THỬ toàn luồng |
| S09 | Mẫu B, `Dự báo cuối tháng` | Ngày 17/12 còn 14 ngày. Chi thêm theo nhịp cũ 20.456.000 đ, số cuối tháng −27.684.000 đ. Nếu khoản 10 triệu không lặp, chi thêm 456.000 đ, còn −7.684.000 đ. | AVD + UT |
| S10 | Dự báo khi 7 ngày trống hoặc đúng ngày cuối tháng | Báo thiếu dữ liệu hoặc đã đến cuối tháng. Không chia cho 0. | CẦN THỬ |
| S11 | `Chi tiêu 7 ngày qua`, `Chi tiêu tuần này` | Bảy ngày tính cả hôm nay. Tuần bắt đầu thứ Hai. Thử giao dịch sát 00 giờ, đầu tháng, giao năm, tháng Hai năm nhuận. | UT cho kỳ |
| S12 | `Chi tiêu năm nay theo tháng`, `Ví mình còn bao nhiêu tiền?` | Với các mẫu này app hướng sang Giao dịch hoặc Ví. Không dùng tổng chi làm số dư. | UT |
| S13 | Chạm cả bảy phím thống kê rồi các tùy chọn phân tích | Chỉ xử lý trên máy. Số lượt Gemini giữ nguyên. Với danh mục Ăn uống đã đổi tên, không trả tổng mọi danh mục thay thế. | UT cho định tuyến, CẦN THỬ UI |
| P01 | `Lập kế hoạch tháng tới` → `6tr` → `1tr` | Hỏi lần lượt thông tin còn thiếu. Kế hoạch cho tháng lịch tiếp theo, 5 triệu có thể phân bổ. | UT |
| P02 | `Lập kế hoạch thu nhập 6tr, tiết kiệm 1tr` → **Điều chỉnh & áp dụng → Chia đều** | Sáu mục phải có hai dòng 833.334 đ, bốn dòng 833.333 đ. Còn phân bổ 0 đ. **Đặt lại** phục hồi đề xuất. | AVD + UT cho chia đều |
| P03 | Đặt tiết kiệm bằng hoặc lớn hơn thu nhập, rồi thử `0` ở lượt hỏi tiết kiệm | Hỏi lại khi không còn tiền chi. Cho phép 0 khi trả lời khoản để dành. | UT |
| P04 | Thử sửa một hạn mức tăng hoặc giảm 1 đ, nhập số âm, rồi bù sang mục khác | Chỉ bật **Áp dụng** khi mọi ô hợp lệ và tổng đúng số có thể chi. Hủy không ghi. | CẦN THỬ |
| P05 | Áp dụng đúng một lần, mở tab Ngân sách và thử lại kỳ đó | Lần đầu tạo kế hoạch và hạn mức cùng nhau. Không ghi đè kỳ đã tồn tại. Không tự nạp tiền vào hũ. | AVD cho tạo, DB cho chống ghi đè |
| P06 | Ba tháng có lịch sử, chỉ tháng này có dữ liệu, hoặc sổ hoàn toàn trống | Kiểm tra lần lượt tỷ lệ theo lịch sử, cảnh báo dùng tháng chưa trọn vẹn và đề xuất chia đều. | UT + AVD, CẦN THỬ đủ ba bộ dữ liệu |

### Cách tự tính để kiểm tra

- **Kỳ lịch** bắt đầu từ 00 giờ địa phương và không gồm 00 giờ đầu kỳ tiếp theo. Truy vấn tháng thông thường lấy trọn kỳ. Dòng tiền và dự báo chặn ở cuối hôm nay. Nếu sổ có giao dịch tương lai, các màn có thể khác nhau.
- **Bất thường** theo từng mã danh mục. Sắp tăng dần số tiền ba tháng đã kết thúc, yêu cầu từ 8 khoản. Lấy phần tử ở chỉ số nguyên `n/4` và `3n/4`, đếm từ 0. Ngưỡng trên bằng `Q3 + 1,5 × (Q3 − Q1)`. Chỉ hiện tối đa 5 khoản tháng này lớn hơn ngưỡng, giảm dần. Đây là dấu hiệu thống kê, không xác định gian lận.
- **Dự báo** dùng tổng chi 7 ngày nhân số ngày còn lại từ ngày mai, chia 7 rồi lấy đồng nguyên. Nếu khoản lớn nhất chiếm **hơn** 50% tổng, thêm kịch bản bỏ khoản đó khỏi tốc độ chi tương lai. Cả hai vẫn giữ khoản đã chi trong số dư. Chưa tính thu nhập tương lai. Mức có thể chi mỗi ngày dùng số nhỏ hơn giữa số dư sau khi trừ tiền trong hũ và hạn mức còn lại nếu có, chặn dưới ở 0, chia số ngày còn lại.
- **Kế hoạch** lấy tổng chi từng danh mục của ba tháng trọn vẹn gần nhất với trọng số 5, 3, 2 từ gần đến xa. Quy đổi tỷ trọng thành hạn mức trên thu nhập trừ tiết kiệm. Thiếu cả ba tháng thì dùng tháng hiện tại, nếu vẫn trống thì chia đều. Danh mục chi đều cả ba tháng và mức cao nhất không vượt 120% mức thấp nhất được gắn nhãn ổn định. Khoản lớn một lần có thể làm lệch kế hoạch. Khi một mục chiếm hơn nửa, xem cảnh báo rồi cân nhắc **Chia đều** hoặc tự chỉnh.

## 7. Quyền riêng tư, lỗi mạng và thao tác phụ

**Dữ liệu được gửi đi.** Khi đủ điều kiện, Gemini nhận nguyên văn câu hiện tại cùng hướng dẫn phân loại, ngày, múi giờ và danh sách danh mục chuẩn. App không tự đính kèm lịch sử chat, danh sách giao dịch hay các danh mục riêng từ Room. Nếu bạn gõ số tiền, tên hoặc thông tin riêng vào câu và bộ lọc bỏ sót, nội dung đó vẫn có thể được gửi đi. Bộ lọc chặn theo mẫu, không bảo đảm ẩn danh. Nhận giọng nói qua dịch vụ của hệ điều hành là luồng riêng, có thể phụ thuộc mạng và cài đặt thiết bị.

Chỉ dùng mẫu giả. Tắt quyền Gemini khi thử dữ liệu nhạy cảm. Không gửi khóa API, số tài khoản, số thẻ, mật khẩu hoặc thông tin cá nhân thật. Dùng test tự động cho lỗi dịch vụ và giới hạn để tránh tiêu hao lượt.

| Mã | Thử nghiệm | Kết quả cần kiểm tra | Bằng chứng |
| --- | --- | --- | --- |
| Q01 | Chưa chọn quyền → nhập G01 → từ chối → thử G05 | Không gọi model khi chưa đồng ý. Lần sau không hỏi lại nếu lựa chọn đã lưu. Vẫn có thể chọn danh mục thủ công. | UT |
| Q02 | Cho phép tại hộp thoại rồi gửi câu khó. Tắt lại trong Thống kê nhanh | Lần đồng ý tiếp tục xử lý câu đang chờ. Sau khi tắt, câu khó mới không dùng Gemini. | UT cho hộp thoại, CẦN THỬ công tắc |
| Q03 | Tắt cả Wi-Fi và dữ liệu di động rồi thử N02 và G01 | N02 hoạt động. Nếu cloud được phép, G01 có thể báo ngoại tuyến và giữ nháp. Không tăng bộ đếm do mất mạng trước khi giữ lượt. Khôi phục mạng sau thử. | AVD cho N02, UT cho offline |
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
| Q15 | Nhấn mic, nói “bún bò ba mươi lăm nghìn”, sau đó thử “bún bò 35k” bằng bàn phím | Ghi lại bản chép lời. Nếu máy trả toàn chữ, bộ phân tích tiền có thể không hiểu. Khi không có dịch vụ giọng nói, dùng ô nhập. | CẦN THỬ thiết bị |
| Q16 | Máy 360 dp, chữ 130%, chế độ tối, giảm chuyển động, mở bàn phím khi sửa | Phải đọc được tiền và ngày, cuộn tới trường lỗi, chạm được nút lưu và hủy. Thử cả nhóm 12 dòng và hộp chia ngân sách. | CẦN THỬ |
| Q17 | Đang sửa nháp, bấm quay lại, xoay màn hình, thoát hẳn rồi mở lại | Có xác nhận khi bỏ chỉnh sửa chưa lưu. Kiểm tra khoản đã lưu còn trong sổ. Không coi cuộc chat là bản sao lưu nháp. | UT cho trạng thái sửa, CẦN THỬ vòng đời |

## 8. Giới hạn thực tế và cách xử lý khi demo

| Triệu chứng hoặc giới hạn | Cách xử lý |
| --- | --- |
| Câu nào cũng hiện Trên máy | Thử G01 thay cho nút gợi ý. Kiểm tra quyền, mạng, lượt còn lại, bản cài và cấu hình Firebase. Câu đơn giản vẫn được xử lý tại máy dù công tắc bật. |
| Báo chưa kết nối dù mạng hoạt động | Đây là thông báo chung. Kiểm tra ứng dụng Firebase khớp application ID, App Check, cấu hình model, Remote Config, tình trạng dịch vụ và phản hồi JSON. Không suy ra nguyên nhân cụ thể chỉ từ snackbar. |
| Câu khó có dấu hỏi lại ra tổng tháng | Tái hiện G03/G04. Dùng lệnh cụ thể `Lập kế hoạch tháng tới`. Điểm luật sát ngưỡng có thể chặn cơ hội dùng Gemini. |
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

Khi cần tái tạo bản debug cũ đã thử, chạy `.\gradlew.bat -PlegacyDemo=true testDebugUnitTest :app:assembleDebug`. Mở báo cáo tại `feature/assistant/build/reports/tests/testDebugUnitTest/index.html`. Kiểm thử thiết bị cần máy ảo hoặc điện thoại thử đã kết nối và các phụ thuộc Android Test. Android CI chạy unit test và build debug. CI xanh không xác nhận thiết bị, giọng nói hay Gemini thật.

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
