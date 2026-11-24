package com.hrmworkforce.backend.modules.payroll.service;

import java.math.BigDecimal;
import java.time.YearMonth;
import java.util.Collection;
import java.util.Map;
import java.util.UUID;

/*
 Nguồn lương hiệu suất tiềm năng (phần biến đổi V, chưa nhân hệ số KPI) của từng nhân viên trong một kỳ.
 Mức theo bậc và chức danh do payroll cấu hình, tra theo ngày cuối tháng.
  - Đọc theo lô: một lời gọi cho cả danh sách, không gọi từng người.
  - Người không có trong map coi như V = 0. Số tiền là VND, không âm.
 */
public interface PerformancePaySource {

    Map<UUID, BigDecimal> potentialOf(Collection<UUID> employeeIds, YearMonth month);
}
