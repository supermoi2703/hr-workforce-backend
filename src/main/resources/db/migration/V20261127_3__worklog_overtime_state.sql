-- Worklog đọc giờ làm thêm (docs/de-xuat/ot-kpi.md mục 1.5, phương án 2). Không dùng cột status (chừa cho duyệt 3.15).
--  * over_cap_minutes: phút của dòng vượt trần thường của ngày (giờ chuẩn, nửa ngày khi nghỉ nửa ngày, 0 ngày nghỉ).
--  * ot_state: NONE (trong trần), OK (phần vượt có phiếu OT ACTIVE/SETTLED che), WAIT (còn phần vượt chưa có phiếu).
ALTER TABLE worklogs
    ADD COLUMN ot_state         varchar(5) NOT NULL DEFAULT 'NONE',
    ADD COLUMN over_cap_minutes integer    NOT NULL DEFAULT 0,
    ADD CONSTRAINT ck_worklogs_ot_state CHECK (ot_state IN ('NONE', 'WAIT', 'OK')),
    ADD CONSTRAINT ck_worklogs_over_cap CHECK (over_cap_minutes >= 0 AND over_cap_minutes <= minutes);
