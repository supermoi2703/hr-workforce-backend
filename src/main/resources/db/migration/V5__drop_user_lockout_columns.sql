-- Bỏ cơ chế khóa cứng tài khoản khi đăng nhập sai (dễ bị lợi dụng để khóa người khác).
-- Chống brute force bằng rate limit trên Redis (P8).
ALTER TABLE users
    DROP COLUMN failed_login_count,
    DROP COLUMN locked_until;
