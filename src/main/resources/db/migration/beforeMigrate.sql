-- Flyway callback: chạy trước MỖI lần migrate, không có version, không đổi checksum V1..V7.
-- PostgreSQL < 18 (Supabase hiện là 17) chưa có uuidv7() mà V2, V3 dùng làm DEFAULT cho cột id.
-- Thiếu thì tạo hàm thay thế: UUID ngẫu nhiên, 48 bit đầu là thời gian (ms), version 7.
-- PostgreSQL 18 có sẵn uuidv7() nên khối dưới không làm gì.
DO $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM pg_proc WHERE proname = 'uuidv7' AND pronargs = 0) THEN
        CREATE FUNCTION public.uuidv7() RETURNS uuid
            LANGUAGE sql VOLATILE AS
        $f$
            SELECT encode(
                set_bit(set_bit(
                    overlay(uuid_send(gen_random_uuid())
                            placing substring(int8send(floor(extract(epoch FROM clock_timestamp()) * 1000)::bigint) FROM 3)
                            FROM 1 FOR 6),
                    52, 1), 53, 1), 'hex')::uuid
        $f$;
    END IF;
END $$;
