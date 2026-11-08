-- 1.8: gắn dòng audit với nhân viên mà nó nói về, để tab "Lịch sử" trong hồ sơ gộp được hồ sơ, hợp đồng, tài khoản, đơn.
-- Không FK như các cột khác của bảng: bản ghi audit phải còn nguyên dù dữ liệu gốc đổi hoặc bị xóa.

ALTER TABLE audit_logs
    ADD COLUMN subject_employee_id uuid;

CREATE INDEX idx_audit_logs_subject_employee ON audit_logs (subject_employee_id, created_at DESC)
    WHERE subject_employee_id IS NOT NULL;

-- ===== Điền dữ liệu cũ =====
-- Hồ sơ, kỹ năng: đối tượng chính là nhân viên
UPDATE audit_logs
SET subject_employee_id = target_id::uuid
WHERE target_type = 'EMPLOYEE'
  AND target_id ~* '^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$';

-- Hợp đồng: dòng CONTRACT_CREATED có employeeId, nên lấy được cả hợp đồng đã xóa
UPDATE audit_logs a
SET subject_employee_id = (created.metadata ->> 'employeeId')::uuid
FROM audit_logs created
WHERE a.target_type = 'CONTRACT'
  AND created.target_type = 'CONTRACT'
  AND created.action = 'CONTRACT_CREATED'
  AND created.target_id = a.target_id
  AND created.metadata ? 'employeeId';

UPDATE audit_logs a
SET subject_employee_id = c.employee_id
FROM employment_contracts c
WHERE a.target_type = 'CONTRACT'
  AND a.subject_employee_id IS NULL
  AND a.target_id = c.id::text;

-- Đơn duyệt: người được đề xuất, không có thì người tạo đơn
UPDATE audit_logs a
SET subject_employee_id = COALESCE(r.subject_employee_id, r.requester_employee_id)
FROM approval_requests r
WHERE a.target_type = 'APPROVAL_REQUEST'
  AND a.target_id = r.id::text;

-- Tài khoản: chỉ thao tác quản trị. Log đăng nhập và USER_UPDATED không thuộc lịch sử hồ sơ
UPDATE audit_logs a
SET subject_employee_id = u.employee_id
FROM users u
WHERE a.target_type = 'USER'
  AND a.action IN ('USER_CREATED', 'USER_LOCKED', 'USER_UNLOCKED', 'USER_DISABLED', 'USER_ENABLED',
                   'USER_ROLES_CHANGED', 'USER_LINKED_TO_EMPLOYEE')
  AND a.target_id = u.id::text;

-- ===== Chỉ ghi thêm: chặn UPDATE ở tầng DB =====
-- Tạo sau bước điền dữ liệu. DELETE vẫn được vì AuditCleanupJob xóa dòng quá hạn.
CREATE FUNCTION audit_logs_reject_update() RETURNS trigger AS
$$
BEGIN
    RAISE EXCEPTION 'audit_logs is append-only';
END;
$$ LANGUAGE plpgsql;

CREATE TRIGGER trg_audit_logs_no_update
    BEFORE UPDATE
    ON audit_logs
    FOR EACH ROW
EXECUTE FUNCTION audit_logs_reject_update();
