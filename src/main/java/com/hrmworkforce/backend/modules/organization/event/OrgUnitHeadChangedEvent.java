package com.hrmworkforce.backend.modules.organization.event;

import com.hrmworkforce.backend.modules.organization.enums.OrgUnitType;

import java.time.LocalDate;
import java.util.UUID;

/**
 * Trưởng phòng / trưởng team vừa đổi (gán mới, đổi người, hoặc bỏ trống). Phát trong transaction lưu thay đổi; module
 * cần chắc dữ liệu đã commit thì nghe bằng {@code @TransactionalEventListener} (mặc định AFTER_COMMIT).
 * <p>
 * Dùng cho: bộ máy duyệt tính lại bước đang chờ người cũ (đề xuất câu 6, {@code docs/de-xuat/to-chuc-va-luat-duyet.md}),
 * xóa cache cấp dưới nếu sau này có.
 *
 * @param previousHeadId employees.id người cũ; null nếu trước đó trống
 * @param newHeadId      employees.id người mới; null nếu bỏ trống
 * @param effectiveDate  ngày bắt đầu có hiệu lực (giờ Việt Nam)
 */
public record OrgUnitHeadChangedEvent(
        OrgUnitType unitType,
        UUID unitId,
        UUID previousHeadId,
        UUID newHeadId,
        LocalDate effectiveDate
) {
}
