package com.hrmworkforce.backend.modules.project.service;

import com.hrmworkforce.backend.common.exception.BusinessException;
import com.hrmworkforce.backend.common.exception.ErrorCode;
import com.hrmworkforce.backend.common.security.CurrentUserProvider;
import com.hrmworkforce.backend.modules.approval.dto.ApprovalDtos.ApprovalSummary;
import com.hrmworkforce.backend.modules.approval.dto.StepSpec;
import com.hrmworkforce.backend.modules.approval.dto.SubmitApproval;
import com.hrmworkforce.backend.modules.approval.enums.ApprovalMode;
import com.hrmworkforce.backend.modules.approval.enums.ApprovalType;
import com.hrmworkforce.backend.modules.approval.enums.ApproverRule;
import com.hrmworkforce.backend.modules.approval.service.ApprovalService;
import com.hrmworkforce.backend.modules.approval.spi.OrgDirectory;
import com.hrmworkforce.backend.modules.audit.enums.AuditAction;
import com.hrmworkforce.backend.modules.audit.service.AuditService;
import com.hrmworkforce.backend.modules.employee.dto.EmployeeSummary;
import com.hrmworkforce.backend.modules.employee.enums.EmployeeStatus;
import com.hrmworkforce.backend.modules.employee.service.EmployeeQueryService;
import com.hrmworkforce.backend.modules.organization.constant.OrgConstants;
import com.hrmworkforce.backend.modules.organization.service.OrgQueryService;
import com.hrmworkforce.backend.modules.project.constant.ProjectConstants;
import com.hrmworkforce.backend.modules.project.dto.AllocationDtos.AllocationRequestResponse;
import com.hrmworkforce.backend.modules.project.dto.AllocationDtos.AllocationSegment;
import com.hrmworkforce.backend.modules.project.dto.AllocationDtos.AvailabilityResponse;
import com.hrmworkforce.backend.modules.project.dto.AllocationDtos.PersonAllocationItem;
import com.hrmworkforce.backend.modules.project.dto.AllocationDtos.PersonAllocationsResponse;
import com.hrmworkforce.backend.modules.project.dto.AllocationDtos.ProposeAllocationRequest;
import com.hrmworkforce.backend.modules.project.dto.ProjectDtos.Person;
import com.hrmworkforce.backend.modules.project.entity.AllocationRequest;
import com.hrmworkforce.backend.modules.project.entity.Project;
import com.hrmworkforce.backend.modules.project.entity.ProjectMember;
import com.hrmworkforce.backend.modules.project.enums.AllocationRequestStatus;
import com.hrmworkforce.backend.modules.project.enums.ProjectAction;
import com.hrmworkforce.backend.modules.project.enums.ProjectRole;
import com.hrmworkforce.backend.modules.project.event.AllocationChangedEvent;
import com.hrmworkforce.backend.modules.project.repository.AllocationRequestRepository;
import com.hrmworkforce.backend.modules.project.repository.ProjectMemberRepository;
import com.hrmworkforce.backend.modules.project.repository.ProjectRepository;
import com.hrmworkforce.backend.modules.project.service.AllocationLimit.Segment;
import com.hrmworkforce.backend.modules.user.constant.PermissionCodes;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Đề xuất phân bổ có duyệt (3.4): tạo, xem, kết thúc sớm, rút khi dự án đổi. Áp kết quả duyệt ở {@link AllocationApplier}.
 * Luật: README module mục 8.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AllocationRequestService {

    /** Tên bước duyệt hiện ở trang Phê duyệt. */
    static final String STEP_NAME = "Trưởng phòng + PM";
    private static final String HR_STEP_NAME = "HR văn phòng";
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("dd/MM/yyyy");
    private static final int TITLE_MAX = 200;
    private static final int DEFAULT_SCHEDULE_DAYS = 180;
    /** Thay cho "không có ngày kết thúc" khi truy vấn: PostgreSQL không nhận LocalDate.MAX. */
    private static final LocalDate OPEN_END = LocalDate.of(9999, 12, 31);

    private final ProjectRepository projectRepository;
    private final ProjectMemberRepository memberRepository;
    private final AllocationRequestRepository requestRepository;
    private final ProjectAccessService accessService;
    private final AllocationLimitChecker limitChecker;
    private final AllocationApplier applier;
    private final ProjectStaffingService staffingService;
    private final ApprovalService approvalService;
    private final OrgQueryService orgQueryService;
    private final OrgDirectory orgDirectory;
    private final EmployeeQueryService employeeQueryService;
    private final CurrentUserProvider currentUserProvider;
    private final ProjectPeople people;
    private final AuditService auditService;
    private final ApplicationEventPublisher eventPublisher;
    private final Clock clock;

    // ===== Tạo đề xuất =====

    /**
     * Đề xuất cùng một mức cho từng người: mỗi người một yêu cầu duyệt. Một người không hợp lệ thì cả lô không gửi.
     * Người tạo là PM, trưởng phòng chủ quản, giám đốc, Admin ({@code MANAGE_MEMBERS}) hoặc trưởng phòng của người được
     * đề xuất. Bên tạo nằm trong bước duyệt thì coi như đã đồng ý; giữ cả hai ghế thì đề xuất được duyệt ngay.
     */
    @Transactional
    public List<AllocationRequestResponse> propose(UUID projectId, ProposeAllocationRequest body) {
        Project project = projectRepository.findForUpdate(projectId)
                .orElseThrow(() -> new BusinessException(ErrorCode.PROJECT_NOT_FOUND));
        if (project.isClosed()) {
            throw new BusinessException(ErrorCode.PROJECT_CLOSED);
        }
        int percent = requirePercent(body.percent());
        LocalDate today = today();
        LocalDate from = body.fromDate();
        LocalDate to = body.toDate();
        if ((to != null && to.isBefore(from)) || from.isBefore(today)
                || !AllocationApplier.insideProject(project, from, to)) {
            throw new BusinessException(ErrorCode.ALLOCATION_DATES_INVALID);
        }
        boolean managesProject = accessService.can(projectId, ProjectAction.MANAGE_MEMBERS);
        Optional<UUID> me = currentUserProvider.employeeId();
        // Sắp theo id: khóa theo người luôn cùng thứ tự, hai lô chồng người không chờ nhau vòng tròn.
        List<UUID> ids = body.employeeIds().stream().distinct().sorted().toList();
        Map<UUID, EmployeeSummary> employees = employeeQueryService.findByIds(ids).stream()
                .collect(Collectors.toMap(EmployeeSummary::id, Function.identity()));
        String note = blankToNull(body.note());

        // Kiểm tra hết cả lô trước khi lưu ai: một người không hợp lệ thì không ai được gửi.
        for (UUID id : ids) {
            EmployeeSummary employee = employees.get(id);
            if (employee == null) {
                throw new BusinessException(ErrorCode.PROJECT_EMPLOYEE_INVALID);
            }
            if (!managesProject && !proposesForStaff(me, employee)) {
                throw new BusinessException(ErrorCode.PROJECT_ACTION_FORBIDDEN);
            }
            requireAvailable(employee, from);
            applier.requireNotPm(projectId, id, from, to);
            limitChecker.lock(id);
            boolean pendingHere = requestRepository.findOverlapping(id, AllocationRequestStatus.PENDING, from,
                            to == null ? OPEN_END : to).stream()
                    .anyMatch(request -> request.getProjectId().equals(projectId));
            if (pendingHere) {
                throw new BusinessException(ErrorCode.ALLOCATION_REQUEST_PENDING,
                        "Employee " + employee.employeeCode() + " already has a pending request for these dates");
            }
            limitChecker.require(id, employee.employeeCode(), projectId, from, to, percent, true, today);
        }

        List<AllocationRequest> created = new ArrayList<>();
        for (UUID id : ids) {
            AllocationRequest request = new AllocationRequest();
            request.setProjectId(projectId);
            request.setEmployeeId(id);
            request.setPercent(percent);
            request.setFromDate(from);
            request.setToDate(to);
            request.setNote(note);
            request.setRequestedByEmployeeId(me.orElse(null));
            created.add(requestRepository.save(request));
        }
        requestRepository.flush();
        // Gửi duyệt sau khi cả lô hợp lệ. Bên tạo giữ mọi ghế thì bộ máy duyệt ngay và handler áp luôn trong lần gọi này.
        for (AllocationRequest request : created) {
            EmployeeSummary employee = employees.get(request.getEmployeeId());
            ApprovalSummary approval = approvalService.submit(submission(project, request, employee));
            request.setApprovalRequestId(approval.id());
        }
        requestRepository.flush();
        log.info("{} allocation request(s) created for project {}", created.size(), project.getCode());
        return responses(created);
    }

    /**
     * Người duyệt, một bước, cần đủ (to-chuc-va-luat-duyet.md mục 4):
     * <ul>
     *     <li>Phía nhân sự: trưởng phòng của người được đề xuất (vắng dài thì cấp trên). Chính họ là trưởng phòng, hoặc
     *     phòng trống trưởng: giám đốc. Không dùng quản lý trực tiếp vì trưởng team không duyệt phân bổ, chỉ theo dõi.</li>
     *     <li>Phía dự án: PM; PM vắng dài thì trưởng phòng chủ quản, rồi giám đốc.</li>
     * </ul>
     * Tự tính ghế phía nhân sự, không truyền thẳng {@code departmentHeadOf}: hàm đó có thể trả về chính người được đề
     * xuất, và nếu người đó cũng là người tạo thì ghế được ghi đồng ý sẵn, tức tự duyệt cho mình.
     */
    private SubmitApproval submission(Project project, AllocationRequest request, EmployeeSummary employee) {
        Optional<UUID> staffSide = staffSide(employee.id());
        UUID projectSide = projectSide(project);
        List<UUID> seats = new ArrayList<>();
        staffSide.ifPresent(seats::add);
        seats.add(projectSide);
        List<StepSpec> steps = new ArrayList<>();
        steps.add(StepSpec.specific(STEP_NAME, ApprovalMode.ALL, seats).withRequesterApproval());
        boolean director = orgQueryService.directorId().filter(employee.id()::equals).isPresent();
        if (staffSide.isEmpty() && !director) {
            // Công ty chưa có giám đốc và phòng trống trưởng: HR văn phòng của người được đề xuất giữ phía nhân sự.
            steps.add(StepSpec.of(HR_STEP_NAME, ApproverRule.OFFICE_HR));
        }
        // Người được đề xuất và trưởng team của họ theo dõi được đơn, không duyệt.
        Set<UUID> watchers = new LinkedHashSet<>();
        watchers.add(employee.id());
        orgQueryService.managerOf(employee.id()).filter(id -> !seats.contains(id)).ifPresent(watchers::add);
        return new SubmitApproval(ApprovalType.ALLOCATION, request.getId(), title(project, request, employee),
                request.getNote(), steps, List.copyOf(watchers), employee.id());
    }

    private Optional<UUID> staffSide(UUID employeeId) {
        Optional<UUID> head = orgDirectory.departmentHeadOf(employeeId);
        if (head.isPresent()) {
            return head;
        }
        return orgQueryService.directorId().filter(director -> !director.equals(employeeId));
    }

    private UUID projectSide(Project project) {
        Optional<UUID> pm = memberRepository.findByProjectIdAndRoleAndToDateIsNull(project.getId(), ProjectRole.PM)
                .map(ProjectMember::getEmployeeId);
        return Stream.of(pm, orgQueryService.headOfDepartment(project.getOwnerDepartmentId()),
                        orgQueryService.directorId())
                .flatMap(Optional::stream)
                .filter(this::isPresent)
                .findFirst()
                .or(() -> pm)
                .orElseThrow(() -> new IllegalStateException("Project " + project.getCode() + " has no PM"));
    }

    // ===== Xem =====

    /** Đề xuất của dự án, mới nhất trước. Người xem được % phân bổ của dự án mới xem được. */
    @Transactional(readOnly = true)
    public List<AllocationRequestResponse> listForProject(UUID projectId, AllocationRequestStatus status) {
        accessService.require(projectId, ProjectAction.VIEW_ALLOCATION);
        List<AllocationRequest> requests = status == null
                ? requestRepository.findTop100ByProjectIdOrderByCreatedAtDesc(projectId)
                : requestRepository.findByProjectIdAndStatus(projectId, status).stream()
                .sorted(Comparator.comparing(AllocationRequest::getCreatedAt).reversed())
                .toList();
        return responses(requests);
    }

    /**
     * Người này còn trống bao nhiêu % trong [from, to] nếu đề xuất vào dự án này: không tính phần của chính dự án (sẽ
     * được thay), có tính đề xuất đang chờ ở dự án khác. Chỉ người tạo được đề xuất cho người đó mới xem được.
     */
    @Transactional(readOnly = true)
    public AvailabilityResponse availability(UUID projectId, UUID employeeId, LocalDate from, LocalDate to) {
        if (!projectRepository.existsById(projectId)) {
            throw new BusinessException(ErrorCode.PROJECT_NOT_FOUND);
        }
        EmployeeSummary employee = employeeQueryService.findById(employeeId)
                .orElseThrow(() -> new BusinessException(ErrorCode.PROJECT_EMPLOYEE_INVALID));
        if (!accessService.can(projectId, ProjectAction.MANAGE_MEMBERS)
                && !proposesForStaff(currentUserProvider.employeeId(), employee)) {
            throw new BusinessException(ErrorCode.PROJECT_ACTION_FORBIDDEN);
        }
        LocalDate start = laterOf(from == null ? today() : from, today());
        if (to != null && to.isBefore(start)) {
            throw new BusinessException(ErrorCode.ALLOCATION_DATES_INVALID);
        }
        List<Segment> segments = limitChecker.segments(employeeId, start, to, projectId, true);
        int limit = limitChecker.limit();
        return new AvailabilityResponse(ProjectPeople.toPerson(employee), start, to,
                AllocationLimit.minFree(segments, limit), segments(segments, limit));
    }

    /**
     * Lịch phân bổ của một người trên mọi dự án (đã duyệt và đang chờ). Xem được: chính người đó, cấp trên trên sơ đồ tổ
     * chức, giám đốc, người có {@code allocation:read} (HR) hoặc {@code project:manage}.
     */
    @Transactional(readOnly = true)
    public PersonAllocationsResponse personSchedule(UUID employeeId, LocalDate from, LocalDate to) {
        EmployeeSummary employee = employeeQueryService.findById(employeeId)
                .orElseThrow(() -> new BusinessException(ErrorCode.PROJECT_EMPLOYEE_INVALID));
        requireScheduleReader(employeeId);
        LocalDate start = from == null ? today() : from;
        LocalDate end = to == null ? start.plusDays(DEFAULT_SCHEDULE_DAYS) : to;
        if (end.isBefore(start)) {
            throw new BusinessException(ErrorCode.ALLOCATION_DATES_INVALID);
        }
        List<ProjectMember> rows = memberRepository.findOverlapping(employeeId, start, end).stream()
                .filter(row -> row.getAllocationPercent() != null)
                .toList();
        List<AllocationRequest> pending = requestRepository.findOverlapping(employeeId,
                AllocationRequestStatus.PENDING, start, end);
        Map<UUID, Project> projects = projectRepository.findAllById(Stream.concat(
                        rows.stream().map(ProjectMember::getProjectId),
                        pending.stream().map(AllocationRequest::getProjectId)).distinct().toList()).stream()
                .collect(Collectors.toMap(Project::getId, Function.identity()));

        List<PersonAllocationItem> items = new ArrayList<>();
        rows.forEach(row -> items.add(item(projects.get(row.getProjectId()), row.getRole(),
                row.getAllocationPercent(), row.getFromDate(), row.getToDate(), AllocationRequestStatus.APPROVED,
                null)));
        pending.forEach(request -> items.add(item(projects.get(request.getProjectId()), ProjectRole.MEMBER,
                request.getPercent(), request.getFromDate(), request.getToDate(), AllocationRequestStatus.PENDING,
                request.getId())));
        items.sort(Comparator.comparing(PersonAllocationItem::fromDate).thenComparing(PersonAllocationItem::projectCode));
        List<Segment> segments = limitChecker.segments(employeeId, start, end, null, true);
        return new PersonAllocationsResponse(ProjectPeople.toPerson(employee), start, end, items,
                segments(segments, limitChecker.limit()));
    }

    // ===== Kết thúc sớm =====

    /**
     * Kết thúc sớm phân bổ của một thành viên, không cần duyệt vì chỉ trả lại thời gian. Dòng bắt đầu sau ngày cuối bị xóa,
     * đề xuất đang chờ cho sau ngày cuối bị rút. Rời ngay thì việc đang mở về "chưa giao".
     *
     * @param lastDay ngày cuối còn ở dự án, từ hôm nay trở đi; null = rời ngay (hôm nay không còn quyền)
     */
    @Transactional
    public void end(UUID projectId, UUID employeeId, LocalDate lastDay) {
        accessService.require(projectId, ProjectAction.MANAGE_MEMBERS);
        LocalDate today = today();
        if (lastDay != null && lastDay.isBefore(today)) {
            throw new BusinessException(ErrorCode.ALLOCATION_DATES_INVALID);
        }
        LocalDate last = lastDay == null ? today.minusDays(1) : lastDay;
        // Rút đề xuất cho sau ngày cuối TRƯỚC khi khóa dòng dự án: lúc duyệt, bộ máy duyệt khóa đơn rồi mới khóa dự án;
        // cùng thứ tự thì kết thúc sớm và duyệt cùng lúc không chờ nhau vòng tròn. Lỗi phía sau thì cả hai quay lại.
        requestRepository.findOverlapping(employeeId, AllocationRequestStatus.PENDING, last.plusDays(1), OPEN_END)
                .stream()
                .filter(request -> request.getProjectId().equals(projectId))
                .forEach(request -> approvalService.withdrawByModule(ApprovalType.ALLOCATION, request.getId(),
                        "Phân bổ đã kết thúc sớm"));
        Project project = projectRepository.findForUpdate(projectId)
                .orElseThrow(() -> new BusinessException(ErrorCode.PROJECT_NOT_FOUND));
        if (project.isClosed()) {
            throw new BusinessException(ErrorCode.PROJECT_CLOSED);
        }
        List<ProjectMember> rows = memberRepository.findAllByProjectId(projectId).stream()
                .filter(row -> row.getEmployeeId().equals(employeeId) && row.getRole() == ProjectRole.MEMBER)
                .filter(row -> row.getToDate() == null || row.getToDate().isAfter(last))
                .toList();
        if (rows.isEmpty()) {
            throw new BusinessException(ErrorCode.ALLOCATION_MEMBER_NOT_FOUND);
        }
        for (ProjectMember row : rows) {
            if (row.getFromDate().isAfter(last)) {
                memberRepository.delete(row);
            } else {
                row.setToDate(last);
            }
        }
        memberRepository.flush();
        if (last.isBefore(today)) {
            staffingService.unassignOpenTasks(projectId, employeeId);
        }
        auditService.record(ProjectService.event(AuditAction.ALLOCATION_ENDED, project)
                .meta("employeeId", employeeId.toString())
                .meta("lastDay", last.toString()));
        eventPublisher.publishEvent(new AllocationChangedEvent(project.getId(), project.getCode(), employeeId,
                last.plusDays(1), null, 0));
    }

    // ===== Rút khi dự án hoặc người thay đổi =====

    /** Dự án đóng hoặc đổi PM: rút mọi đề xuất đang chờ, người tạo gửi lại cho PM mới nếu còn cần. */
    @Transactional
    public int withdrawPendingOfProject(UUID projectId, String reason) {
        List<AllocationRequest> pending = requestRepository.findByProjectIdAndStatus(projectId,
                AllocationRequestStatus.PENDING);
        pending.forEach(request -> approvalService.withdrawByModule(ApprovalType.ALLOCATION, request.getId(),
                reason));
        return pending.size();
    }

    /** Người được đề xuất nghỉ việc: rút mọi đề xuất đang chờ về họ. */
    @Transactional
    public int withdrawPendingOfEmployee(UUID employeeId, String reason) {
        List<AllocationRequest> pending = requestRepository.findByEmployeeIdAndStatus(employeeId,
                AllocationRequestStatus.PENDING);
        pending.forEach(request -> approvalService.withdrawByModule(ApprovalType.ALLOCATION, request.getId(),
                reason));
        return pending.size();
    }

    // ===== Hỗ trợ =====

    private void requireScheduleReader(UUID employeeId) {
        if (currentUserProvider.hasPermission(PermissionCodes.ALLOCATION_READ)
                || currentUserProvider.hasPermission(PermissionCodes.PROJECT_MANAGE)) {
            return;
        }
        Optional<UUID> me = currentUserProvider.employeeId();
        boolean allowed = me.isPresent() && (me.get().equals(employeeId)
                || me.equals(orgQueryService.directorId())
                || orgQueryService.subordinatesOf(me.get(), false).contains(employeeId));
        if (!allowed) {
            throw new BusinessException(ErrorCode.FORBIDDEN);
        }
    }

    /**
     * Phía nhân sự tự đề xuất, không cần quyền trên dự án: trưởng phòng đưa người trong phòng vào dự án, hoặc trưởng
     * phòng tự đưa chính mình (giám đốc duyệt phía nhân sự). Nhân viên không tự đề xuất.
     */
    private boolean proposesForStaff(Optional<UUID> me, EmployeeSummary employee) {
        if (me.isEmpty()) {
            return false;
        }
        if (me.get().equals(employee.id())) {
            return !orgQueryService.departmentsHeadedBy(me.get()).isEmpty();
        }
        return orgQueryService.departmentHeadOf(employee.id()).filter(me.get()::equals).isPresent();
    }

    /** Còn làm, không nghỉ dài hạn; người sắp vào làm thì phân bổ không bắt đầu trước ngày vào làm. */
    private static void requireAvailable(EmployeeSummary employee, LocalDate from) {
        if (employee.status() == EmployeeStatus.TERMINATED || employee.status() == EmployeeStatus.ON_LEAVE) {
            throw new BusinessException(ErrorCode.PROJECT_EMPLOYEE_NOT_ACTIVE,
                    "Employee " + employee.employeeCode() + " is " + employee.status());
        }
        if (employee.hireDate() != null && from.isBefore(employee.hireDate())) {
            throw new BusinessException(ErrorCode.ALLOCATION_DATES_INVALID,
                    "Employee " + employee.employeeCode() + " starts on " + employee.hireDate());
        }
    }

    private boolean isPresent(UUID employeeId) {
        return employeeQueryService.findById(employeeId)
                .filter(employee -> employee.status() == EmployeeStatus.ACTIVE)
                .isPresent();
    }

    private List<AllocationRequestResponse> responses(Collection<AllocationRequest> requests) {
        if (requests.isEmpty()) {
            return List.of();
        }
        Map<UUID, Person> persons = people.of(requests.stream()
                .flatMap(request -> Stream.of(request.getEmployeeId(), request.getRequestedByEmployeeId()))
                .filter(Objects::nonNull)
                .toList());
        Map<UUID, Project> projects = projectRepository.findAllById(requests.stream()
                        .map(AllocationRequest::getProjectId).distinct().toList()).stream()
                .collect(Collectors.toMap(Project::getId, Function.identity()));
        return requests.stream().map(request -> {
            Project project = projects.get(request.getProjectId());
            return new AllocationRequestResponse(request.getId(), project.getId(), project.getCode(),
                    project.getName(), persons.get(request.getEmployeeId()), request.getPercent(),
                    request.getFromDate(), request.getToDate(), request.getNote(), request.getStatus(),
                    request.getRequestedByEmployeeId() == null ? null : persons.get(request.getRequestedByEmployeeId()),
                    request.getApprovalRequestId(), request.getCreatedAt(), request.getDecidedAt());
        }).toList();
    }

    private static PersonAllocationItem item(Project project, ProjectRole role, int percent, LocalDate from,
                                             LocalDate to, AllocationRequestStatus status, UUID requestId) {
        return new PersonAllocationItem(project.getId(), project.getCode(), project.getName(), project.isClosed(),
                role, percent, from, to, status, requestId);
    }

    private static List<AllocationSegment> segments(List<Segment> segments, int limit) {
        return segments.stream()
                .map(segment -> new AllocationSegment(segment.from(), segment.to(), segment.approvedPercent(),
                        segment.heldPercent(), segment.freePercent(limit)))
                .toList();
    }

    private static String title(Project project, AllocationRequest request, EmployeeSummary employee) {
        String period = request.getToDate() == null
                ? "từ " + DAY.format(request.getFromDate())
                : DAY.format(request.getFromDate()) + " - " + DAY.format(request.getToDate());
        String title = "Phân bổ %s %d%% vào dự án %s (%s)".formatted(employee.fullName(), request.getPercent(),
                project.getCode(), period);
        return title.length() <= TITLE_MAX ? title : title.substring(0, TITLE_MAX);
    }

    private static int requirePercent(Integer percent) {
        if (percent == null || !ProjectConstants.isValidAllocationPercent(percent)) {
            throw new BusinessException(ErrorCode.PROJECT_ALLOCATION_PERCENT_INVALID);
        }
        return percent;
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    private static LocalDate laterOf(LocalDate left, LocalDate right) {
        return left.isAfter(right) ? left : right;
    }

    private LocalDate today() {
        return LocalDate.now(clock.withZone(OrgConstants.BUSINESS_ZONE));
    }
}
