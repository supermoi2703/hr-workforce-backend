package com.hrmworkforce.backend.modules.project.spi;

import java.time.LocalDate;
import java.util.Collection;
import java.util.Map;
import java.util.UUID;

/**
 * Phút cộng thêm vào năng lực làm task theo ngày (README module project mục 7.2). Module {@code overtime} cài đặt để cộng
 * giờ OT đã duyệt ({@code docs/de-xuat/ot-kpi.md} mục 1.6); module project không gọi thẳng module overtime vì overtime đã
 * gọi {@code TaskQueryService}. Không có bản cài đặt nào thì năng lực chỉ gồm giờ chuẩn.
 */
public interface CapacityExtraSource {

    /**
     * Phút cộng thêm của từng người theo ngày trong [from, to], đọc theo lô. Cả ngày nghỉ tuần, ngày lễ (OT ngày nghỉ).
     * Người hoặc ngày không có thì không có trong map.
     */
    Map<UUID, Map<LocalDate, Integer>> extraMinutes(Collection<UUID> employeeIds, LocalDate from, LocalDate to);
}
