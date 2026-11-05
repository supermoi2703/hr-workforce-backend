-- Bộ máy duyệt 1.6.1 (docs/de-xuat/to-chuc-va-luat-duyet.md mục 3, câu 6). Hướng dẫn: modules/approval/README.md.
--
--  * subject_employee_id: "người được đề xuất" (phân bổ An do PM tạo, điều chuyển An do HR tạo). Người duyệt và chuỗi
--    đẩy lên tính theo người này; luật không tự duyệt vẫn so với người tạo. Để trống khi gửi = người tạo.
--  * office_id đổi nghĩa: văn phòng của NGƯỜI ĐƯỢC ĐỀ XUẤT lúc gửi (trước đây: người tạo). Đơn cũ có người được đề xuất
--    là người tạo nên không phải sửa dữ liệu.
--  * ESCALATED_SUBJECT_IS_APPROVER: người được đề xuất nằm trong bước (vd HR được điều chuyển, bước OFFICE_HR).
--  * REASSIGNED: bước đang chờ được giao lại vì người duyệt bị khóa tài khoản / thôi làm trưởng đơn vị (C12).

ALTER TABLE approval_requests
    ADD COLUMN subject_employee_id uuid,
    ADD CONSTRAINT fk_approval_requests_subject FOREIGN KEY (subject_employee_id) REFERENCES employees (id);

UPDATE approval_requests
SET subject_employee_id = requester_employee_id
WHERE subject_employee_id IS NULL;

COMMENT ON COLUMN approval_requests.office_id IS 'Văn phòng của người được đề xuất lúc gửi';

CREATE INDEX idx_approval_requests_subject ON approval_requests (subject_employee_id);

ALTER TABLE approval_step_approvers
    DROP CONSTRAINT ck_approval_step_approvers_assignment,
    ADD CONSTRAINT ck_approval_step_approvers_assignment CHECK (assignment IN
        ('RULE', 'ESCALATED_REQUESTER_IS_APPROVER', 'ESCALATED_SUBJECT_IS_APPROVER', 'ESCALATED_NO_APPROVER',
         'REQUESTER_PRE_APPROVED'));

-- Đổi trưởng đơn vị: tìm các bước đang chờ người trưởng cũ
CREATE INDEX idx_approval_step_approvers_employee ON approval_step_approvers (approver_employee_id, decision);

ALTER TABLE approval_history
    DROP CONSTRAINT ck_approval_history_action,
    ADD CONSTRAINT ck_approval_history_action CHECK (action IN ('SUBMITTED', 'STEP_STARTED', 'ESCALATED', 'APPROVED',
                                                                'REJECTED', 'STEP_COMPLETED', 'WITHDRAWN', 'COMPLETED',
                                                                'REASSIGNED'));
