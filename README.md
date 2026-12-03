# HelpDesk - Applied AI, đề 03

Spring Boot 3.3, Java 17, Gradle Wrapper, H2 trong bộ nhớ. Đã triển khai Intern, Fresher, Junior và bốn chức năng nâng cao. Không cần khóa LLM thật để chạy test.

## Build và kiểm thử

Tại thư mục có `build.gradle`, dùng JDK 17 trở lên:

~~~powershell
.\gradlew.bat clean test bootJar
Start-Process .\build\reports\tests\test\index.html
java -jar .\build\libs\helpdesk.jar
~~~

Trên macOS/Linux, dùng `./gradlew`. API mặc định ở `http://localhost:8080`. H2 tạo lại dữ liệu khi khởi động; dữ liệu thay đổi trong lúc chạy sẽ mất khi dừng ứng dụng.

## Các API

| API | Công dụng |
|---|---|
| GET `/api/tickets` | Lọc trạng thái/ưu tiên, phân trang, ticket mới nhất trước. |
| GET `/api/tickets/{id}` | Xem ticket. |
| POST `/api/tickets` | Tạo ticket OPEN. |
| PATCH `/api/tickets/{id}/status` | Chuyển trạng thái hợp lệ, quản lý resolvedAt. |
| POST `/api/tickets/{id}/assign` | Phân công bằng email. |
| GET `/api/tickets/sla-breaches` | Ticket đang hoạt động và trễ SLA. |
| GET `/api/tickets/stats` | Tổng số và thống kê đủ các nhóm. |
| GET `/api/articles` | Bài viết hướng dẫn, tùy chọn lọc category. |
| POST `/api/ai/triage` | Gợi ý phân loại, ưu tiên, bài viết và trả lời; không lưu CSDL. |

## Cấu hình LLM thật

Ứng dụng đọc `LLM_BASE_URL`, `LLM_API_KEY`, `LLM_MODEL`, `LLM_TIMEOUT_SECONDS`. Giá trị mặc định theo đề nằm trong `.env.example` và `application.properties`. Đặt đúng base URL/model của dịch vụ bạn sử dụng; ứng dụng nối `/chat/completions` vào base URL.

~~~powershell
$env:LLM_BASE_URL = Read-Host 'LLM base URL'
$env:LLM_MODEL = Read-Host 'LLM model'
$env:LLM_API_KEY = Read-Host 'LLM API key'
$env:LLM_TIMEOUT_SECONDS = '20'
java -jar .\build\libs\helpdesk.jar
~~~

Spring Boot không tự đọc `.env`. Không đưa khóa thật vào mã, tài liệu, test hoặc Git. Thiếu khóa thì API AI trả 503; các API khác vẫn sử dụng được.

## Tự kiểm chứng

- [Kiểm thử Intern/Fresher](src/test/java/vn/rikkei/helpdesk/ticket/TicketApiTest.java): quy tắc ticket, mã lỗi và các trường hợp biên.
- [Kiểm thử Junior](src/test/java/vn/rikkei/helpdesk/ai/AiApiTest.java): LLM giả, cache, retry, timeout và injection.
- [Nhật ký bài làm](bai_lam.md): sửa lỗi, prompt và bằng chứng kiểm chứng.

Chạy kiểm chứng Fresher trong terminal thứ hai khi ứng dụng đang chạy:

~~~powershell
.\scripts\verify-fresher.ps1
~~~

Kiểm chứng Junior trên JAR bằng Python 3 với thư viện chuẩn; script tự chạy và dừng ứng dụng/LLM giả trên các cổng cục bộ tạm:

~~~powershell
python .\scripts\verify-junior.py
~~~

Trước khi nộp, điền thông tin cá nhân trong `bai_lam.md`, tự chạy các kiểm tra và rà lại nhật ký để phản ánh đúng việc bạn đã xác nhận.
