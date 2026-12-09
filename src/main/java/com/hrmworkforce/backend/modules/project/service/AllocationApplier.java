package com.hrmworkforce.backend.modules.project.service;

import com.hrmworkforce.backend.common.exception.BusinessException;
import com.hrmworkforce.backend.common.exception.ErrorCode;
import com.hrmworkforce.backend.modules.audit.enums.AuditAction;
import com.hrmworkforce.backend.modules.audit.service.AuditService;
import com.hrmworkforce.backend.modules.employee.dto.EmployeeSummary;
import com.hrmworkforce.backend.modules.employee.enums.EmployeeStatus;
import com.hrmworkforce.backend.modules.employee.service.EmployeeQueryService;
import com.hrmworkforce.backend.modules.organization.constant.OrgConstants;
import com.hrmworkforce.backend.modules.project.entity.AllocationRequest;
import com.hrmworkforce.backend.modules.project.entity.Project;
import com.hrmworkforce.backend.modules.project.entity.ProjectMember;
import com.hrmworkforce.backend.modules.project.enums.AllocationRequestStatus;
import com.hrmworkforce.backend.modules.project.enums.ProjectRole;
import com.hrmworkforce.backend.modules.project.event.AllocationChangedEvent;
import com.hrmworkforce.backend.modules.project.repository.AllocationRequestRepository;
import com.hrmworkforce.backend.modules.project.repository.ProjectMemberRepository;
import com.hrmworkforce.backend.modules.project.repository.ProjectRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;

/**
 * Áp kết quả duyệt của đề xuất phân bổ vào {@code project_members}. Chạy trong transaction của lần duyệt cuối
 * ({@link AllocationApprovalHandler}): ném lỗi thì cả quyết định quay lại và đề xuất vẫn chờ.
 * <p>
 * Không phụ thuộc {@code ApprovalService}: bộ máy duyệt nạp mọi handler lúc khởi động, phụ thuộc ngược sẽ thành vòng.
 */
@Slf4j
@Component
@RequiredArgsConstructor
class AllocationApplier {

    private final ProjectRepository projectRepository;
    private final ProjectMemberRepository memberRepository;
    private final AllocationRequestRepository requestRepository;
    private final AllocationLock allocationLock;
    private final EmployeeQueryService employeeQueryService;
    private final AuditService auditService;
    private final ApplicationEventPublisher eventPublisher;
    private final Clock clock;

    /**
     * Đề xuất được duyệt: kiểm tra lại (dự án còn chạy, khoảng ngày còn nằm trong dự án, người chưa nghỉ việc, chưa làm PM)
     * rồi đặt người đó vào dự án trong khoảng đó. Không còn trần %: tải tính từ task (README mục 7.2). Đơn cũ có % vẫn
     * duyệt được, phần % bỏ qua.
     */
    void approve(UUID requestId) {
        AllocationRequest request = pending(requestId);
        Project project = projectRepository.findForUpdate(request.getProjectId())
                .orElseThrow(() -> new IllegalStateException("Project not found: " + request.getProjectId()));
        EmployeeSummary employee = employeeQueryService.findById(request.getEmployeeId())
                .orElseThrow(() -> new IllegalStateException("Employee not found: " + request.getEmployeeId()));
        if (project.isClosed() || employee.status() == EmployeeStatus.TERMINATED
                || !insideProject(project, request.getFromDate(), request.getToDate())) {
            throw new BusinessException(ErrorCode.ALLOCATION_NO_LONGER_VALID);
        }
        requireNotPm(project.getId(), employee.id(), request.getFromDate(), request.getToDate());
        allocationLock.lock(employee.id());

        replaceRows(project.getId(), employee.id(), request);
        request.setStatus(AllocationRequestStatus.APPROVED);
        request.setDecidedAt(clock.instant());
        requestRepository.saveAndFlush(request);

        log.info("Allocation request {} applied: project {}", request.getId(), project.getCode());
        auditService.record(ProjectService.event(AuditAction.ALLOCATION_APPLIED, project)
                .meta("employeeId", employee.id().toString())
                .meta("from", request.getFromDate().toString())
                .meta("to", request.getToDate() == null ? null : request.getToDate().toString())
                .meta("requestId", request.getId().toString()));
        eventPublisher.publishEvent(new AllocationChangedEvent(project.getId(), project.getCode(), employee.id(),
                request.getFromDate(), request.getToDate(), false));
    }

    /** Bị từ chối hoặc rút: chỉ đổi trạng thái, phân bổ không đổi. */
    void close(UUID requestId, AllocationRequestStatus status) {
        AllocationRequest request = pending(requestId);
        request.setStatus(status);
        request.setDecidedAt(clock.instant());
        requestRepository.saveAndFlush(request);
    }

    /**
     * Phân bổ của người đó ở dự án trong [from, to] thành đúng một dòng MEMBER (không có %); ngoài khoảng giữ nguyên. Dòng
     * giao với khoảng bị cắt: phần trước giữ lại, phần sau thành dòng mới với vai trò cũ (và % cũ nếu là dữ liệu cũ). Người quan sát trở thành
     * thành viên trong khoảng đó, như khi đổi PM.
     */
    private void replaceRows(UUID projectId, UUID employeeId, AllocationRequest request) {
        LocalDate from = request.getFromDate();
        LocalDate to = request.getToDate();
        List<ProjectMember> tails = new ArrayList<>();
        for (ProjectMember row : rowsOf(projectId, employeeId)) {
            if (!overlaps(row, from, to)) {
                continue;
            }
            boolean continuesAfter = to != null && (row.getToDate() == null || row.getToDate().isAfter(to));
            if (row.getFromDate().isBefore(from)) {
                if (continuesAfter) {
                    tails.add(copy(row, to.plusDays(1), row.getToDate()));
                }
                row.setToDate(from.minusDays(1));
            } else if (continuesAfter) {
                row.setFromDate(to.plusDays(1));
            } else {
                memberRepository.delete(row);
            }
        }
        // Hibernate chạy INSERT trước UPDATE / DELETE khi flush: cắt dòng cũ trước, không thì vướng index "dòng đang mở"
        memberRepository.flush();
        ProjectMember row = new ProjectMember();
        row.setProjectId(projectId);
        row.setEmployeeId(employeeId);
        row.setRole(ProjectRole.MEMBER);
        row.setAllocationPercent(null);
        row.setFromDate(from);
        row.setToDate(to);
        tails.add(row);
        memberRepository.saveAllAndFlush(tails);
    }

    /** @throws BusinessException ALLOCATION_EMPLOYEE_IS_PM nếu người đó là PM của dự án ở một ngày trong khoảng */
    void requireNotPm(UUID projectId, UUID employeeId, LocalDate from, LocalDate to) {
        boolean pm = rowsOf(projectId, employeeId).stream()
                .anyMatch(row -> row.getRole() == ProjectRole.PM && overlaps(row, from, to));
        if (pm) {
            throw new BusinessException(ErrorCode.ALLOCATION_EMPLOYEE_IS_PM);
        }
    }

    /**
     * Người này là thành viên ({@code MEMBER}) ở <b>mọi ngày</b> của [from, to] ({@code to} null = không có ngày kết thúc).
     * Khi đó một đề xuất không đổi gì (không còn %): {@link #replaceRows} chỉ cắt rồi ghép lại đúng như cũ. Thời gian tham
     * gia có thể là nhiều dòng liền nhau (sau các lần gia hạn) nên đi một con trỏ qua các dòng theo ngày bắt đầu.
     */
    boolean coversPeriod(UUID projectId, UUID employeeId, LocalDate from, LocalDate to) {
        List<ProjectMember> members = rowsOf(projectId, employeeId).stream()
                .filter(row -> row.getRole() == ProjectRole.MEMBER)
                .sorted(Comparator.comparing(ProjectMember::getFromDate))
                .toList();
        LocalDate cursor = from;
        for (ProjectMember row : members) {
            if (row.getFromDate().isAfter(cursor)) {
                return false; // có khoảng hở trước dòng này
            }
            if (row.getToDate() == null) {
                return true;
            }
            if (!row.getToDate().isBefore(cursor)) {
                cursor = row.getToDate().plusDays(1);
                if (to != null && cursor.isAfter(to)) {
                    return true;
                }
            }
        }
        return false;
    }

    /** Khoảng [from, to] nằm trong thời gian dự án; dự án có ngày kết thúc thì phân bổ cũng phải có. */
    static boolean insideProject(Project project, LocalDate from, LocalDate to) {
        if (from.isBefore(project.getStartDate())) {
            return false;
        }
        LocalDate end = project.getEndDate();
        return end == null || (to != null && !to.isAfter(end));
    }

    /**
     * Ngày cuối được tính của một dòng tham gia: dòng không có ngày kết thúc (thường là dòng PM) chỉ tính tới ngày kết thúc
     * dự kiến của dự án. Null = không có ngày kết thúc. Dùng cho {@code AllocationQueryService}.
     */
    static LocalDate countedEnd(LocalDate rowTo, LocalDate projectEnd) {
        if (rowTo == null) {
            return projectEnd;
        }
        return projectEnd == null || rowTo.isBefore(projectEnd) ? rowTo : projectEnd;
    }

    static boolean overlaps(ProjectMember row, LocalDate from, LocalDate to) {
        return (to == null || !row.getFromDate().isAfter(to))
                && (row.getToDate() == null || !row.getToDate().isBefore(from));
    }

    private List<ProjectMember> rowsOf(UUID projectId, UUID employeeId) {
        return memberRepository.findAllByProjectId(projectId).stream()
                .filter(row -> row.getEmployeeId().equals(employeeId))
                .toList();
    }

    private AllocationRequest pending(UUID requestId) {
        AllocationRequest request = requestRepository.findById(requestId)
                .orElseThrow(() -> new IllegalStateException("Allocation request not found: " + requestId));
        if (!request.isPending()) {
            throw new IllegalStateException("Allocation request " + requestId + " is " + request.getStatus());
        }
        return request;
    }

    private static ProjectMember copy(ProjectMember source, LocalDate from, LocalDate to) {
        ProjectMember row = new ProjectMember();
        row.setProjectId(source.getProjectId());
        row.setEmployeeId(source.getEmployeeId());
        row.setRole(source.getRole());
        row.setAllocationPercent(source.getAllocationPercent());
        row.setFromDate(from);
        row.setToDate(to);
        return row;
    }

    private LocalDate today() {
        return LocalDate.now(clock.withZone(OrgConstants.BUSINESS_ZONE));
    }
}
