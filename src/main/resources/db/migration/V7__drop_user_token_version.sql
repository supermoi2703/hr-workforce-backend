-- Bỏ cơ chế token_version (thu hồi access token tức thì). Chấp nhận access token còn hiệu lực tối đa
-- 15 phút sau khi khóa/vô hiệu hóa tài khoản; refresh token bị thu hồi ngay và refresh luôn đọc lại trạng thái.
ALTER TABLE users
    DROP COLUMN token_version;
