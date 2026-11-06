package com.hrmworkforce.backend.modules.worklog.service;

import com.hrmworkforce.backend.common.exception.BusinessException;
import com.hrmworkforce.backend.common.exception.ErrorCode;
import com.hrmworkforce.backend.common.security.CurrentUserProvider;
import com.hrmworkforce.backend.modules.employee.dto.EmployeeSummary;
import com.hrmworkforce.backend.modules.employee.service.EmployeeQueryService;
import com.hrmworkforce.backend.modules.leave.dto.LeaveDtos.LeaveDay;
import com.hrmworkforce.backend.modules.leave.service.LeaveQueryService;
import com.hrmworkforce.backend.modules.project.dto.TaskRef;
import com.hrmworkforce.backend.modules.project.service.ProjectQueryService;
import com.hrmworkforce.backend.modules.worklog.dto.WorklogDtos.WorklogRequest;
import com.hrmworkforce.backend.modules.worklog.dto.WorklogDtos.WorklogResponse;
import com.hrmworkforce.backend.modules.worklog.entity.Worklog;
import com.hrmworkforce.backend.modules.worklog.repository.WorklogRepository;
import lombok.RequiredArgsConstructor;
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
 Log giờ cơ bản trên việc (3.14). Nộp tuần, duyệt, OT là 3.15; cột status đã chừa sẵn.
 */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class WorklogService {

    private static final int STEP_MINUTES = 15;

    private final WorklogRepository repository;
    private final ProjectQueryService projectQueryService;
    private final LeaveQueryService leaveQueryService;
    private final EmployeeQueryService employees;
    private final CurrentUserProvider currentUser;
    private final Clock clock;

    public List<WorklogResponse> list(UUID taskId) {
        projectQueryService.requireVisibleTask(taskId);
        List<Worklog> rows = repository.findByTaskIdOrderByWorkDateDescCreatedAtDesc(taskId);
        Map<UUID, EmployeeSummary> names = employees.findByIds(rows.stream().map(Worklog::getEmployeeId).distinct().toList())
                .stream().collect(Collectors.toMap(EmployeeSummary::id, Function.identity()));
        UUID me = currentUser.employeeId().orElse(null);
        return rows.stream().map(w -> response(w, names.get(w.getEmployeeId()), me)).toList();
    }

    @Transactional
    public WorklogResponse create(UUID taskId, WorklogRequest request) {
        UUID me = currentUser.requireEmployeeId();
        TaskRef task = projectQueryService.requireLoggableTask(taskId);
        validate(me, request);
        Worklog worklog = new Worklog();
        worklog.setTaskId(task.id());
        worklog.setProjectId(task.projectId());
        worklog.setEmployeeId(me);
        worklog.setWorkDate(request.workDate());
        worklog.setMinutes(request.minutes());
        worklog.setNote(request.note());
        repository.saveAndFlush(worklog);
        projectQueryService.applyLogged(taskId, request.minutes(), request.remainingMinutes());
        return response(worklog, employees.findById(me).orElse(null), me);
    }

    @Transactional
    public void delete(UUID id) {
        Worklog worklog = repository.findById(id).orElseThrow(() -> new BusinessException(ErrorCode.WORKLOG_NOT_FOUND));
        if (!worklog.getEmployeeId().equals(currentUser.requireEmployeeId())) {
            throw new BusinessException(ErrorCode.FORBIDDEN);
        }
        repository.delete(worklog);
        projectQueryService.applyLogged(worklog.getTaskId(), -worklog.getMinutes(), null);
    }

    private void validate(UUID me, WorklogRequest request) {
        if (request.minutes() % STEP_MINUTES != 0) {
            throw new BusinessException(ErrorCode.WORKLOG_STEP);
        }
        LocalDate day = request.workDate();
        if (day.isAfter(LocalDate.now(clock))) {
            throw new BusinessException(ErrorCode.WORKLOG_DAY_NOT_ALLOWED);
        }
        LeaveDay leave = leaveQueryService.approvedLeaveDays(List.of(me), day, day).getOrDefault(me, Map.of()).get(day);
        if (leave != null && leave.fullDay()) {
            throw new BusinessException(ErrorCode.WORKLOG_DAY_NOT_ALLOWED);
        }
    }

    private static WorklogResponse response(Worklog w, EmployeeSummary employee, UUID me) {
        return new WorklogResponse(w.getId(), w.getEmployeeId(), employee == null ? null : employee.fullName(), w.getWorkDate(),
                w.getMinutes(), w.getNote(), w.getEmployeeId().equals(me), w.getCreatedAt());
    }
}
