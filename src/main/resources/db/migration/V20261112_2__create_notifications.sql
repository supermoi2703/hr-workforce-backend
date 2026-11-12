-- Thông báo trong ứng dụng (1.7, 06 C9). Hướng dẫn: modules/notification/README.md.
--
--  * Lưu LOẠI + THAM SỐ, không lưu câu đã dịch: frontend dịch theo ngôn ngữ người xem (Notifications.types.<TYPE>).
--  * Chỉ read_at đổi sau khi tạo, nên không có updated_* / version.
--  * dedup_key: job nhắc theo lịch chạy lại (hoặc chạy trên nhiều ngày) không gửi trùng cho cùng một người.

CREATE TABLE notifications
(
    id                uuid PRIMARY KEY      DEFAULT uuidv7(),
    recipient_user_id uuid         NOT NULL,
    type              varchar(50)  NOT NULL,
    params            jsonb        NOT NULL DEFAULT '{}'::jsonb,
    link              varchar(300),
    dedup_key         varchar(150),
    read_at           timestamptz,
    created_at        timestamptz  NOT NULL DEFAULT now(),
    CONSTRAINT fk_notifications_recipient FOREIGN KEY (recipient_user_id) REFERENCES users (id) ON DELETE CASCADE
);

CREATE INDEX idx_notifications_recipient ON notifications (recipient_user_id, created_at DESC);
CREATE INDEX idx_notifications_unread ON notifications (recipient_user_id) WHERE read_at IS NULL;
CREATE UNIQUE INDEX uk_notifications_dedup ON notifications (recipient_user_id, dedup_key)
    WHERE dedup_key IS NOT NULL;
