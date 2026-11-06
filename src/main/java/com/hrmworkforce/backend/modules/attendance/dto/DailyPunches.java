package com.hrmworkforce.backend.modules.attendance.dto;

import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

/*
 Các lần chấm của một người trong một ngày: lần đầu (vào), lần cuối (ra), số lần, số lần chấm cá nhân. Bảng công đọc qua
 AttendancePunchService.dailyPunches, không đọc bảng attendance_punches trực tiếp.
 */
public record DailyPunches(UUID employeeId, LocalDate workDate, Instant firstIn, Instant lastOut, Long count,
                           Long personalCount) {
}
