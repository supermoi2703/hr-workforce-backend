-- Làm thêm giờ nối vào chốt kỳ công (docs/de-xuat/ot-kpi.md mục 1.7).
-- Phiếu làm thêm của tháng đã khóa công được duyệt / tính xong: cờ thay đổi muộn nguồn OVERTIME_APPROVED.
ALTER TABLE timesheet_late_changes
    DROP CONSTRAINT ck_timesheet_late_changes_source;
ALTER TABLE timesheet_late_changes
    ADD CONSTRAINT ck_timesheet_late_changes_source CHECK (source IN ('EXPLANATION_APPROVED', 'LEAVE_APPROVED',
                                                                      'WFH_APPROVED', 'INCIDENT', 'HR_REQUEST',
                                                                      'OVERTIME_APPROVED'));
