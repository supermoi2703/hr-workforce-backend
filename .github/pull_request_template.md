<!--
Tiêu đề PR theo Conventional Commits, vd: feat(leave): thêm luồng duyệt đơn nghỉ
Mục nào không liên quan thì ghi "N/A", đừng xóa. Quy trình: docs/02-quy-trinh-git.md, docs/03-quy-trinh-su-dung-ai-agent.md
-->

## Mô tả
- **Làm gì / tại sao:**
- **Mã việc** (docs/04, vd `1.6`):
- **Ảnh hưởng domain khác:**

## Ảnh hưởng hàm dùng chung (bắt buộc)
<!-- Service / DTO / endpoint mà module khác đang dùng: CurrentUserProvider, DataScopeService, EmployeeQueryService,
     PolicySettings, ApprovalService, AuditService, OrgQueryService... (docs/07 phần B) -->
- [ ] Không đổi gì mà module khác đang dùng
- [ ] Có đổi: _ghi rõ thay đổi gì_. Đã báo: _ai_

## Cách test
- [ ] `./mvnw clean test` xanh (dùng `clean`: biên dịch tăng dần từng để lại class cũ)
- **Các bước test tay / Postman** (kể cả thử với vai trò **không đủ quyền**):
- **Ảnh chụp màn hình** (PR có giao diện):

## Checklist
- [ ] Code đúng module và subpackage (docs/01). Không gọi repository / entity của module khác
- [ ] Endpoint mới có `@PreAuthorize` hoặc kiểm tra quyền; đã thử với vai trò thiếu quyền
- [ ] Lỗi đi qua `BusinessException` / `ErrorCode`, không lộ stack trace. Endpoint mới có Swagger
- [ ] Test có nhánh lỗi (dữ liệu sai, không đủ quyền, dữ liệu biên), không chỉ nhánh thành công
- [ ] Không có secret, `application.yaml`, chuỗi kết nối hay dữ liệu cá nhân thật. Log không ghi mật khẩu / token / lương
- [ ] Không viết cứng ngưỡng nghiệp vụ (số ngày, %, giới hạn): đọc qua `PolicySettings`

## Migration (nếu có)
- [ ] Tên theo C1: `V<yyyyMMdd>_<n>__mo_ta.sql`
- [ ] Không sửa migration đã merge / đã chạy trên môi trường chung
- [ ] Permission mới đã gán cho `ADMIN`; gán cho `HR` thì gán cả `HR_COMPANY`
- [ ] Bảng mới đã vẽ vào ERD ở `docs/07-bang-va-ham-dung-chung.md` (`ErdDocumentationTest` kiểm tra)

## Dùng AI agent (docs/03 mục 5)
- [ ] Không dùng / chỉ gợi ý từng dòng
- [ ] Phần lớn logic do AI sinh: _ghi phần nào, đã đọc lại và chỉnh theo quy tắc nghiệp vụ ở đâu_
- [ ] Đã chạy `/code-review` và `/security-review` (nếu dùng Claude Code)
