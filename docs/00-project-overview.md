**ĐỀ TÀI ĐỒ ÁN**

# Hệ thống Quản trị Nguồn nhân lực & Workforce

*Tài liệu tổng quan phạm vi và định hướng xây dựng hệ thống*

## 1. Hệ thống này là gì, giải quyết bài toán gì

Đây không phải là một hệ thống dừng lại ở việc quản lý hồ sơ nhân viên theo kiểu thêm - sửa - xóa đơn thuần. Phần quản trị nhân sự truyền thống - hồ sơ, hợp đồng, chấm công, nghỉ phép, tiền lương - vẫn giữ vai trò là phần lõi, nhưng hệ thống được mở rộng thêm sang khía cạnh quản trị "workforce": cơ cấu tổ chức, vai trò của từng người trong tổ chức, việc phân bổ nhân sự vào các dự án, theo dõi hiệu suất và KPI, cùng các quy trình phê duyệt xuyên suốt toàn bộ vòng đời của một nhân viên trong công ty.

Mục tiêu đặt ra là mô phỏng đúng cách một doanh nghiệp thực sự vận hành công tác nhân sự: có cơ cấu tổ chức rõ ràng, có quy trình phê duyệt nhiều bước cho những thay đổi quan trọng, có cơ chế phân bổ người vào công việc cụ thể, và có cách đo lường hiệu suất - chứ không chỉ đơn giản là một tập hợp các form nhập liệu.

## 2. Phạm vi doanh nghiệp: một doanh nghiệp cụ thể

Hệ thống được xác định xây dựng để phục vụ cho một doanh nghiệp cụ thể, đi sâu vào cơ cấu tổ chức, chính sách nội bộ, quy trình phê duyệt và các quy tắc riêng của doanh nghiệp đó, thay vì hướng tới trở thành một nền tảng dùng chung cho nhiều doanh nghiệp khác nhau. Lựa chọn này xuất phát từ hai lý do chính: nghiệp vụ sẽ được khai thác sâu và sát với thực tế hơn, đồng thời phần AI trong hệ thống cũng có nền tảng (grounding) tốt hơn khi dựa trên một bộ chính sách rõ ràng, thay vì phải tổng quát hóa để phù hợp với nhiều doanh nghiệp cùng lúc.

Mô hình multi-tenant - tức nhiều doanh nghiệp cùng sử dụng chung một nền tảng, với dữ liệu được tách biệt và cấu hình riêng theo từng doanh nghiệp - vẫn được xem là một hướng mở rộng hợp lý về lâu dài, nhưng không nằm trong phạm vi triển khai của đồ án hiện tại.

## 3. Phạm vi hướng đến

Hệ thống hướng tới phục vụ một doanh nghiệp có cơ cấu tổ chức tương đối chuẩn theo mô hình công ty → phòng ban/team → nhân viên, có nhiều dự án chạy song song và nhân sự được phân bổ qua lại giữa các dự án đó.

Đồ án sẽ không mở rộng sang những nghiệp vụ đòi hỏi tuân thủ pháp lý sâu, ví dụ như khai thuế hay bảo hiểm xã hội thật, hoặc tích hợp với thiết bị chấm công vật lý. Hệ thống cũng không hướng tới trở thành một công cụ quản lý dự án đầy đủ kiểu Jira, và ở giai đoạn đầu sẽ chưa xây dựng thành một hệ thống tuyển dụng (ATS) hoàn chỉnh.

Nội dung cụ thể của các chính sách nội bộ - như số ngày phép, cách tính lương, số cấp phê duyệt - cũng như các quy định liên quan đến thuế và bảo hiểm xã hội, hiện vẫn chưa được xác định và sẽ được làm rõ ở giai đoạn thu thập yêu cầu chi tiết sau này. Bản thân hệ thống chỉ dừng lại ở việc quản lý và cấu hình chính sách, chứ không tự đưa ra nội dung chính sách hay các quy định thuế thực tế.

### 3.1. Nhóm tính năng lõi (core)

- Xác thực và phân quyền theo vai trò.

- **Quản lý doanh nghiệp/cơ cấu tổ chức:** phòng ban, team, chức vụ.

- **Hồ sơ và vòng đời nhân viên:** hợp đồng, điều chuyển, thăng chức, lịch sử công tác.

- **Chấm công:** check-in/check-out, tổng hợp giờ công theo ngày và theo tháng, phân loại đi trễ/về sớm/vắng mặt, làm nền tảng để tính lương và làm dữ liệu đầu vào cho phần phân tích workload sau này. Hệ thống đang tham khảo thêm phương án chấm công bằng nhận diện khuôn mặt - hướng này chưa chốt và chưa chắc sẽ triển khai - theo một trong hai cách: sử dụng API nhận diện khuôn mặt có sẵn, hoặc tự phát triển dựa trên các thư viện như DeepFace, InsightFace hoặc OpenCV.

- **Nghỉ phép:** tạo đơn theo từng loại nghỉ, đơn đi qua quy trình phê duyệt nhiều bước, sau khi được duyệt sẽ trừ vào số ngày phép còn lại và phản ánh vào bảng công.

- **Tiền lương/bảng lương:** cấu hình cách tính lương, chạy lương theo từng kỳ dựa trên dữ liệu chấm công và nghỉ phép, chốt bảng lương, và cho phép nhân viên xem lại phiếu lương của chính mình.

- Quản lý project, thành viên project, vai trò trong project, và việc phân bổ nhân sự vào project.

- **KPI/OKR và đánh giá hiệu suất ở mức cơ bản:** có kỳ đánh giá theo mốc thời gian, nhân viên tự đánh giá bản thân, quản lý đánh giá lại, kết quả đánh giá gắn với KPI/mục tiêu đã đặt ra trong kỳ đó.

- Notification, approval workflow, và audit/history cho các thay đổi quan trọng.

- Dashboard và báo cáo tổng hợp.

### 3.2. Nhóm tính năng mở rộng (dự kiến, triển khai sau khi phần lõi ổn định)

- **Task/worklog:** ở mức đủ để phục vụ việc nhìn nhận workload và hiệu suất, không hướng tới trở thành một phần mềm quản lý task hoàn chỉnh.

- Skill/competency và theo dõi quá trình đào tạo, phát triển nhân viên.

- **Recruitment/onboarding/offboarding:** nếu triển khai, chỉ ở mức vừa đủ để khép kín vòng đời nhân viên, không phải một hệ thống ATS đầy đủ.

## 4. Actor và cách mỗi actor sử dụng hệ thống

- **Admin:** cấu hình hệ thống, thiết lập cơ cấu tổ chức, và phân quyền cho người dùng.

- **HR:** vận hành nghiệp vụ nhân sự trên toàn công ty, bao gồm hồ sơ, hợp đồng, lương, và các quy trình phê duyệt liên quan đến thay đổi nhân sự.

- **Manager:** duyệt các đề xuất từ nhân viên thuộc quyền quản lý của mình, theo dõi hiệu suất và khối lượng công việc của đội, đồng thời tham gia vào việc phân bổ nhân sự cho các project.

- **Employee:** tự phục vụ bản thân - xem và cập nhật hồ sơ, chấm công, xin nghỉ, theo dõi lương và KPI cá nhân, xem mình hiện đang tham gia vào project nào.

Ngoài các vai trò trên, hệ thống có thể có thêm những vai trò nghiệp vụ như Project Manager, Team Lead, hay Department Manager. Đây là các vai trò gắn với tổ chức hoặc với từng project cụ thể, và không mặc định trùng với system role dùng để phân quyền trong hệ thống - nói cách khác, một người hoàn toàn có thể vừa mang vai trò Employee trong hồ sơ nhân sự, vừa là Project Manager trong một project cụ thể nào đó.

## 5. Từ phía người dùng: được làm gì, được xem những thông tin gì

Người dùng không chỉ đơn thuần nhập liệu và xem lại thông tin. Họ là người khởi tạo các yêu cầu - xin nghỉ, đề xuất điều chuyển, đề xuất phân bổ nhân sự vào project - và có thể theo dõi được yêu cầu của mình đang ở bước nào, ai đang là người cần duyệt tiếp theo, và kết quả cuối cùng ra sao.

Manager là người duyệt hoặc từ chối các đề xuất, kèm theo ghi chú giải thích lý do; người tạo yêu cầu sau đó sẽ nhận được thông báo về kết quả xử lý.

Các dữ liệu tổng hợp như bảng công, báo cáo hiệu suất hay chi phí lương được hiển thị theo đúng phạm vi tương ứng với từng vai trò: Manager chỉ nhìn thấy dữ liệu của đội mình quản lý, HR nhìn thấy dữ liệu của toàn công ty, còn Employee chỉ nhìn thấy dữ liệu của riêng cá nhân mình.

## 6. Từ phía hệ thống: business workflow

Phần lớn các nghiệp vụ chính trong hệ thống không đơn giản là thao tác "tạo - sửa - xóa" trên một bản ghi, mà là một quy trình đi qua nhiều trạng thái và có sự tham gia của nhiều actor khác nhau.

Ví dụ điển hình là đơn xin nghỉ phép: đơn đi từ trạng thái *"chờ duyệt"* qua Manager, tùy theo loại nghỉ hoặc số ngày nghỉ mà có thể phát sinh thêm bước duyệt của HR, sau đó mới chuyển sang trạng thái *"đã duyệt"* và được phản ánh vào bảng công.

Một ví dụ khác là đề xuất điều chuyển hoặc thăng chức: đề xuất này đi qua Manager hiện tại của nhân viên, sau đó được HR xác nhận, và chỉ khi đó mới được cập nhật chính thức vào hồ sơ cũng như lịch sử công tác của nhân viên.

Việc phân bổ nhân sự vào một project cũng không phải là một thao tác gán đơn phương, mà thường cần có sự đồng thuận giữa Department Manager - người "sở hữu" nhân sự - và Project Manager - người đang cần nhân sự đó.

Xuyên suốt các quy trình này, hệ thống lưu lại lịch sử của những thay đổi quan trọng dưới dạng audit/history, để có thể trả lời được các câu hỏi kiểu như: việc này ai là người duyệt, được duyệt vào lúc nào, và dữ liệu trước khi thay đổi là gì.

## 7. Ghi chú về hướng mở rộng dài hạn (ngoài phạm vi đồ án)

Nếu sau này hệ thống được phát triển thành một nền tảng multi-tenant, phần dễ giữ chung cho nhiều doanh nghiệp sẽ là mô hình nghiệp vụ cốt lõi: hồ sơ nhân viên, project, approval workflow, KPI/OKR. Ngược lại, phần cần được cấu hình riêng theo từng doanh nghiệp sẽ bao gồm số ngày phép, số cấp phê duyệt, cơ cấu phòng ban cụ thể, và một số quy tắc tính lương. Hướng đi này hiện không thuộc phạm vi triển khai của đồ án.

## 8. AI trong hệ thống (định hướng mở rộng, chưa bắt buộc triển khai hết)

AI trong hệ thống được thiết kế để gắn trực tiếp vào dữ liệu và chính sách nghiệp vụ thực tế, chứ không phải là một chatbot hỏi đáp tách rời khỏi hệ thống. Các hướng ứng dụng dự kiến bao gồm:

- **Tra cứu và giải thích chính sách nội bộ:** trả lời các câu hỏi về quy định nghỉ phép, quy chế lương, hay quy trình phê duyệt, dựa trên chính sách nội bộ đã được cấu hình sẵn trong hệ thống.

- **Hỏi đáp trên dữ liệu mà người dùng có quyền truy cập:** Employee có thể hỏi về công, phép, lương của chính mình; Manager hoặc HR có thể hỏi về tình trạng của đội nhóm hay các yêu cầu đang chờ duyệt.

- **Phân tích workforce/performance:** tổng hợp insight từ dữ liệu chấm công, nghỉ phép, workload, project và KPI - ví dụ như chỉ ra đội nào đang quá tải, hoặc ai có nguy cơ chậm tiến độ.

- **Đề xuất phân bổ nhân sự cho project:** dựa trên skill, kinh nghiệm, workload hiện tại và availability của từng người, nhằm hỗ trợ Manager hoặc Project Manager ra quyết định.

Bên cạnh các hướng trên, những ứng dụng khác như hỗ trợ soạn nội dung hay tóm tắt vẫn có thể được cân nhắc thêm nếu phù hợp, nhưng hiện mới ở mức dự kiến.

**Nguyên tắc xuyên suốt:** AI trong hệ thống chỉ đóng vai trò tra cứu, phân tích, giải thích và đề xuất - không tự ý thay đổi dữ liệu nghiệp vụ quan trọng, cũng không thay thế approval workflow. Mọi quyết định cuối cùng luôn phải đi qua đúng quy trình nghiệp vụ đã được thiết lập trong hệ thống.
