package com.hrmworkforce.backend.modules.worklog.service;

import com.hrmworkforce.backend.common.exception.BusinessException;
import com.hrmworkforce.backend.common.exception.ErrorCode;
import com.hrmworkforce.backend.common.security.CurrentUserProvider;
import com.hrmworkforce.backend.modules.calendar.dto.WorkSchedule;
import com.hrmworkforce.backend.modules.calendar.service.OfficeCalendarService;
import com.hrmworkforce.backend.modules.employee.dto.EmployeeSummary;
import com.hrmworkforce.backend.modules.employee.service.EmployeeQueryService;
import com.hrmworkforce.backend.modules.leave.dto.LeaveDtos.LeaveDay;
import com.hrmworkforce.backend.modules.leave.service.LeaveQueryService;
import com.hrmworkforce.backend.modules.project.dto.TaskRef;
import com.hrmworkforce.backend.modules.project.service.TaskQueryService;
import com.hrmworkforce.backend.modules.worklog.dto.WorklogDtos.WorklogRequest;
import com.hrmworkforce.backend.modules.worklog.dto.WorklogDtos.WorklogResponse;
import com.hrmworkforce.backend.modules.worklog.entity.Worklog;
import com.hrmworkforce.backend.modules.worklog.repository.WorklogRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/*
 Log giờ cơ bản trên việc (3.14). Nộp tuần, duyệt, OT là 3.15; cột status đã chừa sẵn. Luật: README module.
 Khoá theo từng người để hai lần log cùng lúc không vượt trần ngày; giờ cộng vào việc khoá dòng việc nên hai người log
 cùng một việc không ghi đè nhau.
 */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class WorklogService {

    private static final int STEP_MINUTES = 15;
    private static final int MAX_MINUTES_PER_DAY = 480;
    private static final int MAX_MINUTES_HALF_DAY = 240;
    private static final int BACKDATE_DAYS = 30;

    private final WorklogRepository repository;
    private final TaskQueryService taskQueryService;
    private final LeaveQueryService leaveQueryService;
    private final OfficeCalendarService calendarService;
    private final EmployeeQueryService employees;
    private final CurrentUserProvider currentUser;
    private final JdbcTemplate jdbcTemplate;
    private final Clock clock;

    public List<WorklogResponse> list(UUID taskId) {
        taskQueryService.requireVisibleTask(taskId);
        boolean canReadNotes = taskQueryService.canManageTask(taskId);
        List<Worklog> rows = repository.findByTaskIdOrderByWorkDateDescCreatedAtDesc(taskId);
        Map<UUID, EmployeeSummary> names = employees.findByIds(rows.stream().map(Worklog::getEmployeeId).distinct().toList())
                .stream().collect(Collectors.toMap(EmployeeSummary::id, Function.identity()));
        UUID me = currentUser.employeeId().orElse(null);
        return rows.stream().map(w -> response(w, names.get(w.getEmployeeId()), me, canReadNotes)).toList();
    }

    @Transactional
    public WorklogResponse create(UUID taskId, WorklogRequest request) {
        UUID me = currentUser.requireEmployeeId();
        LocalDate day = request.workDate();
        TaskRef task = taskQueryService.requireLoggableTask(taskId, me, day);
        jdbcTemplate.query("select pg_advisory_xact_lock(hashtextextended(?, 0))", rs -> null, "worklog:" + me);
        EmployeeSummary employee = employees.findById(me)
                .orElseThrow(() -> new BusinessException(ErrorCode.EMPLOYEE_PROFILE_REQUIRED));
        validate(employee, request);

        Worklog worklog = new Worklog();
        worklog.setTaskId(task.id());
        worklog.setProjectId(task.projectId());
        worklog.setEmployeeId(me);
        worklog.setWorkDate(day);
        worklog.setMinutes(request.minutes());
        worklog.setNote(request.note());
        repository.saveAndFlush(worklog);
        taskQueryService.applyLogged(taskId, request.minutes(), request.remainingMinutes());
        return response(worklog, employee, me, true);
    }

    @Transactional
    public void delete(UUID id) {
        Worklog worklog = repository.findById(id).orElseThrow(() -> new BusinessException(ErrorCode.WORKLOG_NOT_FOUND));
        if (!worklog.getEmployeeId().equals(currentUser.requireEmployeeId())) {
            throw new BusinessException(ErrorCode.FORBIDDEN);
        }
        taskQueryService.requireOpenProject(worklog.getTaskId());
        repository.delete(worklog);
        repository.flush();
        taskQueryService.applyLogged(worklog.getTaskId(), -worklog.getMinutes(), null);
    }

    private void validate(EmployeeSummary employee, WorklogRequest request) {
        if (request.minutes() % STEP_MINUTES != 0) {
            throw new BusinessException(ErrorCode.WORKLOG_STEP);
        }
        LocalDate day = request.workDate();
        LocalDate today = LocalDate.now(clock);
        if (day.isAfter(today) || day.isBefore(today.minusDays(BACKDATE_DAYS))) {
            throw new BusinessException(ErrorCode.WORKLOG_DAY_NOT_ALLOWED);
        }
        WorkSchedule schedule = calendarService.schedulesOf(employee.officeId(), day, day).get(day);
        if (schedule == null || !schedule.isWorkingDay()) {
            throw new BusinessException(ErrorCode.WORKLOG_DAY_NOT_ALLOWED);
        }
        LeaveDay leave = leaveQueryService.approvedLeaveDays(List.of(employee.id()), day, day)
                .getOrDefault(employee.id(), Map.of()).get(day);
        if (leave != null && leave.fullDay()) {
            throw new BusinessException(ErrorCode.WORKLOG_DAY_NOT_ALLOWED);
        }
        int limit = leave == null ? MAX_MINUTES_PER_DAY : MAX_MINUTES_HALF_DAY;
        if (repository.sumMinutes(employee.id(), day) + request.minutes() > limit) {
            throw new BusinessException(ErrorCode.WORKLOG_DAY_LIMIT);
        }
    }

    private static WorklogResponse response(Worklog w, EmployeeSummary employee, UUID me, boolean canReadNotes) {
        boolean mine = w.getEmployeeId().equals(me);
        return new WorklogResponse(w.getId(), w.getEmployeeId(), employee == null ? null : employee.fullName(), w.getWorkDate(),
                w.getMinutes(), mine || canReadNotes ? w.getNote() : null, mine, w.getCreatedAt());
    }
}
