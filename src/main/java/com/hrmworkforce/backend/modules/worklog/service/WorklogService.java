package com.hrmworkforce.backend.modules.worklog.service;

import com.hrmworkforce.backend.common.exception.BusinessException;
import com.hrmworkforce.backend.common.exception.ErrorCode;
import com.hrmworkforce.backend.common.security.CurrentUserProvider;
import com.hrmworkforce.backend.common.time.BusinessTime;
import com.hrmworkforce.backend.modules.calendar.dto.WorkSchedule;
import com.hrmworkforce.backend.modules.calendar.service.OfficeCalendarService;
import com.hrmworkforce.backend.modules.employee.dto.EmployeeSummary;
import com.hrmworkforce.backend.modules.employee.service.EmployeeQueryService;
import com.hrmworkforce.backend.modules.leave.dto.LeaveDtos.LeaveDay;
import com.hrmworkforce.backend.modules.leave.service.LeaveQueryService;
import com.hrmworkforce.backend.modules.overtime.service.OvertimeQueryService;
import com.hrmworkforce.backend.modules.policy.service.PolicySettings;
import com.hrmworkforce.backend.modules.project.dto.TaskRef;
import com.hrmworkforce.backend.modules.project.service.TaskQueryService;
import com.hrmworkforce.backend.modules.worklog.dto.WorklogDtos.WorklogRequest;
import com.hrmworkforce.backend.modules.worklog.dto.WorklogDtos.WorklogResponse;
import com.hrmworkforce.backend.modules.worklog.entity.Worklog;
import com.hrmworkforce.backend.modules.worklog.event.WorklogDeletedEvent;
import com.hrmworkforce.backend.modules.worklog.repository.WorklogRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/*
 Log giờ trên việc (3.14) và phần vượt trần chờ làm thêm giờ (ot-kpi.md mục 1.5). Nộp tuần, duyệt là 3.15; cột status
 đã chừa sẵn. Luật: README module.
 Khoá theo từng người để hai lần log cùng lúc không vượt trần cứng của ngày; giờ cộng vào việc khoá dòng việc nên hai
 người log cùng một việc không ghi đè nhau.
 */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class WorklogService {

    private static final int STEP_MINUTES = 15;
    private static final int BACKDATE_DAYS = 30;
    static final String HOURS_PER_DAY = "payroll.hours_per_day";
    static final String MAX_DAILY_TOTAL_HOURS = "overtime.max_daily_total_hours";

    private final WorklogRepository repository;
    private final TaskQueryService taskQueryService;
    private final LeaveQueryService leaveQueryService;
    private final OfficeCalendarService calendarService;
    private final OvertimeQueryService overtimeQueryService;
    private final PolicySettings policy;
    private final EmployeeQueryService employees;
    private final CurrentUserProvider currentUser;
    private final JdbcTemplate jdbcTemplate;
    private final ApplicationEventPublisher eventPublisher;
    private final Clock clock;

    /*
     Luật của một ngày cho một người: trần thường (giờ chuẩn, nửa khi nghỉ nửa ngày, 0 khi ngày nghỉ hoặc nghỉ cả ngày),
     phút OT đã chốt, trần cứng (tổng log không vượt).
     */
    private record DayRules(boolean workingDay, boolean fullDayLeave, int baseCapMinutes, int overtimeMinutes,
                            int ceilingMinutes) {
    }

    public List<WorklogResponse> list(UUID taskId) {
        taskQueryService.requireVisibleTask(taskId);
        boolean canManage = taskQueryService.canManageTask(taskId);
        List<Worklog> rows = repository.findByTaskIdOrderByWorkDateDescCreatedAtDesc(taskId);
        Map<UUID, EmployeeSummary> names = employees.findByIds(rows.stream().map(Worklog::getEmployeeId).distinct().toList())
                .stream().collect(Collectors.toMap(EmployeeSummary::id, Function.identity()));
        UUID me = currentUser.employeeId().orElse(null);
        return rows.stream().map(w -> response(w, names.get(w.getEmployeeId()), me, canManage)).toList();
    }

    @Transactional
    public WorklogResponse create(UUID taskId, WorklogRequest request) {
        UUID me = currentUser.requireEmployeeId();
        LocalDate day = request.workDate();
        TaskRef task = taskQueryService.requireLoggableTask(taskId, me, day);
        lock(me);
        EmployeeSummary employee = employees.findById(me)
                .orElseThrow(() -> new BusinessException(ErrorCode.EMPLOYEE_PROFILE_REQUIRED));
        DayRules rules = validate(employee, request);

        Worklog worklog = new Worklog();
        worklog.setTaskId(task.id());
        worklog.setProjectId(task.projectId());
        worklog.setEmployeeId(me);
        worklog.setWorkDate(day);
        worklog.setMinutes(request.minutes());
        worklog.setNote(request.note());
        repository.saveAndFlush(worklog);
        // Giờ vượt trần vẫn cộng vào việc: việc đã làm (mục 1.5)
        taskQueryService.applyLogged(taskId, request.minutes(), request.remainingMinutes());
        recompute(me, day, rules);
        return response(worklog, employee, me, true);
    }

    /*
     Người log xoá log của mình; người quản lý việc (PM, trưởng phòng chủ quản, giám đốc, Admin) xoá được log của người
     khác để chỉnh log sai, và người log được báo sau commit.
     */
    @Transactional
    public void delete(UUID id) {
        Worklog worklog = repository.findById(id).orElseThrow(() -> new BusinessException(ErrorCode.WORKLOG_NOT_FOUND));
        UUID me = currentUser.requireEmployeeId();
        boolean mine = worklog.getEmployeeId().equals(me);
        if (!mine && !taskQueryService.canManageTask(worklog.getTaskId())) {
            throw new BusinessException(ErrorCode.FORBIDDEN);
        }
        taskQueryService.requireOpenProject(worklog.getTaskId());
        lock(worklog.getEmployeeId());
        repository.delete(worklog);
        repository.flush();
        taskQueryService.applyLogged(worklog.getTaskId(), -worklog.getMinutes(), null);
        recomputeDay(worklog.getEmployeeId(), worklog.getWorkDate());
        if (!mine) {
            String taskKey = taskQueryService.requireVisibleTask(worklog.getTaskId()).key();
            String byName = employees.findById(me).map(EmployeeSummary::fullName).orElse(null);
            eventPublisher.publishEvent(new WorklogDeletedEvent(worklog.getEmployeeId(), taskKey,
                    worklog.getWorkDate(), worklog.getMinutes(), byName));
        }
    }

    // Tính lại ot_state của một ngày (sau khi phiếu OT của ngày đó đổi trạng thái). Người không còn hồ sơ: bỏ qua.
    @Transactional
    public void recomputeDay(UUID employeeId, LocalDate day) {
        lock(employeeId);
        employees.findById(employeeId).ifPresent(employee -> recompute(employeeId, day, rulesOf(employee, day)));
    }

    private void recompute(UUID employeeId, LocalDate day, DayRules rules) {
        List<Worklog> rows = repository.findByEmployeeIdAndWorkDateOrderByCreatedAtAscIdAsc(employeeId, day);
        List<WorklogDayCap.Share> shares = WorklogDayCap.split(rows.stream().map(Worklog::getMinutes).toList(),
                rules.baseCapMinutes(), rules.overtimeMinutes());
        for (int i = 0; i < rows.size(); i++) {
            // Giá trị không đổi thì Hibernate không ghi lại dòng đó
            rows.get(i).setOtState(shares.get(i).state());
            rows.get(i).setOverCapMinutes(shares.get(i).overCapMinutes());
        }
        repository.flush();
    }

    private DayRules validate(EmployeeSummary employee, WorklogRequest request) {
        if (request.minutes() % STEP_MINUTES != 0) {
            throw new BusinessException(ErrorCode.WORKLOG_STEP);
        }
        LocalDate day = request.workDate();
        LocalDate today = LocalDate.now(clock.withZone(zoneOf(employee)));
        if (day.isAfter(today) || day.isBefore(today.minusDays(BACKDATE_DAYS))) {
            throw new BusinessException(ErrorCode.WORKLOG_DAY_NOT_ALLOWED);
        }
        DayRules rules = rulesOf(employee, day);
        // Ngày nghỉ chỉ log được khi có phiếu làm thêm đã chốt
        if (rules.fullDayLeave() || (!rules.workingDay() && rules.overtimeMinutes() == 0)) {
            throw new BusinessException(ErrorCode.WORKLOG_DAY_NOT_ALLOWED);
        }
        if (repository.sumMinutes(employee.id(), day) + request.minutes() > rules.ceilingMinutes()) {
            throw new BusinessException(ErrorCode.WORKLOG_DAY_LIMIT);
        }
        return rules;
    }

    private DayRules rulesOf(EmployeeSummary employee, LocalDate day) {
        WorkSchedule schedule = calendarService.schedulesOf(employee.officeId(), day, day).get(day);
        boolean working = schedule != null && schedule.isWorkingDay();
        LeaveDay leave = leaveQueryService.approvedLeaveDays(List.of(employee.id()), day, day)
                .getOrDefault(employee.id(), Map.of()).get(day);
        boolean fullDayLeave = leave != null && leave.fullDay();
        int dayMinutes = policy.getDecimal(HOURS_PER_DAY, employee.officeId(), day)
                .multiply(BigDecimal.valueOf(60)).intValue();
        int baseCap = !working || fullDayLeave ? 0 : leave == null ? dayMinutes : dayMinutes / 2;
        int overtime = overtimeQueryService.approvedMinutesByDay(employee.id(), day, day).getOrDefault(day, 0);
        int ceiling = policy.getInt(MAX_DAILY_TOTAL_HOURS, employee.officeId(), day) * 60;
        return new DayRules(working, fullDayLeave, baseCap, overtime, ceiling);
    }

    // Ngày theo múi giờ văn phòng của người log, như bảng công.
    private ZoneId zoneOf(EmployeeSummary employee) {
        return employee.officeId() == null ? BusinessTime.ZONE
                : calendarService.zoneOf(employee.officeId()).orElse(BusinessTime.ZONE);
    }

    private void lock(UUID employeeId) {
        jdbcTemplate.query("select pg_advisory_xact_lock(hashtextextended(?, 0))", rs -> null, "worklog:" + employeeId);
    }

    // Người quản lý việc đọc được ghi chú và xoá được log của mọi người; người khác chỉ với log của mình.
    private static WorklogResponse response(Worklog w, EmployeeSummary employee, UUID me, boolean canManage) {
        boolean mine = w.getEmployeeId().equals(me);
        return new WorklogResponse(w.getId(), w.getEmployeeId(), employee == null ? null : employee.fullName(), w.getWorkDate(),
                w.getMinutes(), mine || canManage ? w.getNote() : null, mine, mine || canManage, w.getCreatedAt(),
                w.getOtState(),                w.getOverCapMinutes());
    }
}
