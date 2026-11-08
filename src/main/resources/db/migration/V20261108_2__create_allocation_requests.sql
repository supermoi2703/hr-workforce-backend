-- Đề xuất phân bổ có duyệt (3.4). Hướng dẫn: modules/project/README.md mục 8.
--
--  * Một đề xuất nghĩa là: "từ from_date đến to_date, nhân viên dành percent% thời gian cho dự án". Duyệt xong thì phân bổ
--    của người đó ở dự án trong khoảng ấy bằng đúng percent% (một dòng project_members role = 'MEMBER'); ngoài khoảng giữ
--    nguyên. Cùng một cách cho thêm người, gia hạn, đổi % theo giai đoạn. Kết thúc sớm không cần duyệt (chỉ trả lại thời gian).
--  * Người duyệt: trưởng phòng của nhân viên + PM, cùng một bước, cần cả hai (bộ máy approval, loại ALLOCATION). Bên tạo
--    đề xuất coi như đã đồng ý.
--  * Trần 100% (khóa chính sách project.allocation_max_percent): lúc tạo tính cả đề xuất đang chờ (tạm giữ), lúc duyệt
--    tính lại trên phân bổ đã duyệt.
--  * Mỗi người không có hai đề xuất đang chờ chồng ngày trong cùng một dự án (kiểm tra trong code, khóa theo người).
--  * to_date null = không có ngày kết thúc, chỉ được khi dự án chưa có ngày kết thúc.

CREATE TABLE allocation_requests
(
    id                       uuid PRIMARY KEY     DEFAULT uuidv7(),
    project_id               uuid        NOT NULL,
    employee_id              uuid        NOT NULL, -- người được phân bổ (employees.id)
    percent                  integer     NOT NULL,
    from_date                date        NOT NULL,
    to_date                  date,
    note                     varchar(500),         -- lý do, vai trò cần (vd "Developer cho module thanh toán")
    status                   varchar(10) NOT NULL DEFAULT 'PENDING',
    requested_by_employee_id uuid,                 -- null: Admin không có hồ sơ nhân viên
    approval_request_id      uuid,                 -- approval_requests.id của lần gửi duyệt
    decided_at               timestamptz,
    created_at               timestamptz NOT NULL DEFAULT now(),
    updated_at               timestamptz NOT NULL DEFAULT now(),
    created_by               uuid,
    updated_by               uuid,
    version                  bigint      NOT NULL DEFAULT 0,
    CONSTRAINT fk_allocation_requests_project FOREIGN KEY (project_id) REFERENCES projects (id),
    CONSTRAINT fk_allocation_requests_employee FOREIGN KEY (employee_id) REFERENCES employees (id),
    CONSTRAINT fk_allocation_requests_requested_by FOREIGN KEY (requested_by_employee_id) REFERENCES employees (id),
    -- Cùng luật với project_members: bội số của 5, từ 5 đến 100
    CONSTRAINT ck_allocation_requests_percent CHECK (percent BETWEEN 5 AND 100 AND percent % 5 = 0),
    CONSTRAINT ck_allocation_requests_dates CHECK (to_date IS NULL OR to_date >= from_date),
    CONSTRAINT ck_allocation_requests_status CHECK (status IN ('PENDING', 'APPROVED', 'REJECTED', 'WITHDRAWN')),
    CONSTRAINT ck_allocation_requests_decided CHECK ((status = 'PENDING') = (decided_at IS NULL))
);

CREATE INDEX idx_allocation_requests_project ON allocation_requests (project_id, status);
CREATE INDEX idx_allocation_requests_employee ON allocation_requests (employee_id, status);

-- Trần tổng phân bổ của một người trong một ngày (docs/06 C5: "một người không vượt quá 100%"). Toàn công ty, không ghi đè
-- theo văn phòng vì một người có thể làm cho dự án của nhiều văn phòng.
INSERT INTO policy_definitions (key, value_type, description, owner_module, min_value, max_value, office_overridable)
VALUES ('project.allocation_max_percent', 'INTEGER',
        'Most total allocation percent of one person on any day, approved and pending requests counted', 'project',
        100, 200, false);

INSERT INTO policy_values (policy_key, office_id, value, valid_from)
VALUES ('project.allocation_max_percent', NULL, '100', DATE '2000-01-01');
