-- Kỹ năng (3.9): ghi chú của người xác nhận, để nhân viên biết vì sao quản lý chốt mức khác mức tự khai.
-- Bắt buộc khi chốt mức khác mức tự khai (kiểm tra ở service, vì "khác mức tự khai" phụ thuộc lúc chốt); ở đây chỉ
-- giữ ràng buộc: chưa xác nhận thì không có ghi chú xác nhận (nhân viên đổi mức → xóa cả xác nhận lẫn ghi chú).
-- README: modules/skill/README.md mục 3.2.

ALTER TABLE employee_skills
    ADD COLUMN confirmed_note varchar(500);

ALTER TABLE employee_skills
    ADD CONSTRAINT ck_employee_skills_confirmed_note CHECK (confirmed_level IS NOT NULL OR confirmed_note IS NULL);
