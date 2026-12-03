# Bài làm Applied AI

Họ tên:
Mã sinh viên:
Lớp:
Repository:
Công cụ AI đã dùng (ví dụ ChatGPT, Gemini, Claude, Copilot): Codex (trợ lý lập trình)

## 1. Nhật ký dùng AI (Mục 4.4 – tối thiểu 5 dòng, mỗi dòng đủ 4 cột)

| # | Bạn hỏi / giao việc gì cho AI | AI trả lời / sinh ra gì (tóm tắt) | Bạn giữ, sửa hay bỏ – vì sao | Bạn kiểm chứng bằng cách nào (lệnh, test, kết quả) |
|---|---|---|---|---|
| 1 | Tạo hướng dẫn đóng góp cho repository; không ghi đè AGENTS.md có sẵn. | Kiểm tra tệp chưa tồn tại, đọc cấu trúc và cấu hình, tạo hướng dẫn riêng cho HelpDesk. | Đề xuất giữ vì nêu đúng lệnh Gradle, vị trí mã/test và các ràng buộc. Chờ người làm bài xác nhận. | Trợ lý đọc lại AGENTS.md, đếm 378 từ và đối chiếu build.gradle. |
| 2 | Phân tích PDF đề số 03, lập kế hoạch và hỏi để thống nhất cách thực hiện. | Đọc đủ 12 trang, đối chiếu mã, chia các yêu cầu Intern/Fresher/Junior và chỉ ra chỗ dễ sai. | Người làm bài đã chọn Fresher chắc chắn trước, không giới hạn thời gian, triển khai rồi bàn giao cách kiểm chứng. | Đối chiếu các mục 3.4, 4.1, 4.2, 4.3 và 5 với mã hiện tại. |
| 3 | Triển khai và kiểm chứng sửa lỗi; đây là bước chia nhỏ từ yêu cầu thực hiện Intern/Fresher. | Viết ba test tái hiện B1/B2/B3, sửa sắp xếp, bảng chuyển trạng thái và thời điểm ghi resolvedAt. | Đề xuất giữ vì sửa đúng nguyên nhân với phạm vi nhỏ; chờ người làm bài tự chạy lại. | Trợ lý chạy ba test trên mã gốc: 3 thất bại; sau sửa, ba test này và hai smoke test đều xanh. |
| 4 | Hoàn thành tính năng Fresher theo đặc tả. | Thêm API phân công, SLA và thống kê; chuẩn hóa email, giữ đúng mã lỗi, đủ khóa thống kê. | Đề xuất giữ vì dùng lớp và thư viện có sẵn, không sửa lược đồ hay dữ liệu mẫu; chờ xác nhận. | Các test assign, sla, stats trong TicketApiTest chạy xanh bằng gradlew.bat test bootJar. |
| 5 | Viết test và bàn giao cách kiểm chứng các phần đã làm. | Bổ sung các ca tham số hóa, đồng hồ cố định cho SLA, giao dịch rollback để cô lập fixture. | Đề xuất giữ vì kiểm tra được trường hợp biên và không phụ thuộc ID mẫu hay thời điểm chạy; chờ xác nhận. | Báo cáo JUnit: TicketApiTest có 55 ca, TuKiemTraTest có 2 ca, tất cả 57 ca xanh; SHA-256 smoke test không đổi. |
| 6 | Cung cấp lệnh tự kiểm tra và giải thích đã làm gì, vì sao. | Tạo KIEM_CHUNG_FRESHER.md và script HTTP; phát hiện rồi sửa lỗi đọc mảng JSON trong bản script đầu. | Đề xuất giữ bản script đã sửa vì chạy được trên PowerShell hiện tại; người làm bài chưa tự xác nhận. | Trợ lý chạy JAR thật và scripts/verify-fresher.ps1: 35 kiểm tra PASS, kết thúc SUCCESS. |

Nhật ký được trợ lý tổng hợp từ phiên làm việc ngày 03/12/2026. Các bước chia nhỏ không phải trích dẫn nguyên văn nhiều câu hỏi của người làm bài. Kết quả lệnh ở trên do trợ lý chạy; người làm bài cần tự đọc, kiểm chứng và cập nhật quyết định giữ/sửa/bỏ trước khi nộp.

## 2. Lỗi đã sửa (Mục 4.1)

| Lỗi | Nguyên nhân (tệp, dòng) | Cách sửa | Test chứng minh |
|---|---|---|---|
| B1 | TicketService.java, dòng 38 bản gốc: cả createdAt và id dùng ascending(). | Chuyển cả hai sang descending(); vị trí hiện tại dòng 55. | searchOrdersByCreatedAtThenIdDescending: có ticket cùng thời gian để kiểm tra thứ tự id; đỏ trước sửa, xanh sau sửa. |
| B2 | TicketService.java, dòng 22 bản gốc: danh sách đích của OPEN chứa CLOSED. | Bỏ CLOSED khỏi nhánh OPEN; vị trí hiện tại dòng 27. | openTicketCannotBeClosedDirectly và 16 ca tham số hóa kiểm tra toàn bộ cặp trạng thái hợp lệ/không hợp lệ. |
| B3 | TicketService.java, dòng 65 bản gốc: điều kiện ghi thời gian là CLOSED. | Đổi điều kiện thành RESOLVED, giữ xóa thời gian khi IN_PROGRESS; đóng không ghi đè; vị trí hiện tại dòng 82–86. | resolvingTicketSetsResolvedAt và validStatusTransitionsSucceed kiểm tra ghi, xóa, giữ resolvedAt và lưu CSDL. |

Đường dẫn đầy đủ của service: `src/main/java/vn/rikkei/helpdesk/ticket/TicketService.java`. Test mới nằm tại `src/test/java/vn/rikkei/helpdesk/ticket/TicketApiTest.java`.

## 3. Tính năng AI POST /api/ai/triage (Mục 4.3)

### Prompt hệ thống bạn dùng (dán nguyên văn)

Chưa triển khai tầng Junior ở mốc bàn giao Intern/Fresher; chưa có prompt hệ thống của ứng dụng.

### Bạn xử lý thế nào khi mô hình trả sai định dạng, bịa dữ liệu, hoặc dịch vụ lỗi

Chưa triển khai. Sẽ thực hiện sau khi người làm bài kiểm chứng mốc Fresher, theo yêu cầu ưu tiên đã thống nhất.

### Một lần AI (trợ lý lập trình) gợi ý sai và bạn phát hiện ra

Ví dụ thực tế đang chờ người làm bài xác nhận: bản đầu của `scripts/verify-fresher.ps1` lấy trực tiếp kết quả `ConvertFrom-Json` trong hàm. Khi API SLA trả mảng, PowerShell giữ mảng thành một phần tử lồng, khiến script đọc hai ID thành chuỗi `1 2` và báo kiểm tra trạng thái thất bại. Trợ lý phát hiện khi chạy JAR qua HTTP thật, sửa hàm để xuất từng phần tử, chạy lại đạt 35 kiểm tra. Đây là lỗi trong script của trợ lý, không phải lỗi SLA. Người làm bài chưa tự chạy lại hoặc xác nhận ví dụ này; không coi đây là bằng chứng người làm bài đã tự phát hiện.

## 4. Mốc bàn giao Intern/Fresher

- Đã sửa B1/B2/B3 và triển khai ba API Mục 4.2.
- `gradlew.bat test bootJar`: thành công; 57 ca kiểm thử, 0 thất bại.
- Script kiểm chứng trên JAR thật với dữ liệu mẫu mới: 35 kiểm tra PASS.
- Không thêm thư viện, không sửa TuKiemTraTest.java, schema.sql hoặc data.sql.
- Hướng dẫn thao tác và kết quả mong đợi: `KIEM_CHUNG_FRESHER.md`.
- Thông tin cá nhân/repository còn trống; chưa có Git metadata để commit/push. Chưa xác nhận kết quả bộ chấm chính thức.
