-- Mốc của việc cho KPI (docs/de-xuat/ot-kpi.md mục 2.6, phiếu docs/agent/tasks/kpi.md bước K0).
--  * baseline_*: ước lượng và hạn chụp lần đầu việc sang IN_PROGRESS; đổi người làm thì chụp lại; sau đó chỉ PM sửa,
--    kèm lý do. Sửa ước lượng / hạn thường không đụng tới mốc.
--  * work_item_history.note: lý do PM sửa mốc, hoặc "reassigned" khi chụp lại vì đổi người.
ALTER TABLE work_items
    ADD COLUMN baseline_estimate_minutes integer,
    ADD COLUMN baseline_due_date         date,
    ADD COLUMN baseline_set_at           timestamptz,
    ADD CONSTRAINT ck_work_items_baseline_minutes CHECK (baseline_estimate_minutes IS NULL OR baseline_estimate_minutes >= 0);

ALTER TABLE work_item_history
    ADD COLUMN note varchar(500);

-- Đọc KPI: lần đầu xong của việc (STATUS_CHANGED -> DONE)
CREATE INDEX idx_work_item_history_kind ON work_item_history (kind, work_item_id, occurred_at);
