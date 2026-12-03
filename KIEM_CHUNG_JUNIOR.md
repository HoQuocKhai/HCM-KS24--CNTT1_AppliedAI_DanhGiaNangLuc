# Kiểm chứng Junior và phần nâng cao

## 1. Luồng xử lý và lý do

1. `TriageController` kiểm tra subject/body bằng Jakarta Validation: bắt buộc, tối đa 200/4000 ký tự. Body sai dừng trước khi gọi service/LLM.
2. `TriageCache` tra khóa gồm riêng subject và body đã bỏ khoảng trắng đầu/cuối, chuyển chữ thường bằng Locale.ROOT. Cache 10 phút tính từ kết quả thành công; truy cập lại không gia hạn.
3. `TriageService` đọc id/title/category bài viết từ CSDL, đưa vào system prompt. Subject/body được mã hóa thành JSON và chỉ đặt trong một tin user.
4. `LlmClient` gọi POST `{llm.base-url}/chat/completions`, lấy model/key/timeout từ cấu hình, gửi Bearer và JSON UTF-8. Không giữ transaction CSDL trong lúc chờ mạng.
5. `AiOutputParser` đọc `choices[0].message.content`, tìm JSON object kể cả có markdown/lời dẫn, xử lý đúng ngoặc/chuỗi escape. Sau đó kiểm tra category/priority, lọc ID, lấy tiêu đề từ CSDL và giới hạn bản nháp.
6. Kết quả 200 được cache và trả về; không cập nhật ticket hoặc bài viết. Lỗi không được cache.

Cache giới hạn 1000 mục và loại mục ít được sử dụng gần đây khi đầy. Các thao tác bộ nhớ được đồng bộ; không khóa cache trong lúc gọi LLM.

## 2. Quy tắc JSON và lỗi

| Trường hợp | Kết quả |
|---|---|
| Category/priority hợp lệ, không phân biệt hoa thường | Chuẩn hóa chữ hoa. |
| Category/priority thiếu, sai kiểu hoặc ngoài tập cho phép | null; needsReview=true nếu ít nhất một trường null. |
| articleIds | Chỉ nhận ID nguyên hợp lệ đang có trong CSDL; bỏ trùng, giữ thứ tự, tối đa 3; title luôn từ CSDL. |
| articleIds thiếu/sai kiểu | Danh sách articles rỗng. |
| replyDraft | Trim, tối đa 1000 ký tự Unicode; thiếu hoặc không phải chuỗi thì rỗng. |
| JSON object trong markdown hoặc lời dẫn/kết | Đọc được, không cần gọi lại. |
| Nội dung/envelope không đọc được đúng dạng | Gọi lại một lần; vẫn lỗi trả 502 AI_BAD_OUTPUT. |
| HTTP lỗi, mất kết nối hoặc timeout | 503 AI_UNAVAILABLE, không trả nguyên lỗi upstream/khóa/stack trace. |
| HTTP 429 | Chờ Retry-After, tối đa 3 giây, thử lại một lần; vẫn lỗi trả 503. |

Mỗi yêu cầu có riêng một lượt thử lại cho JSON hỏng và một lượt cho 429: tối đa ba lần gọi nếu hai loại lỗi xen kẽ. Không thử lại lỗi kết nối/timeout hoặc HTTP khác 429. Retry-After hỗ trợ số giây và HTTP-date; thiếu/sai thì chờ 1 giây, giá trị âm/ngày đã qua thì 0.

Timeout áp dụng cho từng lần gọi, gồm cả chờ header và toàn bộ body. Khi quá hạn, future HTTP bị hủy. Parser tránh quét lặp bậc hai với chuỗi nhiều ngoặc hỏng. Các thông báo lỗi trả cho người gọi dùng cấu trúc ApiError chung.

## 3. Chạy test không cần khóa, không gọi Internet

~~~powershell
.\gradlew.bat test --tests '*AiApiTest'
.\gradlew.bat test --tests '*AiInfrastructureTest'
.\gradlew.bat clean test bootJar
Start-Process .\build\reports\tests\test\index.html
~~~

- `AiApiTest`: 70 ca qua Spring Boot + MockMvc, thực sự gọi HttpServer giả trên loopback. Dùng CSDL H2 riêng, fixture bài viết có ID tự sinh và transaction rollback.
- `AiInfrastructureTest`: 15 ca cho cấu hình thiếu/sai, mất kết nối, ngắt chờ, giới hạn cache, tính bất biến và parser.
- Hai nhóm trên cùng 55 ca TicketApiTest và 2 smoke test tạo thành 142 ca; tất cả phải xanh.
- Thời gian test được điều khiển bằng Clock; test 429 xác nhận độ trễ yêu cầu mà không ngủ chờ. Các test timeout kiểm tra HTTP thật với server giả trì hoãn header/body.

Chạy đúng bản JAR qua HTTP thật:

~~~powershell
python .\scripts\verify-junior.py
~~~

Script dùng Python 3 và thư viện chuẩn, không cài gói ngoài. Script tự mở ứng dụng và LLM giả trên cổng cục bộ tạm, ép cấu hình khóa/model giả bằng tham số dòng lệnh, rồi dừng các tiến trình do nó tạo. Không ảnh hưởng ứng dụng đang chạy ở 8080. Kỳ vọng: 25 kiểm tra PASS và SUCCESS.

Script kiểm tra cả thời gian chờ 429 thật (giới hạn 3 giây), hai loại timeout, request gửi upstream, cache, injection và CSDL không thay đổi. Các request loopback của script không đi qua proxy môi trường.

## 4. Tự gọi bằng Postman/curl

Sau khi cấu hình LLM thật theo README, chạy JAR. POST `http://localhost:8080/api/ai/triage`, Content-Type `application/json`:

~~~json
{
  "subject": "Bị trừ tiền hai lần",
  "body": "Đơn hàng của tôi bị tính tiền hai lần, nhờ kiểm tra."
}
~~~

Kết quả phải có category, priority, articles, replyDraft, needsReview, model. Category/priority do mô hình gợi ý nên không khẳng định luôn đúng một giá trị cụ thể. Kiểm tra mọi articles.id/title có trong GET `/api/articles`, số lượng không quá 3; model bằng cấu hình; gọi lại cùng nội dung với hoa/thường và khoảng trắng đầu/cuối sẽ dùng cache.

Để gửi tiếng Việt qua curl.exe, lưu body UTF-8 trong tệp, ví dụ `build/ai.json`, rồi:

~~~powershell
curl.exe -i -X POST http://localhost:8080/api/ai/triage -H "Content-Type: application/json" --data-binary "@build/ai.json"
~~~

Để kiểm tra 429, JSON hỏng và timeout có kiểm soát, dùng test/server giả; không cố tạo lỗi hoặc tiêu hạn mức của dịch vụ thật. Không cần đưa khóa thật vào chat. Nếu chưa cấu hình khóa, API AI trả 503, còn các API ticket vẫn hoạt động.

## 5. Đối chiếu tiêu chí

| Tiêu chí | Triển khai/bằng chứng nội bộ |
|---|---|
| AI-J1 | validCompletionUsesDatabaseArticlesAndDoesNotWriteData; kiểm chứng JAR qua HTTP. |
| AI-J2 | requestUsesConfiguredProtocolAndDatabaseContext; đọc cả body/header upstream. |
| AI-J3 | Bộ test chuẩn hóa giá trị, ID bịa/trùng/sai kiểu, thứ tự/giới hạn và Unicode. |
| AI-J4 | Markdown/lời dẫn, envelope hỏng, thử lại đúng một lần, lỗi 502. |
| AI-J5 | Body sai không gọi LLM; lỗi HTTP/kết nối/timeout trả 503. |
| AI-J6 | LlmClient lấy cấu hình; thiếu khóa trả lỗi an toàn; test chỉ dùng khóa giả. |
| AI-JA1 | Cache chuẩn hóa, hết hạn tại phút 10, không gia hạn khi hit, giới hạn 1000 mục. |
| AI-JA2 | 429 thử lại một lần; số giây/HTTP-date, cap 3 giây, bộ đếm không bị reset. |
| AI-JA3 | 85 ca kiểm thử AI với dịch vụ giả, không có yêu cầu Internet/khóa thật. |
| AI-JA4 | Dữ liệu chỉ vào user; ID bịa/giá trị ngoài tập vẫn bị server lọc sau mô hình. |

Mã và các bộ kiểm tra bao phủ tiêu chí; kết quả xếp level chính thức do bộ chấm/giảng viên xác nhận. Prompt quan sát được từ request HTTP với dữ liệu mẫu được lưu ở `docs/system-prompt-example.txt` và chép vào `bai_lam.md`.

## 6. Những điều cần giải thích được

- Vì sao chỉ nhắc LLM không bịa là chưa đủ, và tại sao title phải lấy lại từ CSDL.
- Vì sao lỗi JSON dùng 502 nhưng lỗi dịch vụ dùng 503.
- Vì sao đầu vào sai phải bị chặn trước HTTP client.
- Vì sao cache phân biệt hai trường subject/body, không ghép chuỗi tùy ý.
- Vì sao tách lượt thử lại JSON và 429, và vì sao phải giới hạn cả khi nhận body.
- Vì sao các test không gọi LLM thật, và khóa giả trong test khác khóa sử dụng thật.
