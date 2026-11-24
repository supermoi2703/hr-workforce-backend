package com.hrmworkforce.backend.modules.timesheet.service;

import com.hrmworkforce.backend.modules.leave.dto.LeaveDtos.LeaveDay;
import com.hrmworkforce.backend.modules.timesheet.enums.PaidUnitsSource;
import com.hrmworkforce.backend.modules.timesheet.enums.TimesheetStatus;
import com.hrmworkforce.backend.modules.timesheet.service.TimesheetCalculator.Input;
import com.hrmworkforce.backend.modules.timesheet.service.TimesheetCalculator.Result;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;

/*
 Chọn nguồn công của một ngày (đặc tả TS-12, Q9; thiết kế L2 mục 2). Hàm tĩnh thuần, không đọc DB. Dừng ở hạng đầu tiên khớp:
  1, 2  lễ, nghỉ tuần: luôn HOLIDAY / OFF, 0 công; quyết định đang có vẫn giữ trong bảng nhưng không dùng, ngày gắn cờ;
  3     HR_ADJUST: thắng cả nghỉ / WFH duyệt sau (gắn cờ nếu có xung đột);
  4     HR_DECISION: đặt công theo quyết định, status giữ MISSING_OUT, giữ số phút muộn / sớm (TS-36), gắn cờ như trên;
  5, 6  nghỉ cả ngày, WFH đủ lần chấm (kết quả quét là LEAVE_* / REMOTE): giải trình và sự cố không áp;
  7     EXPLANATION: thay giờ vào / ra rồi tính lại bằng calculator, có áp tỷ lệ giờ (TS-64);
  8     INCIDENT: chỉ khi kết quả (sau giải trình nếu có) là ABSENT / MISSING_OUT; INCIDENT, 1 công (hoặc công bean đưa), có cờ;
  9, 10 kết quả quét như cũ.
 Giả định: DayOverride.paidUnits của HR_DECISION / HR_ADJUST là tổng công của ngày, bean nguồn đã cộng phần nghỉ nửa ngày
 có lương (G5), resolver dùng nguyên giá trị. Cờ xem lại của quyết định / sửa công bật khi kết quả quét là
 LEAVE_PAID / LEAVE_UNPAID / REMOTE hoặc có sự cố cùng ngày (Q9).
 */
public final class TimesheetDayResolver {

    private static final BigDecimal HALF = new BigDecimal("0.5");

    private TimesheetDayResolver() {
    }

    // in / out khác null: thay lần chấm rồi tính lại. paidUnits khác null: đặt công. status khác null: đặt trạng thái.
    public record IncidentCoverage(UUID absenceId, UUID checkoutId) {
    }

    public record DayOverride(Instant in, Instant out, BigDecimal paidUnits, TimesheetStatus status, UUID refId,
                              IncidentCoverage incidentCoverage) {
        public DayOverride(Instant in, Instant out, BigDecimal paidUnits, TimesheetStatus status, UUID refId) {
            this(in, out, paidUnits, status, refId, null);
        }
    }

    public record Resolved(Result result, PaidUnitsSource source, UUID decisionId, UUID incidentId,
                           boolean needsReview) {
    }

    public static Resolved resolve(Input in, Result scan, Map<PaidUnitsSource, DayOverride> found) {
        Map<PaidUnitsSource, DayOverride> overrides = found == null ? Map.of() : found;
        TimesheetStatus status = scan.status();

        if (status == TimesheetStatus.HOLIDAY || status == TimesheetStatus.OFF) {
            return new Resolved(scan, PaidUnitsSource.SCAN, null, null, !overrides.isEmpty());
        }
        boolean conflict = status == TimesheetStatus.LEAVE_PAID || status == TimesheetStatus.LEAVE_UNPAID
                || status == TimesheetStatus.REMOTE || overrides.containsKey(PaidUnitsSource.INCIDENT);

        DayOverride adjust = overrides.get(PaidUnitsSource.HR_ADJUST);
        if (adjust != null) {
            Result base = hasTimes(adjust) ? recompute(in, adjust, true) : scan;
            Result result = new Result(adjust.status() != null ? adjust.status() : base.status(), base.lateMinutes(),
                    base.earlyMinutes(), base.workedMinutes(),
                    adjust.paidUnits() != null ? adjust.paidUnits() : base.paidUnits(), base.expectedStart(),
                    base.expectedEnd());
            return new Resolved(result, PaidUnitsSource.HR_ADJUST, null, null,
                    conflict || overrides.containsKey(PaidUnitsSource.HR_DECISION));
        }

        DayOverride decision = overrides.get(PaidUnitsSource.HR_DECISION);
        if (decision != null) {
            if (decision.paidUnits() == null) {
                throw new IllegalArgumentException("A decision override needs paidUnits");
            }
            Result result = new Result(TimesheetStatus.MISSING_OUT, scan.lateMinutes(), scan.earlyMinutes(),
                    scan.workedMinutes(), decision.paidUnits(), scan.expectedStart(), scan.expectedEnd());
            return new Resolved(result, PaidUnitsSource.HR_DECISION, decision.refId(), null, conflict);
        }

        if (status == TimesheetStatus.LEAVE_PAID || status == TimesheetStatus.LEAVE_UNPAID
                || status == TimesheetStatus.REMOTE) {
            return new Resolved(scan, PaidUnitsSource.SCAN, null, null, false);
        }

        Result base = scan;
        PaidUnitsSource source = PaidUnitsSource.SCAN;
        DayOverride explanation = overrides.get(PaidUnitsSource.EXPLANATION);
        if (explanation != null && hasTimes(explanation)) {
            base = recompute(in, explanation, false);
            source = PaidUnitsSource.EXPLANATION;
        }

        DayOverride incident = overrides.get(PaidUnitsSource.INCIDENT);
        UUID incidentId = applicableIncident(incident, base.status());
        if (incidentId != null) {
            BigDecimal units = incident.paidUnits() != null ? incident.paidUnits() : defaultIncidentUnits(in.leave());
            Result result = new Result(TimesheetStatus.INCIDENT, base.lateMinutes(), base.earlyMinutes(),
                    base.workedMinutes(), units, base.expectedStart(), base.expectedEnd());
            return new Resolved(result, PaidUnitsSource.INCIDENT, null, incidentId, true);
        }
        return new Resolved(base, source, null, null, false);
    }

    private static UUID applicableIncident(DayOverride incident, TimesheetStatus status) {
        if (incident == null || (status != TimesheetStatus.ABSENT && status != TimesheetStatus.MISSING_OUT)) {
            return null;
        }
        IncidentCoverage coverage = incident.incidentCoverage();
        return coverage == null ? incident.refId()
                : status == TimesheetStatus.ABSENT ? coverage.absenceId() : coverage.checkoutId();
    }

    private static boolean hasTimes(DayOverride o) {
        return o.in() != null || o.out() != null;
    }

    // Thay giờ vào / ra (phía null giữ lần chấm cũ) rồi tính lại. dropFullDayLeave: HR sửa công thắng nghỉ cả ngày.
    private static Result recompute(Input in, DayOverride o, boolean dropFullDayLeave) {
        Instant firstIn = o.in() != null ? o.in() : in.firstIn();
        Instant lastOut = o.out() != null ? o.out() : in.lastOut();
        long count = (firstIn != null ? 1 : 0) + (lastOut != null ? 1 : 0);
        LeaveDay leave = dropFullDayLeave && in.leave() != null && in.leave().fullDay() ? null : in.leave();
        Input changed = new Input(in.day(), in.today(), in.schedule(), firstIn, lastOut, count, in.zone(), leave,
                in.remote(), in.remoteRequiresPunch(), in.remoteMinSpanPercent(), in.rounding(),
                in.officeMinSpanPercent());
        return TimesheetCalculator.compute(changed);
    }

    // Sự cố mặc định 1 công (nghỉ nửa ngày thì 0,5 phần làm) cộng phần nghỉ có lương (G7).
    private static BigDecimal defaultIncidentUnits(LeaveDay leave) {
        if (leave == null) {
            return BigDecimal.ONE;
        }
        return (leave.fullDay() ? BigDecimal.ZERO : HALF).add(leave.paidUnits());
    }
}
