package com.hrmworkforce.backend.modules.overtime.service;

import com.hrmworkforce.backend.common.security.CurrentUserProvider;
import com.hrmworkforce.backend.modules.employee.dto.EmployeeSummary;
import com.hrmworkforce.backend.modules.employee.service.EmployeeQueryService;
import com.hrmworkforce.backend.modules.overtime.dto.OvertimeDtos.OvertimeRequestResponse;
import com.hrmworkforce.backend.modules.overtime.entity.OvertimeRequest;
import com.hrmworkforce.backend.modules.overtime.enums.OvertimeKind;
import com.hrmworkforce.backend.modules.overtime.enums.OvertimeStatus;
import com.hrmworkforce.backend.modules.overtime.enums.PunchIssue;
import com.hrmworkforce.backend.modules.project.dto.ProjectSummary;
import com.hrmworkforce.backend.modules.project.service.ProjectQueryService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/*
 Dựng response theo lô (tên người, tên dự án đọc một lần) và tính các cờ nút cho người đang gọi:
  - canAccept / canDecline: chính người được giao, phiếu WAIT_EMPLOYEE, chưa tới giờ bắt đầu;
  - canCancel: PM của dự án (người giao hoặc PM hiện tại) với phiếu ASSIGNED chờ / hiệu lực trước giờ bắt đầu, hoặc
    chính người khai với phiếu CLAIMED đang chờ duyệt.
 Phiếu WAIT_EMPLOYEE đã qua giờ bắt đầu hiện là EXPIRED ngay cả khi job chưa kịp đổi.
 */
@Component
@RequiredArgsConstructor
public class OvertimeViews {

    private final EmployeeQueryService employeeQueryService;
    private final ProjectQueryService projectQueryService;
    private final CurrentUserProvider currentUserProvider;
    private final Clock clock;

    public OvertimeRequestResponse one(OvertimeRequest r, List<String> warnings) {
        return build(List.of(r), warnings).getFirst();
    }

    public List<OvertimeRequestResponse> many(List<OvertimeRequest> rows) {
        return build(rows, null);
    }

    private List<OvertimeRequestResponse> build(List<OvertimeRequest> rows, List<String> warnings) {
        Set<UUID> people = new HashSet<>();
        Set<UUID> projects = new HashSet<>();
        rows.forEach(r -> {
            people.add(r.getEmployeeId());
            people.add(r.getRequestedByEmployeeId());
            if (r.getProjectId() != null) {
                projects.add(r.getProjectId());
            }
        });
        Map<UUID, EmployeeSummary> employees = new HashMap<>();
        employeeQueryService.findByIds(people).forEach(e -> employees.put(e.id(), e));
        Map<UUID, ProjectSummary> projectById = new HashMap<>();
        projectQueryService.findAll(projects).forEach(p -> projectById.put(p.id(), p));
        UUID me = currentUserProvider.current().map(u -> u.employeeId()).orElse(null);
        Instant now = clock.instant();
        Map<UUID, UUID> managerToday = new HashMap<>();
        return rows.stream().map(r -> {
            EmployeeSummary employee = employees.get(r.getEmployeeId());
            EmployeeSummary creator = employees.get(r.getRequestedByEmployeeId());
            ProjectSummary project = r.getProjectId() == null ? null : projectById.get(r.getProjectId());
            boolean beforeStart = now.isBefore(r.getStartAt());
            OvertimeStatus status = r.getStatus() == OvertimeStatus.WAIT_EMPLOYEE && !beforeStart
                    ? OvertimeStatus.EXPIRED : r.getStatus();
            boolean employeeCanRespond = me != null && me.equals(r.getEmployeeId())
                    && status == OvertimeStatus.WAIT_EMPLOYEE;
            boolean canCancel = me != null && (r.getKind() == OvertimeKind.ASSIGNED
                    ? beforeStart && (status == OvertimeStatus.WAIT_EMPLOYEE || status == OvertimeStatus.ACTIVE)
                    && isManager(me, r, managerToday)
                    : status == OvertimeStatus.WAIT_APPROVAL && me.equals(r.getEmployeeId()));
            boolean computed = r.getStatus() == OvertimeStatus.SETTLED;
            return new OvertimeRequestResponse(r.getId(), r.getKind(), status, r.getEmployeeId(),
                    employee == null ? null : employee.employeeCode(), employee == null ? null : employee.fullName(),
                    r.getProjectId(), project == null ? null : project.name(), r.getTaskId(), r.getTaskKey(),
                    r.getTaskTitle(), r.getWorkDate(), r.getStartAt(), r.getEndAt(), r.plannedMinutes(),
                    r.getReason(), r.getRequestedByEmployeeId(), creator == null ? null : creator.fullName(),
                    r.getRespondedAt(), r.getApprovalRequestId(), r.getDayType(),
                    computed ? r.getPaidMinutesNormal() : null, computed ? r.getPaidMinutesNight() : null,
                    r.getPunchIssue() == PunchIssue.ODD_PUNCHES, r.getSettledAt(), r.getCreatedAt(),
                    employeeCanRespond, employeeCanRespond, canCancel, r.getPunchIssue(), r.getCloseReason(),
                    r.getResponseNote(), warnings);
        }).toList();
    }

    // Người giao, hoặc PM hiện tại của dự án.
    private boolean isManager(UUID me, OvertimeRequest r, Map<UUID, UUID> managerToday) {
        if (me.equals(r.getRequestedByEmployeeId())) {
            return true;
        }
        if (r.getProjectId() == null) {
            return false;
        }
        UUID manager = managerToday.computeIfAbsent(r.getProjectId(), id -> projectQueryService
                .projectManagerOn(id, LocalDate.now(clock)).orElse(null));
        return Objects.equals(me, manager);
    }
}
