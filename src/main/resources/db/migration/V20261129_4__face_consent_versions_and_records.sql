CREATE TABLE face_consent_versions (
    version integer PRIMARY KEY CHECK (version >= 1),
    content_vi text NOT NULL CHECK (length(btrim(content_vi)) > 0),
    content_en text NOT NULL CHECK (length(btrim(content_en)) > 0),
    published_at timestamptz NOT NULL DEFAULT now()
);

INSERT INTO face_consent_versions (version, content_vi, content_en)
VALUES (1, $vi$Tôi đồng ý để công ty xử lý ảnh khuôn mặt và đặc trưng sinh trắc học của tôi. Đây là dữ liệu cá nhân nhạy cảm.

Công ty dùng dữ liệu này để đăng ký khuôn mặt, xác minh danh tính khi chấm công và đối soát các lần chấm công. Bộ phận Nhân sự và người vận hành hệ thống được phân quyền xử lý dữ liệu qua hệ thống chấm công của công ty.

Tôi có thể gửi yêu cầu rút lại đồng ý bất cứ lúc nào qua trang Đồng ý dữ liệu khuôn mặt. Bộ phận Nhân sự xử lý yêu cầu và gỡ hồ sơ khuôn mặt để dừng nhận diện khuôn mặt của tôi khi chấm công.$vi$,
        $en$I agree to let the company process my face photos and biometric features. This is sensitive personal data.

The company uses this data to register my face, verify my identity when I clock in or out, and review attendance records. Human Resources and authorized system operators process the data through the company's attendance system.

I can request to withdraw my consent at any time from the Face Data Consent page. Human Resources will process the request and remove my face profile to stop facial recognition for my attendance.$en$);

CREATE TABLE face_consent_records (
    id                       uuid PRIMARY KEY DEFAULT uuidv7(),
    employee_id              uuid NOT NULL REFERENCES employees (id),
    policy_version           integer REFERENCES face_consent_versions (version),
    legacy_version           varchar(20),
    source                   varchar(20) NOT NULL,
    content_vi               text NOT NULL,
    content_en               text NOT NULL,
    recorded_by_user_id      uuid NOT NULL,
    consented_at             timestamptz NOT NULL,
    withdrawal_requested_at  timestamptz,
    withdrawn_at             timestamptz,
    CONSTRAINT ck_face_consent_source CHECK (
        (source = 'EMPLOYEE' AND policy_version IS NOT NULL AND legacy_version IS NULL)
        OR (source = 'HR_RECORDED' AND policy_version IS NULL AND legacy_version IS NOT NULL)
    ),
    CONSTRAINT ck_face_consent_request_time CHECK (
        withdrawal_requested_at IS NULL OR withdrawal_requested_at >= consented_at
    ),
    CONSTRAINT ck_face_consent_withdrawn_time CHECK (
        withdrawn_at IS NULL OR withdrawn_at >= COALESCE(withdrawal_requested_at, consented_at)
    )
);

CREATE INDEX idx_face_consent_records_employee ON face_consent_records (employee_id, consented_at DESC, id DESC);
CREATE UNIQUE INDEX uk_face_consent_open_version ON face_consent_records (employee_id, policy_version)
    WHERE withdrawn_at IS NULL AND policy_version IS NOT NULL;
CREATE INDEX idx_face_consent_pending_withdrawal ON face_consent_records (employee_id)
    WHERE withdrawal_requested_at IS NOT NULL AND withdrawn_at IS NULL;

ALTER TABLE face_profiles
    ADD COLUMN consent_record_id uuid REFERENCES face_consent_records (id);

-- Giữ nguyên phiên bản và câu chữ HR đã ghi nhận. Bản này không phải sự đồng ý của nhân viên với chính sách mới.
INSERT INTO face_consent_records
    (employee_id, legacy_version, source, content_vi, content_en, recorded_by_user_id, consented_at)
SELECT employee_id, consent_version, 'HR_RECORDED',
       'Nhân viên đã được giải thích và đồng ý cho công ty lưu ảnh khuôn mặt và dữ liệu khuôn mặt để chấm công; có thể yêu cầu gỡ bất cứ lúc nào.',
       'The employee was informed and agrees that the company stores face photos and face data for attendance; they can ask for removal at any time.',
       consent_recorded_by, consented_at
FROM face_profiles
WHERE status = 'ACTIVE';

UPDATE face_profiles p
SET consent_record_id = r.id
FROM face_consent_records r
WHERE p.employee_id = r.employee_id AND r.source = 'HR_RECORDED' AND p.status = 'ACTIVE';
