package com.hrmworkforce.backend.modules.dashboard.dto;

import com.hrmworkforce.backend.modules.leave.enums.LeavePart;
import com.hrmworkforce.backend.modules.organization.dto.response.OrgUnitRefResponse;
import com.hrmworkforce.backend.modules.project.dto.ProjectDtos.LoadWeek;
import com.hrmworkforce.backend.modules.project.enums.WorkloadZone;
import com.hrmworkforce.backend.modules.project.enums.ZoneReason;
import com.hrmworkforce.backend.modules.project.enums.ProjectRole;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/**
 * DTO của dashboard 3.6. Quy ước chung: trường số có thể {@code null} nghĩa là "chưa có dữ liệu" (nguồn của module khác
 * chưa có, xem {@code dashboard/spi}), khác với 0. Phần trăm là số nguyên đã làm tròn.
 */
public final class DashboardDtos {

    private DashboardDtos() {
    }

    public enum Block { ME, TEAM, HR, RESOURCES }

    /** Các khối người đang đăng nhập xem được: trang /dashboard chỉ gọi API của các khối này. */
    public record BlocksResponse(List<Block> blocks) {
    }

    /**
     * @param avatarUrl link xem ảnh hồ sơ, có hạn ngắn (khoảng 10 phút); null = chưa có ảnh, hoặc danh sách không kèm
     *                  ảnh (file Excel)
     */
    public record PersonRef(UUID id, String employeeCode, String fullName, OrgUnitRefResponse department,
                            OrgUnitRefResponse office, String avatarUrl) {
    }

    // ===== Nguồn lực =====

    /**
     * @param plannedPercent      trung bình % tải theo kế hoạch mỗi ngày làm việc trong khoảng (giờ task ÷ năng lực)
     * @param actualPercent       giờ log ÷ giờ làm được trong 4 tuần đã qua (actualFrom–actualTo của ResourceDashboard),
     *                            không theo khoảng đang xem; null = không đọc được giờ log
     * @param billablePercent     phần của plannedPercent nằm ở dự án tính phí
     * @param overloadedCount     số người vùng đỏ
     * @param needsAgreementCount số người vùng vàng (100–125%: cần thỏa thuận làm nhanh hơn hoặc OT)
     */
    public record ResourceSummary(int people, int plannedPercent, Integer actualPercent, int billablePercent,
                                  int benchCount, int overloadedCount, int needsAgreementCount) {
    }

    public record WeekPoint(LocalDate weekStart, int plannedPercent, int benchCount) {
    }

    /** Một hàng của heatmap: {@code weeks} cùng thứ tự với {@code ResourceDashboard.weeks}. */
    public record DepartmentLoad(OrgUnitRefResponse department, int people, int plannedPercent, Integer actualPercent,
                                 List<Integer> weeks) {
    }

    /** key: {@code 0}, {@code 1-50}, {@code 51-80}, {@code 81-100}, {@code over-100}. */
    public record Bucket(String key, int count) {
    }

    /**
     * Người không có tải đã lên lịch trong khoảng.
     *
     * @param unscheduledMinutes giờ việc chưa lên lịch (không có hạn, không trong sprint): không hẳn là rảnh
     */
    public record BenchPerson(PersonRef person, List<String> skills, int unscheduledMinutes) {
    }

    /**
     * Người vùng đỏ (README module project mục 7.2).
     *
     * @param maxDailyPercent % của tuần nặng nhất (tải ÷ năng lực tuần)
     * @param firstOverDay    ngày đầu tiên quá trần giờ một ngày, hoặc thứ Hai của tuần đầu tiên không xanh
     * @param reasons         vì sao đỏ: tuần vượt mốc, ngày quá 12 giờ, tháng vượt 40 giờ, không còn năng lực
     * @param overWeeks       các tuần không xanh
     */
    public record OverloadedPerson(PersonRef person, int maxDailyPercent, LocalDate firstOverDay,
                                   List<ZoneReason> reasons, List<LoadWeek> overWeeks) {
    }

    /**
     * Một dự án trong khoảng xem: số người có phân bổ và FTE (tổng thời gian quy ra người làm toàn thời gian).
     *
     * @param fte tổng theo từng người của (% × ngày làm việc được phủ ÷ ngày làm việc của người đó) ÷ 100, làm tròn 1 số
     */
    public record ProjectLoad(UUID projectId, String code, String name, boolean billable, int people, double fte) {
    }

    /**
     * @param actualFrom kỳ của tỷ lệ sử dụng thực tế: 4 tuần trọn trước tuần này, không theo [from, to]
     * @param projects   top dự án theo FTE (tối đa 8)
     */
    public record ResourceDashboard(LocalDate from, LocalDate to, LocalDate actualFrom, LocalDate actualTo,
                                    int limitPercent, ResourceSummary summary,
                                    List<LocalDate> weeks, List<WeekPoint> trend, List<DepartmentLoad> departments,
                                    List<Bucket> distribution, List<BenchPerson> bench,
                                    List<OverloadedPerson> overloaded, List<ProjectLoad> projects) {
    }

    /**
     * @param maxDailyPercent % của tuần nặng nhất
     * @param zone            vùng tải trong khoảng (README module project mục 7.2)
     */
    public record PersonUtilization(PersonRef person, int plannedPercent, Integer actualPercent, int billablePercent,
                                    int maxDailyPercent, boolean bench, WorkloadZone zone) {
    }

    // ===== Đội =====

    public enum AwayKind { LEAVE, REMOTE }

    public record AwayDay(LocalDate date, AwayKind kind, LeavePart part) {
    }

    public record AwayPerson(PersonRef person, List<AwayDay> days) {
    }

    /**
     * Đi muộn của đội từ {@code from} (ngày 1 tháng này) tới hôm nay, cùng kỳ với báo cáo công tháng.
     *
     * @param ratePercent số ngày đi muộn ÷ số ngày có đi làm (ngày làm việc có lần chấm vào), cộng cả đội
     * @param lateCount   số lượt đi muộn (ngày đi muộn của mọi người)
     * @param latePeople  số người có ít nhất một ngày đi muộn
     */
    public record TeamLateness(LocalDate from, int ratePercent, int lateCount, int latePeople) {
    }

    /** @param lateness null = trong tháng chưa ai trong đội có ngày đi làm nào trên bảng công */
    public record TeamDashboard(int people, long pendingApprovals, LocalDate weekStart, List<AwayPerson> awayThisWeek,
                                int plannedPercent, List<PersonUtilization> members, TeamLateness lateness) {
    }

    // ===== HR =====

    /** {@code month} dạng {@code 2026-11}; headcount tính ở ngày cuối tháng (tháng này: hôm nay). */
    public record MonthPoint(String month, int hires, int terminations, int headcount) {
    }

    public record DepartmentCount(OrgUnitRefResponse department, int headcount) {
    }

    public record ExpiringContract(PersonRef person, String contractNumber, String type, LocalDate endDate) {
    }

    /** Hợp đồng hết hạn trong 60 ngày tới; {@code weeks}: số hợp đồng theo tuần (thứ Hai). */
    public record ContractsExpiring(int within30Days, int within60Days, List<ExpiringContract> items,
                                    List<WeekCount> weeks) {
    }

    public record WeekCount(LocalDate weekStart, int count) {
    }

    public record MonthAmount(String month, BigDecimal amount) {
    }

    /**
     * Một phần của cơ cấu nhân sự (donut).
     *
     * @param key   mã nhóm (enum, khoảng thâm niên, id văn phòng hoặc {@code OTHER}); frontend dịch theo key
     * @param label tên hiển thị khi key là id (văn phòng); null với nhóm cố định
     */
    public record Slice(String key, String label, int count) {
    }

    /**
     * Chấm công hôm nay, tính tới {@code asOf}. Người phải làm = hôm nay là ngày làm việc của văn phòng, không nghỉ cả
     * ngày có đơn đã duyệt, không nghỉ dài hạn; {@code expected = present + remote + notCheckedIn}.
     *
     * @param present      đã chấm vào, không phải ngày WFH
     * @param remote       ngày WFH đã duyệt, đã chấm vào (hoặc được tính WFH dù chưa chấm, khi chính sách không yêu cầu)
     * @param late         trong số đã chấm vào (có mặt + WFH), số người đi muộn
     * @param onLeave      không tính vào {@code expected}: nghỉ cả ngày có đơn đã duyệt hoặc đang nghỉ dài hạn
     * @param notCheckedIn phải làm mà chưa có lần chấm vào nào tới lúc này
     */
    public record AttendanceToday(Instant asOf, int expected, int present, int remote, int late, int onLeave,
                                  int notCheckedIn) {
    }

    /**
     * Ngày thiếu giờ ra chưa được HR quyết (bảng công {@code MISSING_OUT}, chưa có công), đúng điều kiện hàng chờ của
     * module timesheet. Chỉ đếm từ ngày 1 tháng trước; tách tháng này / tháng trước vì trang xử lý xem theo tháng.
     */
    public record MissingOutPending(int thisMonth, int previousMonth) {
    }

    /**
     * Khối HR. Cơ cấu ({@code by*}) tính trên người đang làm: loại nhân sự, thâm niên (dưới 1 / 1–3 / 3–5 / từ 5 năm),
     * cấp bậc (5 nhóm), văn phòng (tối đa 5, còn lại gộp {@code OTHER}).
     *
     * @param turnoverPercent       số người nghỉ 12 tháng ÷ headcount trung bình (đầu kỳ, hiện tại)
     * @param contracts             null = không có quyền {@code contract:read}
     * @param attendanceToday null = hôm nay không ai phải làm (ngày nghỉ của mọi văn phòng trong phạm vi)
     * @param payroll         quỹ lương theo tháng; null = chưa có nguồn lương
     */
    public record HrDashboard(int headcount, int onboarding, int hires12Months, int terminations12Months,
                              BigDecimal turnoverPercent, List<MonthPoint> months, List<DepartmentCount> departments,
                              ContractsExpiring contracts, AttendanceToday attendanceToday,
                              MissingOutPending missingOut, List<MonthAmount> payroll,
                              List<Slice> byEmploymentType, List<Slice> byTenure, List<Slice> byLevel,
                              List<Slice> byOffice) {
    }

    // ===== Của tôi =====

    public record MyProject(UUID projectId, String code, String name, ProjectRole role, int percent) {
    }

    /**
     * @param annualDays phép cả năm theo chính sách
     * @param accrued    phép đã được cộng tới nay (cộng dần theo tháng, kể cả điều chỉnh)
     * @param held       đang giữ cho đơn nghỉ chờ duyệt
     * @param available  còn dùng được = accrued - used - held
     */
    public record LeaveBalance(int year, BigDecimal annualDays, BigDecimal accrued, BigDecimal used, BigDecimal held,
                               BigDecimal available) {
    }

    /** status: tên trạng thái bảng công ({@code WORK}, {@code LATE}, {@code IN_PROGRESS}...). */
    public record TodayAttendance(String status, Instant firstIn, Instant lastOut, int lateMinutes) {
    }

    public record Payslip(String month, BigDecimal netAmount) {
    }

    /**
     * Tải của chính mình trong một tuần (thứ Hai → Chủ nhật).
     *
     * @param plannedPercent kế hoạch (tuần này và các tuần tới); null = tuần đã qua, hoặc tuần không có ngày làm việc
     * @param actualPercent  giờ log ÷ giờ làm được (các tuần đã qua); null = tuần chưa qua, chưa có nguồn giờ log, hoặc
     *                       tuần không có ngày làm việc
     */
    public record MyWeek(LocalDate weekStart, Integer plannedPercent, Integer actualPercent) {
    }

    /**
     * @param leave   null = không có hồ sơ nhân viên
     * @param today   null = chưa có bảng công hôm nay (không phải ngày làm việc, hoặc chưa đọc được)
     * @param payslip null = chưa có nguồn lương
     * @param weeks   4 tuần đã qua (thực tế) rồi tuần này và 7 tuần tới (kế hoạch); rỗng = không có hồ sơ nhân viên
     */
    public record MyDashboard(long pendingRequests, LeaveBalance leave, List<MyProject> projects, int allocatedPercent,
                              TodayAttendance today, Payslip payslip, List<MyWeek> weeks) {
    }
}
