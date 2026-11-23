package com.hrmworkforce.backend.modules.overtime.service;

import com.hrmworkforce.backend.common.exception.BusinessException;
import com.hrmworkforce.backend.common.exception.ErrorCode;
import com.hrmworkforce.backend.common.response.PageResponse;
import com.hrmworkforce.backend.common.security.CurrentUserProvider;
import com.hrmworkforce.backend.modules.calendar.dto.WorkSchedule;
import com.hrmworkforce.backend.modules.datascope.service.DataScopeService;
import com.hrmworkforce.backend.modules.employee.dto.EmployeeSummary;
import com.hrmworkforce.backend.modules.employee.service.EmployeeQueryService;
import com.hrmworkforce.backend.modules.overtime.dto.OvertimeDtos.ClaimDraft;
import com.hrmworkforce.backend.modules.overtime.dto.OvertimeDtos.MyOvertime;
import com.hrmworkforce.backend.modules.overtime.dto.OvertimeDtos.OvertimeRequestResponse;
import com.hrmworkforce.backend.modules.overtime.dto.OvertimeDtos.OvertimeUsage;
import com.hrmworkforce.backend.modules.overtime.entity.OvertimeRequest;
import com.hrmworkforce.backend.modules.overtime.enums.OvertimeStatus;
import com.hrmworkforce.backend.modules.overtime.repository.OvertimeRequestRepository;
import com.hrmworkforce.backend.modules.project.service.ProjectQueryService;
import com.hrmworkforce.backend.modules.timesheet.service.TimesheetQueryService;
import com.hrmworkforce.backend.modules.user.constant.PermissionCodes;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/*
 Đọc phiếu làm thêm giờ. Ai xem được:
  - của tôi, gợi ý khai báo, mức đã dùng của mình: chính nhân viên;
  - danh sách của dự án: PM hiện tại của dự án, hoặc người có overtime:read (cắt theo phạm vi dữ liệu);
  - một phiếu: người làm, người tạo, PM hiện tại của dự án, hoặc overtime:read trong phạm vi;
  - mức đã dùng của người khác: PM của dự án mà người đó đang là thành viên, hoặc overtime:read trong phạm vi;
  - danh sách HR: overtime:read, cắt theo phạm vi dữ liệu, lọc văn phòng / trạng thái.
 Không có số tiền nào trong response.
 */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class OvertimeReadService {

    public static final String READ_PERMISSION = PermissionCodes.OVERTIME_READ;

    private final OvertimeRequestRepository repository;
    private final OvertimeViews views;
    private final OvertimeClaimDrafts drafts;
    private final OvertimePolicy policy;
    private final EmployeeQueryService employeeQueryService;
    private final ProjectQueryService projectQueryService;
    private final TimesheetQueryService timesheetQueryService;
    private final DataScopeService dataScopeService;
    private final CurrentUserProvider currentUserProvider;
    private final Clock clock;

    public MyOvertime mine(YearMonth month) {
        EmployeeSummary me = employee(currentUserProvider.requireEmployeeId());
        List<OvertimeRequest> rows = repository.findByEmployeeIdAndWorkDateBetweenOrderByWorkDateAscStartAtAsc(
                me.id(), month.atDay(1), month.atEndOfMonth());
        LocalDate today = today(me);
        LocalDate usageDay = YearMonth.from(today).equals(month) ? today : month.atDay(1);
        return new MyOvertime(views.many(rows), usage(me, usageDay));
    }

    public List<OvertimeRequestResponse> ofProject(UUID projectId, YearMonth month) {
        UUID me = currentUserProvider.requireEmployeeId();
        List<OvertimeRequest> rows = repository.findByProjectIdAndWorkDateBetweenOrderByWorkDateAscStartAtAsc(
                projectId, month.atDay(1), month.atEndOfMonth());
        boolean manager = projectQueryService.projectManagerOn(projectId, LocalDate.now(clock))
                .filter(me::equals).isPresent();
        if (!manager) {
            if (!currentUserProvider.hasPermission(READ_PERMISSION)) {
                throw new BusinessException(ErrorCode.FORBIDDEN);
            }
            rows = rows.stream().filter(r -> dataScopeService.canAccessEmployee(READ_PERMISSION, r.getEmployeeId()))
                    .toList();
        }
        return views.many(rows);
    }

    public OvertimeRequestResponse detail(UUID id) {
        OvertimeRequest r = repository.findById(id).filter(this::canSee)
                .orElseThrow(() -> new BusinessException(ErrorCode.OVERTIME_NOT_FOUND));
        return views.one(r, null);
    }

    public PageResponse<OvertimeRequestResponse> list(YearMonth month, UUID officeId, OvertimeStatus status,
                                                      Pageable pageable) {
        if (!currentUserProvider.hasPermission(READ_PERMISSION)) {
            throw new BusinessException(ErrorCode.FORBIDDEN);
        }
        Set<OvertimeStatus> statuses = status == null ? EnumSet.allOf(OvertimeStatus.class) : EnumSet.of(status);
        Optional<Set<UUID>> visible = dataScopeService.visibleEmployeeIds(READ_PERMISSION);
        Set<UUID> ids = visible.map(HashSet::new).orElse(null);
        if (officeId != null) {
            Set<UUID> inOffice = employeeQueryService.idsInOffice(officeId);
            if (ids == null) {
                ids = new HashSet<>(inOffice);
            } else {
                ids.retainAll(inOffice);
            }
        }
        LocalDate from = month.atDay(1);
        LocalDate to = month.atEndOfMonth();
        Page<OvertimeRequest> page;
        if (ids == null) {
            page = repository.findByWorkDateBetweenAndStatusIn(from, to, statuses, pageable);
        } else if (ids.isEmpty()) {
            page = new PageImpl<>(List.of(), pageable, 0);
        } else {
            page = repository.findByEmployeeIdInAndWorkDateBetweenAndStatusIn(ids, from, to, statuses, pageable);
        }
        List<OvertimeRequestResponse> content = views.many(page.getContent());
        return PageResponse.from(new PageImpl<>(content, pageable, page.getTotalElements()));
    }

    public OvertimeUsage usage(UUID employeeId, LocalDate date) {
        UUID me = currentUserProvider.requireEmployeeId();
        EmployeeSummary employee = employee(employeeId);
        boolean allowed = me.equals(employeeId)
                || projectQueryService.activeProjectManagersOf(employeeId, date, date).contains(me)
                || (currentUserProvider.hasPermission(READ_PERMISSION)
                && dataScopeService.canAccessEmployee(READ_PERMISSION, employeeId));
        if (!allowed) {
            throw new BusinessException(ErrorCode.FORBIDDEN);
        }
        return usage(employee, date);
    }

    public ClaimDraft claimDraft(LocalDate date) {
        EmployeeSummary me = employee(currentUserProvider.requireEmployeeId());
        return drafts.draft(me, date, today(me));
    }

    OvertimeUsage usage(EmployeeSummary employee, LocalDate date) {
        OvertimePolicy.Values values = policy.on(date);
        List<OvertimeRequest> held = repository.findInRange(List.of(employee.id()), date.withDayOfYear(1),
                date.withDayOfYear(date.lengthOfYear()), OvertimeStatus.HOLDING);
        int month = held.stream().filter(r -> r.getWorkDate().getMonth() == date.getMonth())
                .mapToInt(OvertimeRequest::countedMinutes).sum();
        int year = held.stream().mapToInt(OvertimeRequest::countedMinutes).sum();
        int sameDay = held.stream().filter(r -> r.getWorkDate().equals(date))
                .mapToInt(OvertimeRequest::countedMinutes).sum();
        WorkSchedule schedule = timesheetQueryService.scheduleOn(employee, date);
        int dayCap = schedule.isWorkingDay() ? values.workingDayCapMinutes() : values.offDayCapMinutes();
        return new OvertimeUsage(month, year, values.monthCapMinutes(), values.yearCapMinutes(),
                Math.max(0, dayCap - sameDay), schedule.isWorkingDay() ? schedule.afternoonEnd() : null,
                values.enforceCaps());
    }

    private boolean canSee(OvertimeRequest r) {
        UUID me = currentUserProvider.employeeId().orElse(null);
        if (me != null && (me.equals(r.getEmployeeId()) || me.equals(r.getRequestedByEmployeeId()))) {
            return true;
        }
        if (me != null && r.getProjectId() != null && projectQueryService
                .projectManagerOn(r.getProjectId(), LocalDate.now(clock)).filter(me::equals).isPresent()) {
            return true;
        }
        return currentUserProvider.hasPermission(READ_PERMISSION)
                && dataScopeService.canAccessEmployee(READ_PERMISSION, r.getEmployeeId());
    }

    private EmployeeSummary employee(UUID id) {
        return employeeQueryService.findById(id)
                .orElseThrow(() -> new BusinessException(ErrorCode.EMPLOYEE_NOT_FOUND));
    }

    private LocalDate today(EmployeeSummary employee) {
        return LocalDate.now(clock.withZone(timesheetQueryService.zoneOf(employee)));
    }
}
