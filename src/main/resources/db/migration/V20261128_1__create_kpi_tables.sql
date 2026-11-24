-- =====================================================================================================
-- KPI theo task (docs/de-xuat/ot-kpi.md mục 2, phiếu docs/agent/tasks/kpi.md bước K1).
--  kpi_periods: một kỳ cho cả công ty mỗi tháng (trùng kỳ lương), OPEN -> RATING -> REVIEW -> LOCKED.
--  kpi_reviews: một dòng mỗi người mỗi tháng. Ba thành phần máy tính (đúng hạn, chuyên cần, PM chấm), hệ số máy,
--    hệ số sếp trực tiếp sửa kèm lý do, khóa. Tính lại chỉ ghi phần máy và bỏ qua dòng đã LOCKED.
--  kpi_review_tasks: bản chụp các task đã tính cho dòng đó (để giải thích KPI, không tính lại).
--  kpi_project_ratings: PM chấm 1-5 cho một người ở một dự án trong tháng.
-- Không có số tiền nào trong các bảng này. Người thao tác trên kỳ là users.id (HR), trên từng dòng là employees.id
-- (sếp trực tiếp, PM) để so được với người được đánh giá.
-- =====================================================================================================
CREATE TABLE kpi_periods
(
    id                uuid PRIMARY KEY     DEFAULT uuidv7(),
    period_month      date        NOT NULL, -- ngày 1 của tháng
    status            varchar(10) NOT NULL DEFAULT 'OPEN',
    opened_at         timestamptz NOT NULL DEFAULT now(),
    rating_started_at timestamptz,          -- OPEN -> RATING: PM bắt đầu chấm
    rating_started_by uuid,
    review_started_at timestamptz,          -- RATING -> REVIEW: sếp trực tiếp xem
    review_started_by uuid,
    locked_at         timestamptz,          -- REVIEW -> LOCKED
    locked_by         uuid,
    unlocked_at       timestamptz,          -- HR công ty mở khóa (giai đoạn hiệu chỉnh)
    unlocked_by       uuid,
    unlock_reason     varchar(500),
    computed_at       timestamptz,          -- lần tính máy gần nhất
    created_at        timestamptz NOT NULL DEFAULT now(),
    updated_at        timestamptz NOT NULL DEFAULT now(),
    created_by        uuid,
    updated_by        uuid,
    version           bigint      NOT NULL DEFAULT 0,
    CONSTRAINT uk_kpi_periods_month UNIQUE (period_month),
    CONSTRAINT ck_kpi_periods_month CHECK (extract(day FROM period_month) = 1),
    CONSTRAINT ck_kpi_periods_status CHECK (status IN ('OPEN', 'RATING', 'REVIEW', 'LOCKED')),
    CONSTRAINT ck_kpi_periods_locked CHECK (status <> 'LOCKED' OR locked_at IS NOT NULL),
    CONSTRAINT fk_kpi_periods_rating_started_by FOREIGN KEY (rating_started_by) REFERENCES users (id),
    CONSTRAINT fk_kpi_periods_review_started_by FOREIGN KEY (review_started_by) REFERENCES users (id),
    CONSTRAINT fk_kpi_periods_locked_by FOREIGN KEY (locked_by) REFERENCES users (id),
    CONSTRAINT fk_kpi_periods_unlocked_by FOREIGN KEY (unlocked_by) REFERENCES users (id)
);

CREATE TABLE kpi_reviews
(
    id                      uuid PRIMARY KEY      DEFAULT uuidv7(),
    period_id               uuid         NOT NULL,
    employee_id             uuid         NOT NULL,
    office_id               uuid,                  -- văn phòng lúc tính (mức đạt có thể ghi đè theo văn phòng)
    status                  varchar(10)  NOT NULL DEFAULT 'IN_REVIEW',
    -- a. Đúng hạn: giờ mốc (phút) của task có hạn được tính trong tháng, phần đúng hạn, số task chưa có mốc
    task_minutes            int          NOT NULL DEFAULT 0,
    on_time_minutes         int          NOT NULL DEFAULT 0,
    no_baseline_tasks       int          NOT NULL DEFAULT 0,
    on_time_ratio           numeric(7, 4),         -- null = thiếu thành phần (không có giờ mốc nào)
    on_time_score           numeric(7, 4),         -- min(tỷ lệ / mức đạt, trần tiêu chí)
    -- b. Chuyên cần W / N
    paid_units              numeric(6, 1),         -- W: công hưởng lương trong tháng
    standard_days           int,                   -- N: ngày làm việc của văn phòng trong thời gian làm việc
    attendance_ratio        numeric(7, 4),
    attendance_score        numeric(7, 4),
    -- c. PM chấm: số dự án cần chấm (có task được tính), số dự án đã chấm, hệ số trung bình theo giờ mốc
    rating_projects         int          NOT NULL DEFAULT 0,
    rated_projects          int          NOT NULL DEFAULT 0,
    rating_score            numeric(7, 4),
    machine_coefficient     numeric(5, 3),         -- null khi không có thành phần nào
    computed_at             timestamptz,
    -- Sếp trực tiếp sửa hệ số cuối (bắt buộc lý do), khóa
    adjusted_coefficient    numeric(5, 3),
    adjust_reason           varchar(500),
    adjusted_by_employee_id uuid,
    adjusted_at             timestamptz,
    locked_by_employee_id   uuid,
    locked_at               timestamptz,
    created_at              timestamptz  NOT NULL DEFAULT now(),
    updated_at              timestamptz  NOT NULL DEFAULT now(),
    created_by              uuid,
    updated_by              uuid,
    version                 bigint       NOT NULL DEFAULT 0,
    CONSTRAINT uk_kpi_reviews_period_employee UNIQUE (period_id, employee_id),
    CONSTRAINT fk_kpi_reviews_period FOREIGN KEY (period_id) REFERENCES kpi_periods (id),
    CONSTRAINT fk_kpi_reviews_employee FOREIGN KEY (employee_id) REFERENCES employees (id),
    CONSTRAINT fk_kpi_reviews_adjusted_by FOREIGN KEY (adjusted_by_employee_id) REFERENCES employees (id),
    CONSTRAINT fk_kpi_reviews_locked_by FOREIGN KEY (locked_by_employee_id) REFERENCES employees (id),
    CONSTRAINT ck_kpi_reviews_status CHECK (status IN ('IN_REVIEW', 'LOCKED')),
    CONSTRAINT ck_kpi_reviews_locked CHECK (status <> 'LOCKED' OR locked_at IS NOT NULL),
    CONSTRAINT ck_kpi_reviews_adjust_reason CHECK (adjusted_coefficient IS NULL OR adjust_reason IS NOT NULL),
    CONSTRAINT ck_kpi_reviews_minutes CHECK (task_minutes >= 0 AND on_time_minutes >= 0
        AND on_time_minutes <= task_minutes AND no_baseline_tasks >= 0),
    CONSTRAINT ck_kpi_reviews_projects CHECK (rating_projects >= 0 AND rated_projects >= 0),
    CONSTRAINT ck_kpi_reviews_coefficients CHECK ((machine_coefficient IS NULL OR machine_coefficient >= 0)
        AND (adjusted_coefficient IS NULL OR adjusted_coefficient >= 0)),
    CONSTRAINT ck_kpi_reviews_not_self_locked CHECK (locked_by_employee_id IS NULL OR locked_by_employee_id <> employee_id)
);

CREATE INDEX ix_kpi_reviews_employee ON kpi_reviews (employee_id);

CREATE TABLE kpi_review_tasks
(
    id                uuid PRIMARY KEY     DEFAULT uuidv7(),
    review_id         uuid        NOT NULL,
    task_id           uuid        NOT NULL, -- bản chụp, không khóa ngoại: task có đổi sau đó thì bản chụp vẫn giữ
    task_key          varchar(24),
    project_id        uuid        NOT NULL,
    baseline_minutes  int,                  -- null: task không có ước lượng (0 giờ trong tỷ lệ)
    no_baseline       boolean     NOT NULL, -- chưa có mốc, lấy ước lượng hiện tại
    baseline_due_date date        NOT NULL,
    completed_at      timestamptz,          -- lần xong đầu tiên; null = tới hết tháng của hạn chưa xong (trễ)
    on_time           boolean     NOT NULL,
    created_at        timestamptz NOT NULL DEFAULT now(),
    updated_at        timestamptz NOT NULL DEFAULT now(),
    created_by        uuid,
    updated_by        uuid,
    version           bigint      NOT NULL DEFAULT 0,
    CONSTRAINT uk_kpi_review_tasks_review_task UNIQUE (review_id, task_id),
    CONSTRAINT fk_kpi_review_tasks_review FOREIGN KEY (review_id) REFERENCES kpi_reviews (id) ON DELETE CASCADE,
    CONSTRAINT ck_kpi_review_tasks_minutes CHECK (baseline_minutes IS NULL OR baseline_minutes >= 0)
);

CREATE TABLE kpi_project_ratings
(
    id                uuid PRIMARY KEY      DEFAULT uuidv7(),
    period_id         uuid         NOT NULL,
    employee_id       uuid         NOT NULL, -- người được chấm
    project_id        uuid         NOT NULL,
    rater_employee_id uuid         NOT NULL, -- PM của dự án trong tháng
    rating            smallint     NOT NULL,
    note              varchar(500),
    rated_at          timestamptz  NOT NULL,
    created_at        timestamptz  NOT NULL DEFAULT now(),
    updated_at        timestamptz  NOT NULL DEFAULT now(),
    created_by        uuid,
    updated_by        uuid,
    version           bigint       NOT NULL DEFAULT 0,
    CONSTRAINT uk_kpi_project_ratings UNIQUE (period_id, employee_id, project_id),
    CONSTRAINT fk_kpi_project_ratings_period FOREIGN KEY (period_id) REFERENCES kpi_periods (id),
    CONSTRAINT fk_kpi_project_ratings_employee FOREIGN KEY (employee_id) REFERENCES employees (id),
    CONSTRAINT fk_kpi_project_ratings_project FOREIGN KEY (project_id) REFERENCES projects (id),
    CONSTRAINT fk_kpi_project_ratings_rater FOREIGN KEY (rater_employee_id) REFERENCES employees (id),
    CONSTRAINT ck_kpi_project_ratings_rating CHECK (rating BETWEEN 1 AND 5),
    CONSTRAINT ck_kpi_project_ratings_not_self CHECK (rater_employee_id <> employee_id)
);

CREATE INDEX ix_kpi_project_ratings_project ON kpi_project_ratings (project_id, period_id);
