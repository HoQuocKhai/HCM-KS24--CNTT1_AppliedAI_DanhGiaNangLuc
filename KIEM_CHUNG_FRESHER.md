# Kiểm chứng Intern và Fresher

## 1. Đã làm những gì, vì sao

| Phần | Thay đổi | Lý do |
|---|---|---|
| B1 | Sắp `createdAt` giảm dần, sau đó `id` giảm dần | Đưa ticket mới lên trước; thứ tự ổn định khi cùng thời gian tạo. |
| B2 | Bỏ `OPEN -> CLOSED` khỏi bảng chuyển trạng thái | Ticket phải qua xử lý và giải quyết trước khi đóng. |
| B3 | Ghi `resolvedAt` lúc chuyển `RESOLVED`; mở lại thì xóa; đóng thì giữ nguyên | Thời điểm giải quyết khác thời điểm đóng. |
| Phân công | Thêm `POST /api/tickets/{id}/assign` | Email hợp lệ được lưu chữ thường; OPEN chuyển IN_PROGRESS; chỉ hai trạng thái này được phân công. |
| SLA | Thêm `GET /api/tickets/sla-breaches` | Lọc ticket đang mở/đang xử lý, tính giờ tròn, so ngưỡng và sắp mức trễ. |
| Thống kê | Thêm `GET /api/tickets/stats` | Đếm dữ liệu thực tế và luôn trả đủ bốn khóa mỗi nhóm. |
| Dữ liệu đầu vào | Kiểm tra email phân công tối đa 150 ký tự; bộ lọc status/priority hợp lệ | Phù hợp độ dài cột CSDL; dữ liệu sai trả 400 thay vì lỗi lưu hoặc kết quả gây hiểu nhầm. |

Không thêm thư viện. Không sửa `TuKiemTraTest.java`, lược đồ, dữ liệu mẫu hoặc cấu hình LLM.

## 2. Cách tổ chức mã

- `ticket/TicketController.java`: nhận HTTP, kiểm tra body bằng `@Valid`, gọi service.
- `ticket/TicketService.java`: quy tắc nghiệp vụ trong transaction; JPA tự lưu thay đổi entity được quản lý khi giao dịch hoàn tất.
- `ticket/AssignTicketRequest.java`: kiểm tra email bắt buộc, hợp lệ, không quá 150 ký tự.
- `ticket/SlaBreachResponse.java`, `TicketStatsResponse.java`: định nghĩa đúng cấu trúc JSON theo đề.
- `common/TimeConfiguration.java`: cung cấp `Clock` theo múi giờ hệ thống. Test thay bằng đồng hồ cố định, không cần chờ nhiều giờ để kiểm tra SLA.
- `src/test/java/vn/rikkei/helpdesk/ticket/TicketApiTest.java`: test API, trạng thái, dữ liệu, lỗi và các trường hợp biên.

SLA chỉ lấy một mốc `now` cho mỗi lần xử lý. Ngưỡng URGENT/HIGH/MEDIUM/LOW lần lượt là 4/24/72/168 giờ. Sắp theo `(hoursOpen - slaHours)` giảm dần, rồi `id` tăng dần. Thống kê hiện đọc các ticket và đếm trong bộ nhớ, phù hợp quy mô bài thi; chưa tối ưu truy vấn tổng hợp cho dữ liệu lớn.

## 3. Chạy toàn bộ test và build

Mở PowerShell tại thư mục có `build.gradle`. Dừng ứng dụng đang chạy trước khi `clean` để tránh khóa tệp JAR trên Windows.

```powershell
.\gradlew.bat clean test bootJar
Start-Process .\build\reports\tests\test\index.html
```

Kỳ vọng: `BUILD SUCCESSFUL`. Tại mốc Fresher có 57 ca kiểm thử; sau khi bổ sung Junior, toàn bộ dự án có 142 ca, 0 thất bại. Riêng Fresher vẫn gồm 55 ca mới và 2 smoke test gốc. Các ca tham số hóa được tính thành nhiều ca chạy, không phải 55 phương thức test.

Chạy riêng một nhóm:

```powershell
.\gradlew.bat test --tests '*TicketApiTest'
.\gradlew.bat test --tests '*TicketApiTest.sla*'
.\gradlew.bat test --tests '*TicketApiTest.assign*'
.\gradlew.bat test --tests '*TicketApiTest.stats*'
```

Các test khởi động Spring Boot + MockMvc + H2. CSDL được nạp từ các script có sẵn; từng test thay fixture trong transaction và rollback khi kết thúc. ID fixture do CSDL cấp. Không gọi LLM hoặc dịch vụ bên ngoài. Test SLA dùng mốc thời gian cố định trong cấu hình test, không cố định thời gian của ứng dụng chạy thật.

## 4. Kiểm chứng bản JAR qua HTTP thật

Terminal thứ nhất:

```powershell
java -jar .\build\libs\helpdesk.jar
```

Đợi thông báo ứng dụng đã khởi động. Terminal thứ hai, tại cùng thư mục:

```powershell
.\scripts\verify-fresher.ps1
```

Script kiểm tra HTTP status, cấu trúc lỗi, phân công/lưu dữ liệu, toàn bộ luồng giải quyết/mở lại/đóng, thứ tự danh sách, biến động thống kê và các ticket trễ SLA. Lần chạy trên dữ liệu mẫu mới nạp có 35 kiểm tra PASS; số kiểm tra có thể thay đổi theo số ticket. Cuối cùng phải có `SUCCESS` và không có `FAIL`.

Mỗi lần chạy tạo thêm một ticket demo rồi chuyển CLOSED. Chỉ chạy trên môi trường phát triển; khởi động lại ứng dụng để khôi phục dữ liệu mẫu. Script này không sửa dữ liệu của ticket đã có. Để kiểm tra thời gian SLA qua script, chạy ứng dụng trên máy cục bộ với cùng múi giờ hệ thống.

Nếu cổng 8080 bận, dùng cổng khác ở cả hai terminal:

```powershell
java -jar .\build\libs\helpdesk.jar --server.port=8081
# Terminal thứ hai:
.\scripts\verify-fresher.ps1 -BaseUrl http://localhost:8081
```

## 5. Tự gọi và quan sát API

Sau khi ứng dụng khởi động, tạo ticket mới và dùng ID nhận được:

```powershell
$base = 'http://localhost:8080'
$body = @{customerEmail='Tester@Example.com'; subject='Kiem tra Fresher'; body='Noi dung kiem tra'} | ConvertTo-Json
$t = Invoke-RestMethod -Method Post -Uri "$base/api/tickets" -ContentType 'application/json' -Body $body
$ticketId = $t.id
$t | ConvertTo-Json

$body = @{assignee='CS5@HelpDesk.VN'} | ConvertTo-Json
Invoke-RestMethod -Method Post -Uri "$base/api/tickets/$ticketId/assign" -ContentType 'application/json' -Body $body
Invoke-RestMethod -Uri "$base/api/tickets/$ticketId"

$body = @{status='RESOLVED'} | ConvertTo-Json
Invoke-RestMethod -Method Patch -Uri "$base/api/tickets/$ticketId/status" -ContentType 'application/json' -Body $body
Invoke-RestMethod -Uri "$base/api/tickets/stats" | ConvertTo-Json -Depth 5
Invoke-RestMethod -Uri "$base/api/tickets/sla-breaches" | ConvertTo-Json -Depth 5
```

Quan sát: tạo mới có OPEN/MEDIUM; phân công có IN_PROGRESS và `cs5@helpdesk.vn`; GET lại vẫn giữ người phụ trách; RESOLVED có `resolvedAt` khác null.

| Tự thử trong Postman hoặc bằng script | Kết quả đúng |
|---|---|
| Đóng thẳng một ticket OPEN | 409 `INVALID_TRANSITION`; ticket không đổi. |
| Phân công thiếu/email sai | 400 `VALIDATION_FAILED`, `details` có trường `assignee`. |
| Phân công ID không tồn tại | 404 `NOT_FOUND`. |
| Phân công ticket RESOLVED/CLOSED | 409 `INVALID_STATE`. |
| RESOLVED -> IN_PROGRESS | `resolvedAt` trở về null. |
| RESOLVED -> CLOSED | Giữ thời điểm giải quyết cũ. |
| URGENT mở đúng 4 giờ hoặc 4 giờ 59 phút 59 giây | Chưa trễ theo quy tắc giờ tròn của đề. |
| URGENT mở đúng 5 giờ | Trễ; `hoursOpen=5`, `slaHours=4`. |
| Không có ticket hoặc thiếu một nhóm trạng thái/ưu tiên | Thống kê vẫn đủ khóa với giá trị 0. |

Các mốc giờ chính xác, dữ liệu trống và các thứ tự hòa nhau đã được tạo trong test tự động; không cần đợi thực tế hoặc sửa dữ liệu mẫu để chạy các ca này.

## 6. Bằng chứng đã chạy và phần cần bạn xác nhận

Ngày 03/12/2026, trợ lý đã chạy:

1. Ba test B1/B2/B3 trên mã gốc: cả ba thất bại đúng hiện tượng; sửa tối thiểu rồi cả ba chạy xanh.
2. `gradlew.bat test bootJar`: 57 ca xanh, tạo được JAR.
3. Chạy chính JAR với server HTTP cục bộ: script đạt 35 kiểm tra, sau đó dừng server kiểm tra.
4. So SHA-256 của `TuKiemTraTest.java` trước/sau: không đổi.

Bạn cần tự chạy lại các lệnh, đọc test và giải thích được bảng thay đổi ở mục 1. Nhật ký trong `bai_lam.md` là bản tổng hợp của trợ lý, đang chờ bạn kiểm chứng; thông tin cá nhân còn để trống. Git đã được thiết lập sau mốc Fresher. Phần Junior/LLM đã triển khai tiếp theo yêu cầu mới; xem `KIEM_CHUNG_JUNIOR.md` để kiểm tra đầy đủ.
