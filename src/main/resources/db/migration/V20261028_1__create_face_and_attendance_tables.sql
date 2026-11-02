-- Chấm công bằng khuôn mặt (docs/06 B1; docs/04 việc 2.2, AI-1, 2.10.2). Bản demo, thiết kế đầy đủ để ít migrate về sau.
--
--  * face_profiles: mỗi nhân viên tối đa một hồ sơ khuôn mặt. HR đăng ký, kèm xác nhận đồng ý (dữ liệu sinh trắc học).
--  * face_templates: ảnh mẫu của hồ sơ: embedding (512 số thực, của model ghi ở face_profiles.model) + ảnh để người xem
--    và để tính lại embedding khi đổi model.
--  * attendance_punches: mỗi lần chấm (quét mặt) là một dòng, chỉ ghi thêm. Check-in = lần đầu trong ngày,
--    check-out = lần cuối; không có cột vào/ra. Bảng công theo ngày (2.3) đọc từ bảng này.

CREATE TABLE face_profiles
(
    id                  uuid PRIMARY KEY     DEFAULT uuidv7(),
    employee_id         uuid        NOT NULL,
    status              varchar(20) NOT NULL,
    model               varchar(50) NOT NULL, -- embedding của model khác không so được với nhau
    consent_version     varchar(20) NOT NULL, -- phiên bản nội dung đồng ý nhân viên đã đọc
    consented_at        timestamptz NOT NULL,
    consent_recorded_by uuid        NOT NULL, -- tài khoản HR ghi nhận đồng ý (users.id)
    enrolled_at         timestamptz NOT NULL,
    revoked_at          timestamptz,
    created_at          timestamptz NOT NULL DEFAULT now(),
    updated_at          timestamptz NOT NULL DEFAULT now(),
    created_by          uuid,
    updated_by          uuid,
    version             bigint      NOT NULL DEFAULT 0,
    CONSTRAINT fk_face_profiles_employee FOREIGN KEY (employee_id) REFERENCES employees (id),
    CONSTRAINT uk_face_profiles_employee UNIQUE (employee_id),
    CONSTRAINT ck_face_profiles_status CHECK (status IN ('ACTIVE', 'REVOKED'))
);

CREATE TABLE face_templates
(
    id            uuid PRIMARY KEY     DEFAULT uuidv7(),
    profile_id    uuid        NOT NULL,
    embedding     real[]      NOT NULL,
    det_score     numeric(5, 4),
    photo_file_id uuid,
    created_at    timestamptz NOT NULL DEFAULT now(),
    updated_at    timestamptz NOT NULL DEFAULT now(),
    created_by    uuid,
    updated_by    uuid,
    version       bigint      NOT NULL DEFAULT 0,
    CONSTRAINT fk_face_templates_profile FOREIGN KEY (profile_id) REFERENCES face_profiles (id) ON DELETE CASCADE,
    CONSTRAINT fk_face_templates_photo FOREIGN KEY (photo_file_id) REFERENCES stored_files (id),
    CONSTRAINT ck_face_templates_embedding CHECK (array_length(embedding, 1) = 512)
);

CREATE INDEX idx_face_templates_profile ON face_templates (profile_id);

CREATE TABLE attendance_punches
(
    id              uuid PRIMARY KEY     DEFAULT uuidv7(),
    employee_id     uuid        NOT NULL,
    office_id       uuid,                 -- snapshot văn phòng lúc chấm
    work_date       date        NOT NULL, -- ngày theo giờ địa phương của văn phòng
    punched_at      timestamptz NOT NULL, -- giờ máy chủ
    source          varchar(20) NOT NULL,
    match_score     numeric(5, 4),
    match_level     varchar(10),
    user_confirmed  boolean     NOT NULL DEFAULT false, -- độ khớp vừa, người chấm bấm "Đúng là tôi"
    photo_file_id   uuid,
    client_ip       varchar(45),
    kiosk_device_id uuid,                 -- thiết bị kiosk (làm sau); null = chưa đăng ký thiết bị
    recorded_by     uuid,                 -- tài khoản đang đăng nhập trên thiết bị (users.id)
    created_at      timestamptz NOT NULL DEFAULT now(),
    updated_at      timestamptz NOT NULL DEFAULT now(),
    created_by      uuid,
    updated_by      uuid,
    version         bigint      NOT NULL DEFAULT 0,
    CONSTRAINT fk_attendance_punches_employee FOREIGN KEY (employee_id) REFERENCES employees (id),
    CONSTRAINT fk_attendance_punches_photo FOREIGN KEY (photo_file_id) REFERENCES stored_files (id),
    CONSTRAINT ck_attendance_punches_source CHECK (source IN ('KIOSK', 'WEB')),
    CONSTRAINT ck_attendance_punches_level CHECK (match_level IS NULL OR match_level IN ('HIGH', 'MEDIUM'))
);

CREATE INDEX idx_attendance_punches_employee_day ON attendance_punches (employee_id, work_date, punched_at);
CREATE INDEX idx_attendance_punches_day ON attendance_punches (work_date);

-- Permission (quy tắc V4: gán ADMIN).
INSERT INTO permissions (code, name, description)
VALUES ('attendance:punch', 'Punch attendance', 'Check in / check out with own face'),
       ('attendance:read', 'View attendance', 'View attendance punches within the data scope'),
       ('attendance:kiosk', 'Run attendance kiosk', 'Run the office kiosk that recognizes employees'),
       ('face:manage', 'Manage face profiles', 'Register or remove employee face profiles');

INSERT INTO role_permissions (role_id, permission_id)
SELECT r.id, p.id
FROM roles r
         JOIN permissions p ON p.code IN ('attendance:punch', 'attendance:read')
WHERE r.code IN ('ADMIN', 'HR', 'MANAGER', 'EMPLOYEE');

INSERT INTO role_permissions (role_id, permission_id)
SELECT r.id, p.id
FROM roles r
         JOIN permissions p ON p.code IN ('attendance:kiosk', 'face:manage')
WHERE r.code IN ('ADMIN', 'HR');

-- Tham số (đo trên LFW với buffalo_l ngày 28/10: khác người cao nhất 0,20; cùng người trung vị 0,69).
INSERT INTO policy_definitions (key, value_type, description, owner_module, min_value, max_value, office_overridable)
VALUES ('face.match_high', 'DECIMAL', 'Cosine score at or above which a face is accepted without confirmation',
        'face', 0, 1, false),
       ('face.match_low', 'DECIMAL', 'Cosine score below which a face is not recognized', 'face', 0, 1, false),
       ('face.match_margin', 'DECIMAL', 'Kiosk: minimum gap between the best and the second-best employee',
        'face', 0, 1, false),
       ('face.enroll_min_similarity', 'DECIMAL', 'Enrollment: every pair of photos must score at least this',
        'face', 0, 1, false),
       ('attendance.duplicate_punch_window', 'DURATION', 'A second punch of the same person within this window is ignored',
        'attendance', NULL, NULL, false);

INSERT INTO policy_values (policy_key, office_id, value, valid_from)
VALUES ('face.match_high', NULL, '0.45', DATE '2000-01-01'),
       ('face.match_low', NULL, '0.30', DATE '2000-01-01'),
       ('face.match_margin', NULL, '0.08', DATE '2000-01-01'),
       ('face.enroll_min_similarity', NULL, '0.40', DATE '2000-01-01'),
       ('attendance.duplicate_punch_window', NULL, 'PT2M', DATE '2000-01-01');
