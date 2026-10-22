-- Hồ sơ nhân sự (0.3). Tách khỏi tài khoản đăng nhập (users): một nhân viên có 0..1 tài khoản qua users.employee_id.
-- Thiết kế và ERD: modules/employee/README.md. Cột tổ chức theo đề xuất C4 của Quang (docs/de-xuat/c3-c4-...).
--
-- Ghi chú thiết kế:
--  * Không có cột manager_id: quản lý trực tiếp SUY RA từ trưởng team, rồi trưởng phòng (C4).
--  * office_id / department_id / team_id / position_id trỏ tới bảng tổ chức của Quang (1.3): để uuid,
--    KHÔNG FK (C4); thêm FK bằng migration riêng khi bảng tổ chức đã merge.
--  * Không xóa cứng nhân viên (06 A5): nghỉ việc thì status = TERMINATED.
--  * Thông tin nhạy cảm (CCCD, mã số thuế, người phụ thuộc, tài khoản ngân hàng) KHÔNG nằm ở đây — bảng riêng ở 1.4.
--  * Ràng buộc nghiệp vụ không đặt ở DB: TERMINATED phải có termination_date (kiểm tra ở service 1.4/1.9),
--    hạn thử việc (thuộc hợp đồng, 1.5).

CREATE SEQUENCE employee_code_seq;

-- Mã nhân viên do hệ thống cấp: NV + tối thiểu 5 chữ số (NV00001). Lấy nextval MỘT lần rồi định dạng.
-- greatest(...): lpad CẮT chuỗi dài hơn độ dài chỉ định, không có nó thì NV100000 thành NV10000 (trùng mã).
CREATE FUNCTION next_employee_code() RETURNS varchar
    LANGUAGE sql
    VOLATILE
AS
$$
SELECT 'NV' || lpad(n::text, greatest(5, length(n::text)), '0')
FROM (SELECT nextval('employee_code_seq') AS n) s
$$;

CREATE TABLE employees
(
    id               uuid PRIMARY KEY      DEFAULT uuidv7(),
    employee_code    varchar(20)  NOT NULL DEFAULT next_employee_code(),
    full_name        varchar(150) NOT NULL,
    work_email       citext       NOT NULL, -- nguồn gốc email; tài khoản của nhân viên đồng bộ theo (1.4)
    office_id        uuid         NOT NULL,
    department_id    uuid         NOT NULL,
    team_id          uuid,                  -- nhân viên có thể không thuộc team nào
    position_id      uuid         NOT NULL,
    level            varchar(20)  NOT NULL,
    employment_type  varchar(20)  NOT NULL,
    status           varchar(20)  NOT NULL,
    hire_date        date         NOT NULL,
    termination_date date,
    -- Thông tin cơ bản: nhân viên tự sửa (1.4)
    phone            varchar(20),
    personal_email   citext,
    date_of_birth    date,
    gender           varchar(10),
    address          varchar(255),
    created_at       timestamptz  NOT NULL DEFAULT now(),
    updated_at       timestamptz  NOT NULL DEFAULT now(),
    created_by       uuid,
    updated_by       uuid,
    version          bigint       NOT NULL DEFAULT 0,
    CONSTRAINT uk_employees_code UNIQUE (employee_code),
    CONSTRAINT uk_employees_work_email UNIQUE (work_email),
    -- citext chỉ đảm bảo UNIQUE không phân biệt hoa thường; tra cứu với tham số varchar vẫn phân biệt → lưu chữ thường (như V6)
    CONSTRAINT ck_employees_work_email_lower CHECK (work_email = lower(work_email)),
    CONSTRAINT ck_employees_personal_email_lower CHECK (personal_email = lower(personal_email)),
    CONSTRAINT ck_employees_level CHECK (level IN
                                         ('INTERN', 'FRESHER', 'JUNIOR', 'MIDDLE', 'SENIOR', 'LEAD', 'PRINCIPAL')),
    CONSTRAINT ck_employees_employment_type CHECK (employment_type IN
                                                   ('FULL_TIME', 'PROBATION', 'INTERN', 'CONTRACTOR')),
    CONSTRAINT ck_employees_status CHECK (status IN ('ONBOARDING', 'ACTIVE', 'ON_LEAVE', 'TERMINATED')),
    CONSTRAINT ck_employees_gender CHECK (gender IN ('MALE', 'FEMALE', 'OTHER')),
    CONSTRAINT ck_employees_termination CHECK (termination_date IS NULL OR termination_date >= hire_date)
);

CREATE INDEX idx_employees_office_id ON employees (office_id);
CREATE INDEX idx_employees_department_id ON employees (department_id);
CREATE INDEX idx_employees_team_id ON employees (team_id);
CREATE INDEX idx_employees_status ON employees (status);

-- users và employees cùng chủ sở hữu (Cường) → thêm FK ngay (V2: "FK tới employees sẽ được thêm khi có module employee").
-- Không ON DELETE: xóa nhân viên còn gắn tài khoản bị DB chặn (không xóa cứng nhân viên).
ALTER TABLE users
    ADD CONSTRAINT fk_users_employee FOREIGN KEY (employee_id) REFERENCES employees (id);
