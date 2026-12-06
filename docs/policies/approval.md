# Quy định phê duyệt yêu cầu

> Chính sách giả định của công ty cho đồ án (docs/04 mục 4.4, phần của Cường).
> Viết cho nhân viên đọc và để trợ lý hỏi đáp chính sách (AI-2) trích dẫn.
> Hệ thống thực hiện các quy định này ở module `approval` (xem `src/main/java/.../modules/approval/README.md`).
> Con số nào là **tham số** thì ghi kèm tên tham số: HR thay đổi được theo ngày hiệu lực và theo văn phòng, nên con số thực tế có thể khác giá trị mặc định ghi ở đây.

## 1. Những yêu cầu cần phê duyệt

Các yêu cầu sau đi qua cùng một quy trình phê duyệt:
- Đơn nghỉ phép, và yêu cầu hủy đơn nghỉ đã được duyệt.
- Đăng ký làm việc từ xa (WFH), và yêu cầu hủy đơn WFH đã được duyệt.
- Đổi giờ làm (đổi ca).
- Giải trình chấm công (quên chấm, đi muộn, về sớm có lý do).
- Đề xuất phân bổ nhân sự vào dự án.
- Điều chuyển nhân sự.
- Điều chỉnh lương.

Điều kiện để **được gửi** yêu cầu (ví dụ phải xin nghỉ trước bao nhiêu ngày, được xin bù tối đa bao nhiêu ngày, mỗi tuần được WFH mấy ngày) do quy định riêng của từng loại đặt ra. Xem `leave.md`, `remote-work.md`, `attendance.md`, `flexible-hours.md` và `office.md`.

## 2. Ai duyệt

Mỗi yêu cầu có thể gồm **một hoặc nhiều bước duyệt**, làm lần lượt: bước sau chỉ bắt đầu khi bước trước đã duyệt xong. Người duyệt của mỗi bước được xác định **lúc bước đó bắt đầu**. Nếu sau đó sơ đồ tổ chức thay đổi, người duyệt của yêu cầu đang chờ vẫn giữ nguyên.

### 2.1. Đơn nghỉ phép
- **Bước 1:** quản lý trực tiếp duyệt.
  - Thành viên team: quản lý trực tiếp là trưởng team.
  - Trưởng team, hoặc người không thuộc team nào: quản lý trực tiếp là trưởng phòng.
- **Bước 2 (chỉ áp dụng với đơn nghỉ dài):** đơn nghỉ **từ 3 ngày trở lên** cần thêm **HR văn phòng** duyệt sau quản lý.
  - Con số 3 là tham số `approval.leave_hr_step_min_days`. Mỗi văn phòng có thể đặt khác.
  - Ngưỡng được tính theo quy định đang có hiệu lực vào **ngày bắt đầu nghỉ**.

### 2.2. Đề xuất phân bổ dự án
- **Trưởng phòng của nhân viên** và **PM của dự án** cùng duyệt, và cần **cả hai** đồng ý.
- Nếu chính PM là người tạo đề xuất thì việc tạo đề xuất được coi là PM đã đồng ý. Khi đó chỉ còn trưởng phòng phải duyệt.
- **PM đồng thời là trưởng phòng của nhân viên:**
  - Phân bổ **người khác** (ví dụ Chi phân bổ An): Chi giữ cả hai vai và đã đồng ý bằng việc tạo đề xuất, nên đề xuất được **duyệt ngay**. Dòng thời gian ghi rõ Chi đồng ý cho cả hai phía.
  - Phân bổ **chính mình** (Chi tự đưa mình vào dự án): phía nhân sự phải do **cấp trên của Chi** (giám đốc) duyệt, vì không ai tự quyết việc dùng thời gian của chính mình.
- Người duyệt được tìm theo **nhân viên được phân bổ**, không theo người tạo đề xuất. Ví dụ PM ở Đà Nẵng xin An ở Hà Nội: HR Hà Nội và cấp trên của An là người liên quan.

### 2.2a. Điều chuyển nhân sự
Điều chuyển là đổi văn phòng, phòng ban, team hoặc chức vụ của một nhân viên đang làm việc. Quản lý của người đó hoặc HR tạo đề xuất (người chưa nhận việc thì HR sửa hồ sơ trực tiếp). Mỗi đề xuất có **ngày hiệu lực** từ hôm nay trở đi và **lý do**.
- **Bước 1** tùy loại thay đổi:
  - **Đổi phòng ban:** cần **cả** quản lý hiện tại của người đó **và** trưởng phòng nơi đến (phòng chưa có trưởng thì giám đốc). Bên nào tạo đề xuất thì coi như bên đó đã đồng ý.
  - **Đổi team trong cùng phòng:** trưởng phòng duyệt.
  - **Chỉ đổi văn phòng hoặc chức vụ:** quản lý trực tiếp duyệt.
- **Bước 2:** HR của văn phòng hiện tại xác nhận. HR tạo đề xuất thì bước này coi như đã xong.
- **Hồ sơ chỉ đổi khi tới ngày hiệu lực**, không đổi ngay lúc duyệt xong. Đến ngày đó quản lý trực tiếp, đơn nghỉ và bảng công của người đó đi theo đơn vị mới. Đã tới ngày lúc duyệt xong thì hồ sơ đổi ngay.
- Mỗi nhân viên chỉ có **một** đề xuất điều chuyển đang chạy. Không tự đề xuất cho chính mình.
- Đề xuất đã duyệt mà chưa tới ngày hiệu lực thì HR **hủy** được. Nhân viên nghỉ việc thì đề xuất đang chờ bị rút, đề xuất đã duyệt bị hủy. Đơn vị đích không còn dùng tới ngày hiệu lực thì đề xuất bị hủy kèm lý do.
- Các lần điều chuyển được giữ lại làm **lịch sử công tác** của nhân viên.

### 2.3. Người theo dõi
Một yêu cầu có thể có **người theo dõi**. Người theo dõi nhận thông báo và xem được yêu cầu, nhưng **không duyệt**.

Hiện chỉ **đề xuất phân bổ** vào dự án có người theo dõi: nhân viên được đề xuất và sếp trực tiếp của họ. Đơn nghỉ, WFH, điều chuyển chưa có người theo dõi (PM chưa được báo khi người trong dự án xin nghỉ).

## 3. Không ai tự duyệt yêu cầu của chính mình

Nếu người tạo yêu cầu lại là người duyệt của một bước (ví dụ HR tự xin nghỉ ở bước "HR văn phòng"), hệ thống **không** cho người đó tự duyệt. Thay vào đó, yêu cầu được chuyển cho **cấp trên** theo thứ tự:

1. Quản lý trực tiếp của người được đề xuất (với đơn của chính mình: người tạo).
2. Trưởng phòng của người đó.
3. HR khác cùng văn phòng với người đó.
4. HR ở văn phòng khác.
5. Quản trị hệ thống (Admin).

Hệ thống lấy **mức đầu tiên có người**. Nếu mức đó có nhiều người (ví dụ nhiều HR cùng văn phòng) thì tất cả cùng nhận yêu cầu, và **chỉ cần một người** duyệt.

Ngoại lệ duy nhất là trường hợp ở mục 2.2: PM tạo đề xuất phân bổ cho chính dự án của mình.

**Người được đề xuất** (ví dụ nhân viên được điều chuyển) cũng **không duyệt** yêu cầu về chính mình, kể cả khi người đó là HR của văn phòng.

**Không bỏ qua người phải duyệt:** nếu một người bắt buộc phải đồng ý (ví dụ trưởng phòng trong đề xuất phân bổ) không có tài khoản đang hoạt động, yêu cầu được chuyển lên cấp trên thay cho người đó. Yêu cầu không bao giờ được duyệt xong khi còn thiếu một phía.

Dòng thời gian của yêu cầu ghi rõ việc chuyển lên cấp trên và lý do.

## 4. Khi không tìm được người duyệt

Nếu một bước không tìm được ai (ví dụ nhân viên chưa có quản lý trong sơ đồ tổ chức), yêu cầu được chuyển lên theo đúng thứ tự ở mục 3. Yêu cầu không bao giờ bị kẹt vì thiếu người duyệt.

## 5. Duyệt và từ chối

- Một bước có nhiều người duyệt sẽ theo một trong hai cách:
  - **chỉ cần một người** đồng ý (ví dụ nhiều HR cùng văn phòng);
  - **cần tất cả** đồng ý (ví dụ phân bổ dự án cần cả trưởng phòng và PM).
- **Chỉ cần một người từ chối là cả yêu cầu bị từ chối.** Các bước còn lại bị hủy.
- **Từ chối bắt buộc ghi lý do.** Duyệt thì ghi chú là không bắt buộc.
- Mỗi người chỉ quyết định **một lần** cho một bước, và không sửa được quyết định đã đưa ra.
- Khi bước cuối cùng được duyệt, thay đổi được áp dụng ngay, ví dụ trừ ngày phép, tính lại bảng công hoặc ghi phân bổ. Khi bị từ chối hoặc rút, số phép đang tạm giữ được trả lại.

## 6. Rút và hủy yêu cầu

- Người tạo được **rút** yêu cầu khi yêu cầu **chưa duyệt xong**. Rút thì không cần ai duyệt.
- Yêu cầu **đã duyệt xong** không rút được. Muốn hủy (ví dụ hủy đơn nghỉ đã duyệt) thì gửi một **yêu cầu hủy mới**, và yêu cầu này được duyệt như bình thường.
- Yêu cầu đang chờ **không sửa được**. Muốn sửa thì rút yêu cầu cũ rồi gửi lại.
- Mỗi đơn chỉ có **một** yêu cầu đang chờ duyệt tại một thời điểm.

## 7. Ai được xem yêu cầu

- Người tạo yêu cầu.
- Người duyệt ở bất kỳ bước nào của yêu cầu.
- Người theo dõi.
- HR văn phòng: xem được yêu cầu do nhân viên cùng văn phòng tạo, hoặc về nhân viên cùng văn phòng.
- HR toàn công ty và Admin: xem được mọi yêu cầu.

Những người khác không thấy yêu cầu. Người được đề xuất (ví dụ nhân viên được điều chuyển) chỉ thấy yêu cầu khi được thêm làm người theo dõi.

## 7a. Khi người duyệt không còn duyệt được

Yêu cầu đang chờ **giữ nguyên người duyệt đã giao**, kể cả khi sơ đồ tổ chức thay đổi. Chỉ có các trường hợp sau yêu cầu được **tự giao lại** cho người khác theo sơ đồ tổ chức hiện tại:
- Tài khoản của người duyệt bị khóa hoặc vô hiệu hóa (ví dụ người đó nghỉ việc).
- Người duyệt thôi làm trưởng phòng hoặc trưởng team. Trưởng mới nhận yêu cầu.
- Người được đề xuất (người xin nghỉ, người được điều chuyển) đổi đơn vị. Quản lý mới nhận yêu cầu.
- Người duyệt được điều chuyển nên không còn là quản lý của người xin nữa.

Dòng thời gian ghi rõ việc giao lại và lý do. Ai đã duyệt rồi thì quyết định của họ được giữ.

## 8. Chưa áp dụng

- Ủy quyền duyệt khi người duyệt vắng mặt.
- Tự chuyển lên cấp trên khi quá hạn mà chưa ai duyệt.

Hiện tại, nếu người duyệt nghỉ dài ngày sau khi đã nhận yêu cầu, người tạo nên rút yêu cầu rồi gửi lại sau, hoặc liên hệ HR.

---

## 9. Kịch bản phê duyệt

Các kịch bản dưới đây dùng làm mẫu cho kiểm thử và demo. Hệ thống có test tự động tương ứng trong `ApprovalServiceIntegrationTest` và `ApproverEscalationIntegrationTest`.

**KB1. Một bước, được duyệt.**
- **Tình huống:** An (nhân viên) xin nghỉ 1 ngày.
- **Diễn biến:** đơn tới quản lý trực tiếp là Bình. Bình duyệt.
- **Kết quả:** đơn **được duyệt**, ngày phép của An bị trừ.

**KB2. Hai bước tuần tự.**
- **Tình huống:** An xin nghỉ 4 ngày (từ 3 ngày trở lên).
- **Diễn biến:**
  - Bước 1: Bình (quản lý) duyệt. Trong lúc này HR **chưa** thấy đơn trong hộp việc.
  - Khi Bình duyệt xong, đơn chuyển sang bước 2 cho HR văn phòng. HR duyệt.
- **Kết quả:** đơn **được duyệt**.

**KB3. Hai người cùng duyệt, cần cả hai.**
- **Tình huống:** đề xuất đưa An vào dự án X.
- **Diễn biến:** trưởng phòng đồng ý trước, đề xuất **vẫn đang chờ**. PM đồng ý sau.
- **Kết quả:** đề xuất **được duyệt**.

**KB3b. Nhiều người, chỉ cần một.**
- **Tình huống:** bước "HR văn phòng" có 2 HR.
- **Diễn biến:** một HR duyệt.
- **Kết quả:** bước hoàn tất. HR còn lại không cần quyết định nữa.

**KB4. Một người từ chối.**
- **Tình huống:** An xin nghỉ 4 ngày.
- **Diễn biến:** Bình từ chối với lý do "dự án đang gấp".
- **Kết quả:** đơn **bị từ chối** ngay, bước HR bị hủy. An thấy lý do, phép tạm giữ được trả lại.

**KB5. Không tìm được người duyệt.**
- **Tình huống:** nhân viên chưa có quản lý trong sơ đồ tổ chức.
- **Diễn biến:** bước "quản lý trực tiếp" được chuyển cho HR văn phòng. Một HR duyệt.
- **Kết quả:** đơn **được duyệt**. Dòng thời gian ghi "chuyển lên cấp trên: không có người duyệt".

**KB6. Hai người bấm duyệt cùng lúc.**
- **Tình huống:** trưởng phòng và PM bấm "Duyệt" cùng một lúc.
- **Kết quả:**
  - Cả hai quyết định đều được ghi nhận, không ai ghi đè lên ai.
  - Đề xuất được duyệt **đúng một lần**: phân bổ chỉ được ghi một lần, thông báo chỉ gửi một lần.
  - Nếu bước chỉ cần một người: người bấm sau nhận thông báo "yêu cầu đã được xử lý".

**KB7. Rút yêu cầu.**
- **Tình huống:** An gửi đơn nghỉ rồi đổi kế hoạch khi Bình chưa duyệt.
- **Diễn biến:** An rút đơn.
- **Kết quả:** đơn chuyển sang **đã rút**, biến mất khỏi hộp việc của Bình, phép tạm giữ được trả lại.

**KB8. HR tự xin nghỉ.**
- **Tình huống:** Chi (HR Đà Nẵng) xin nghỉ, đơn có bước "HR văn phòng".
- **Diễn biến:** Chi không tự duyệt được. Bước này chuyển cho HR Đà Nẵng khác.
  - Nếu Đà Nẵng không còn HR nào: chuyển cho HR văn phòng khác.
  - Nếu cả công ty không còn HR nào: chuyển cho Admin.
- **Kết quả:** đơn được người khác duyệt.

**KB9. PM tạo đề xuất phân bổ.**
- **Tình huống:** PM tạo đề xuất đưa An vào dự án của chính PM.
- **Diễn biến:** PM được ghi nhận là đã đồng ý ngay khi tạo. Trưởng phòng duyệt.
- **Kết quả:** đề xuất **được duyệt**.

**KB10. Điều chuyển sang phòng khác.**
- **Tình huống:** Bình (trưởng team Backend, phòng PTPM) đề xuất chuyển An sang phòng Kinh doanh từ 01/12.
- **Diễn biến:**
  - Bình là quản lý hiện tại của An nên đã đồng ý bằng việc tạo đề xuất. Dũng (trưởng phòng Kinh doanh) phải duyệt.
  - Sau đó HR văn phòng xác nhận.
- **Kết quả:** đề xuất **được duyệt** nhưng hồ sơ của An vẫn ở PTPM. Đến 01/12 hồ sơ chuyển sang Kinh doanh, và đơn nghỉ An đang gửi dở cũng chuyển sang quản lý mới.
