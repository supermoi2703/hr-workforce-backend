-- Dựng mốc cho việc đã có (bước K0). Chỉ việc đã từng sang IN_PROGRESS; việc chưa bắt đầu để trống.
--  T = lần đầu STATUS_CHANGED -> IN_PROGRESS, không có thì started_at.
--  Ước lượng / hạn tại T: to_value của lần đổi cuối cùng trước hoặc đúng T; không có thì from_value của lần đổi đầu tiên
--  sau T; không có nữa thì giá trị hiện tại.
-- Chạy lại không đổi gì (chỉ dòng chưa có mốc). scripts/dev/demo-work-items.sql chạy cùng câu này ở cuối file.
WITH starts AS (
    SELECT w.id,
           coalesce((SELECT min(h.occurred_at)
                     FROM work_item_history h
                     WHERE h.work_item_id = w.id AND h.kind = 'STATUS_CHANGED' AND h.to_value = 'IN_PROGRESS'),
                    w.started_at) AS t
    FROM work_items w
    WHERE w.baseline_set_at IS NULL
), resolved AS (
    SELECT s.id, s.t,
           CASE WHEN eb.found THEN eb.val WHEN ea.found THEN ea.val ELSE w.estimate_minutes::text END AS estimate,
           CASE WHEN db.found THEN db.val WHEN da.found THEN da.val ELSE w.due_date::text END AS due
    FROM starts s
    JOIN work_items w ON w.id = s.id
    LEFT JOIN LATERAL (SELECT true AS found, h.to_value AS val
                       FROM work_item_history h
                       WHERE h.work_item_id = s.id AND h.kind = 'ESTIMATE_CHANGED' AND h.occurred_at <= s.t
                       ORDER BY h.occurred_at DESC, h.id DESC
                       LIMIT 1) eb ON true
    LEFT JOIN LATERAL (SELECT true AS found, h.from_value AS val
                       FROM work_item_history h
                       WHERE h.work_item_id = s.id AND h.kind = 'ESTIMATE_CHANGED' AND h.occurred_at > s.t
                       ORDER BY h.occurred_at, h.id
                       LIMIT 1) ea ON true
    LEFT JOIN LATERAL (SELECT true AS found, h.to_value AS val
                       FROM work_item_history h
                       WHERE h.work_item_id = s.id AND h.kind = 'DUE_CHANGED' AND h.occurred_at <= s.t
                       ORDER BY h.occurred_at DESC, h.id DESC
                       LIMIT 1) db ON true
    LEFT JOIN LATERAL (SELECT true AS found, h.from_value AS val
                       FROM work_item_history h
                       WHERE h.work_item_id = s.id AND h.kind = 'DUE_CHANGED' AND h.occurred_at > s.t
                       ORDER BY h.occurred_at, h.id
                       LIMIT 1) da ON true
    WHERE s.t IS NOT NULL
)
UPDATE work_items w
SET baseline_estimate_minutes = r.estimate::integer,
    baseline_due_date         = r.due::date,
    baseline_set_at           = r.t
FROM resolved r
WHERE w.id = r.id;
