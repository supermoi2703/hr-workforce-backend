package com.hrmworkforce.backend.modules.payroll.service;

import java.math.BigDecimal;
import java.time.YearMonth;
import java.util.Collection;
import java.util.Map;
import java.util.UUID;

/*
 Nguồn lương hiệu suất tiềm năng (phần biến đổi V, chưa nhân hệ số KPI) của từng nhân viên trong một kỳ.
 Hợp đồng chưa có cột này (việc của module hợp đồng, chưa làm): bản cài đặt mặc định
 (DefaultPerformancePaySource) trả rỗng, tức mọi người có V = 0 và không có dòng PERFORMANCE.
 Khi module hợp đồng có cột, chỉ cần thêm một bản cài đặt đọc theo lô và bỏ bản mặc định; PayrollCalculationService
 không phải sửa.
  - Đọc theo lô: một lời gọi cho cả danh sách, không gọi từng người.
  - Người không có trong map coi như V = 0. Số tiền là VND, không âm.
 */
public interface PerformancePaySource {

    Map<UUID, BigDecimal> potentialOf(Collection<UUID> employeeIds, YearMonth month);
}
