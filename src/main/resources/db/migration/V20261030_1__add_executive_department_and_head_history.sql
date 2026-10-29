-- Cơ cấu tổ chức (1.3 phần 2): Ban Giám đốc và lịch sử trưởng đơn vị.
-- Lý do và cách đổi: docs/de-xuat/to-chuc-va-luat-duyet.md (mục 2, mục 6 câu 10).

-- Ban Giám đốc: một phòng ban đặc biệt ở cấp cao nhất. Trưởng phòng này (giám đốc) là quản lý trực tiếp của trưởng các
-- phòng khác; thành viên (phó giám đốc, trợ lý) có quản lý là giám đốc. Tối đa MỘT phòng được đánh dấu.
ALTER TABLE departments
    ADD COLUMN is_executive boolean NOT NULL DEFAULT false;

CREATE UNIQUE INDEX uk_departments_single_executive ON departments (is_executive) WHERE is_executive;

-- Lịch sử trưởng phòng / trưởng team: ai giữ từ ngày nào đến ngày nào (KPI, báo cáo theo kỳ: "tháng 9 ai là trưởng
-- phòng"). Người đang giữ vẫn đọc ở departments.head_employee_id / teams.lead_employee_id; bảng này được ghi khi gán qua
-- API. Ngày theo giờ Việt Nam. valid_to là ngày cuối cùng còn giữ (tính cả ngày đó); null = đang giữ.
CREATE TABLE org_unit_head_history
(
    id          uuid PRIMARY KEY     DEFAULT uuidv7(),
    unit_type   varchar(20) NOT NULL,
    unit_id     uuid        NOT NULL, -- departments.id hoặc teams.id theo unit_type, nên không có FK
    employee_id uuid        NOT NULL, -- employees.id; FK thêm cùng đợt FK employees → bảng tổ chức
    valid_from  date        NOT NULL,
    valid_to    date,
    created_at  timestamptz NOT NULL DEFAULT now(),
    updated_at  timestamptz NOT NULL DEFAULT now(),
    created_by  uuid,
    updated_by  uuid,
    version     bigint      NOT NULL DEFAULT 0,
    CONSTRAINT ck_org_unit_head_history_unit_type CHECK (unit_type IN ('DEPARTMENT', 'TEAM')),
    CONSTRAINT ck_org_unit_head_history_period CHECK (valid_to IS NULL OR valid_to >= valid_from)
);

-- Mỗi đơn vị chỉ có một người đang giữ
CREATE UNIQUE INDEX uk_org_unit_head_history_current ON org_unit_head_history (unit_type, unit_id) WHERE valid_to IS NULL;
CREATE INDEX idx_org_unit_head_history_unit ON org_unit_head_history (unit_type, unit_id, valid_from);
CREATE INDEX idx_org_unit_head_history_employee ON org_unit_head_history (employee_id);
