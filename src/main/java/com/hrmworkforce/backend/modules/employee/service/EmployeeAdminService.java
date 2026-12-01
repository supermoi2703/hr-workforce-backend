package com.hrmworkforce.backend.modules.employee.service;

import com.hrmworkforce.backend.common.exception.BusinessException;
import com.hrmworkforce.backend.common.exception.ErrorCode;
import com.hrmworkforce.backend.common.security.CurrentUserProvider;
import com.hrmworkforce.backend.common.security.DataScope;
import com.hrmworkforce.backend.common.util.EmailUtils;
import com.hrmworkforce.backend.modules.audit.enums.AuditAction;
import com.hrmworkforce.backend.modules.audit.service.AuditService;
import com.hrmworkforce.backend.modules.datascope.service.DataScopeService;
import com.hrmworkforce.backend.modules.employee.dto.EmployeeSearchCriteria;
import com.hrmworkforce.backend.modules.employee.dto.EmployeeSummary;
import com.hrmworkforce.backend.modules.employee.dto.request.EmployeeRequest;
import com.hrmworkforce.backend.modules.employee.dto.request.EmployeeStatusRequest;
import com.hrmworkforce.backend.modules.employee.dto.response.EmployeeDetailResponse;
import com.hrmworkforce.backend.modules.employee.dto.response.EmployeeListItem;
import com.hrmworkforce.backend.modules.employee.dto.response.EmployeeStatusResponse;
import com.hrmworkforce.backend.modules.employee.entity.Employee;
import com.hrmworkforce.backend.modules.employee.enums.EmployeeStatus;
import com.hrmworkforce.backend.modules.employee.event.EmployeeStatusChangedEvent;
import com.hrmworkforce.backend.modules.employee.event.EmployeeWorkEmailChangedEvent;
import com.hrmworkforce.backend.modules.employee.repository.EmployeeRepository;
import com.hrmworkforce.backend.modules.employee.repository.EmployeeSpecifications;
import com.hrmworkforce.backend.modules.employee.spi.EmployeeAccountDirectory;
import com.hrmworkforce.backend.modules.user.constant.PermissionCodes;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Stream;

/**
 * Hồ sơ nhân viên cho HR (06 A5). Mọi API trong phạm vi DataScopeService:
 * <ul>
 *     <li>xem: employee:read (Manager: đội, HR: văn phòng, HR_COMPANY / Admin: tất cả); Manager không thấy thông tin
 *     cá nhân;</li>
 *     <li>tạo / sửa / đổi trạng thái: employee:manage; HR có phạm vi hẹp hơn ALL chỉ thao tác trong văn phòng của
 *     mình (chuyển văn phòng là việc của HR toàn công ty, hoặc của điều chuyển 1.9).</li>
 * </ul>
 * Văn phòng / phòng / team / chức vụ của hồ sơ đã nhận việc đổi qua điều chuyển (1.9, module transfer); ở đây chỉ sửa
 * được khi hồ sơ còn ONBOARDING.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class EmployeeAdminService {

    /** Trạng thái được chuyển sang, theo trạng thái hiện tại. TERMINATED → ACTIVE là vào làm lại. */
    private static final Map<EmployeeStatus, Set<EmployeeStatus>> TRANSITIONS = Map.of(
            EmployeeStatus.ONBOARDING, EnumSet.of(EmployeeStatus.ACTIVE, EmployeeStatus.TERMINATED),
            EmployeeStatus.ACTIVE, EnumSet.of(EmployeeStatus.ON_LEAVE, EmployeeStatus.TERMINATED),
            EmployeeStatus.ON_LEAVE, EnumSet.of(EmployeeStatus.ACTIVE, EmployeeStatus.TERMINATED),
            EmployeeStatus.TERMINATED, EnumSet.of(EmployeeStatus.ACTIVE));

    private final EmployeeRepository employeeRepository;
    private final EmployeeProfileSupport support;
    private final EmployeeOrgRules orgRules;
    private final EmployeeQueryService employeeQueryService;
    private final EmployeeAccountDirectory accountDirectory;
    private final DataScopeService dataScopeService;
    private final CurrentUserProvider currentUser;
    private final AuditService auditService;
    private final ApplicationEventPublisher eventPublisher;
    private final EmployeeAvatarService avatarService;

    @Transactional(readOnly = true)
    public Page<EmployeeListItem> list(EmployeeSearchCriteria criteria, Pageable pageable) {
        Optional<Set<UUID>> visible = dataScopeService.visibleEmployeeIds(PermissionCodes.EMPLOYEE_READ);
        if (visible.isPresent() && visible.get().isEmpty()) {
            return Page.empty(pageable);
        }
        Specification<Employee> spec = Stream.of(
                        EmployeeSpecifications.officeId(criteria.officeId()),
                        EmployeeSpecifications.departmentId(criteria.departmentId()),
                        EmployeeSpecifications.teamId(criteria.teamId()),
                        EmployeeSpecifications.status(criteria.status()),
                        EmployeeSpecifications.keyword(criteria.keyword()),
                        visible.map(EmployeeSpecifications::idIn).orElse(null))
                .filter(Objects::nonNull)
                .reduce((root, query, cb) -> cb.conjunction(), Specification::and);
        Page<Employee> page = employeeRepository.findAll(spec, pageable);
        // Tài khoản và ảnh của cả trang: mỗi thứ một lần hỏi
        List<UUID> pageIds = page.getContent().stream().map(Employee::getId).toList();
        Set<UUID> withAccount = accountDirectory.accountsOf(pageIds).keySet();
        Map<UUID, String> avatars = avatarService.urlsOf(pageIds);
        return page.map(e -> new EmployeeListItem(e.getId(), e.getEmployeeCode(), e.getFullName(), e.getWorkEmail(),
                e.getOfficeId(), e.getDepartmentId(), e.getTeamId(), e.getPositionId(), e.getLevel(),
                e.getEmploymentType(), e.getStatus(), e.getHireDate(), e.getTerminationDate(),
                withAccount.contains(e.getId()), avatars.get(e.getId())));
    }

    @Transactional(readOnly = true)
    public EmployeeDetailResponse get(UUID id) {
        return support.toDetail(support.loadVisible(id, PermissionCodes.EMPLOYEE_READ));
    }

    /** Hồ sơ mới ở trạng thái ONBOARDING; employee_code do DB cấp. */
    @Transactional
    public EmployeeDetailResponse create(EmployeeRequest request) {
        requireOwnOffice(request.officeId());
        orgRules.requireValidUnits(request.officeId(), request.departmentId(), request.teamId(), request.positionId());
        String workEmail = EmailUtils.normalize(request.workEmail());
        if (employeeRepository.existsByWorkEmail(workEmail)) {
            throw new BusinessException(ErrorCode.EMAIL_ALREADY_EXISTS, "Work email is already used by another employee");
        }

        Employee employee = new Employee();
        applyJob(employee, request, workEmail);
        employee.setStatus(EmployeeStatus.ONBOARDING);
        support.applyPersonal(employee, request.personal());
        Employee saved = employeeRepository.saveAndFlush(employee);

        log.info("User {} created employee {}", currentUser.userId(), saved.getId());
        auditService.record(EmployeeProfileSupport.audit(AuditAction.EMPLOYEE_CREATED, saved)
                .meta("officeId", saved.getOfficeId().toString()));
        return support.toDetail(saved);
    }

    /** Thay toàn bộ thông tin (trừ trạng thái). Một bản ghi audit EMPLOYEE_UPDATED cho mỗi lần sửa có thay đổi. */
    @Transactional
    public EmployeeDetailResponse update(UUID id, EmployeeRequest request) {
        Employee employee = loadManageable(id);
        EmployeeProfileSupport.requireVersion(employee, request.version());
        if (employee.getStatus() != EmployeeStatus.ONBOARDING && unitsChanged(employee, request)) {
            // 1.9: người đã làm việc đổi đơn vị qua điều chuyển (có duyệt, có ngày hiệu lực). Hồ sơ chưa nhận việc vẫn sửa
            // trực tiếp được để chữa nhập sai trước ngày vào làm.
            throw new BusinessException(ErrorCode.EMPLOYEE_UNIT_CHANGE_REQUIRES_TRANSFER);
        }
        if (!request.officeId().equals(employee.getOfficeId())) {
            requireOwnOffice(request.officeId());
        }
        orgRules.requireValidUnits(request.officeId(), request.departmentId(), request.teamId(), request.positionId());
        String workEmail = EmailUtils.normalize(request.workEmail());
        String previousEmail = employee.getWorkEmail();
        if (!workEmail.equals(previousEmail) && employeeRepository.existsByWorkEmail(workEmail)) {
            throw new BusinessException(ErrorCode.EMAIL_ALREADY_EXISTS, "Work email is already used by another employee");
        }

        Map<String, Object> before = jobFields(employee);
        applyJob(employee, request, workEmail);
        List<String> personalChanged = support.applyPersonal(employee, request.personal());
        Map<String, Object> changes = diff(before, jobFields(employee));
        if (changes.isEmpty() && personalChanged.isEmpty()) {
            return support.toDetail(employee);
        }
        Employee saved = employeeRepository.saveAndFlush(employee);
        if (!workEmail.equals(previousEmail)) {
            // Module user đổi email tài khoản (cùng transaction; trùng tài khoản khác → lỗi, cả lần sửa quay lại)
            eventPublisher.publishEvent(new EmployeeWorkEmailChangedEvent(id, previousEmail, workEmail));
        }
        auditService.record(EmployeeProfileSupport.audit(AuditAction.EMPLOYEE_UPDATED, saved)
                .meta("changes", changes.isEmpty() ? null : changes)
                .meta("personalFields", personalChanged.isEmpty() ? null : personalChanged));
        return support.toDetail(saved);
    }

    /**
     * Đổi trạng thái. TERMINATED → module user khóa tài khoản; ON_LEAVE → bộ máy duyệt giao lại đơn đang chờ người
     * này (EmployeeStatusChangedEvent, cùng transaction).
     */
    @Transactional
    public EmployeeStatusResponse changeStatus(UUID id, EmployeeStatusRequest request) {
        Employee employee = loadManageable(id);
        EmployeeProfileSupport.requireVersion(employee, request.version());
        EmployeeStatus from = employee.getStatus();
        EmployeeStatus to = request.status();
        if (!TRANSITIONS.getOrDefault(from, Set.of()).contains(to)) {
            throw new BusinessException(ErrorCode.INVALID_EMPLOYEE_STATUS_TRANSITION,
                    "Cannot change employment status from " + from + " to " + to);
        }
        if (to == EmployeeStatus.TERMINATED) {
            if (request.terminationDate() == null || request.terminationDate().isBefore(employee.getHireDate())) {
                throw new BusinessException(ErrorCode.TERMINATION_DATE_REQUIRED);
            }
            employee.setTerminationDate(request.terminationDate());
        } else {
            employee.setTerminationDate(null);
        }
        employee.setStatus(to);
        Employee saved = employeeRepository.saveAndFlush(employee);

        log.info("User {} changed status of employee {}: {} -> {}", currentUser.userId(), id, from, to);
        auditService.record(EmployeeProfileSupport.audit(AuditAction.EMPLOYEE_STATUS_CHANGED, saved)
                .meta("from", from.name()).meta("to", to.name())
                .meta("terminationDate", saved.getTerminationDate() == null ? null
                        : saved.getTerminationDate().toString())
                .meta("reason", EmployeeProfileSupport.blankToNull(request.reason())));
        eventPublisher.publishEvent(new EmployeeStatusChangedEvent(id, from, to));

        List<String> warnings = (to == EmployeeStatus.TERMINATED || to == EmployeeStatus.ON_LEAVE)
                && orgRules.isUnitHead(id) ? List.of(EmployeeOrgRules.WARNING_UNIT_HEAD) : List.of();
        return new EmployeeStatusResponse(support.toDetail(saved), warnings);
    }

    private static boolean unitsChanged(Employee employee, EmployeeRequest request) {
        return !request.officeId().equals(employee.getOfficeId())
                || !request.departmentId().equals(employee.getDepartmentId())
                || !Objects.equals(request.teamId(), employee.getTeamId())
                || !request.positionId().equals(employee.getPositionId());
    }

    /** Trong phạm vi employee:manage; ngoài phạm vi → 404 như hồ sơ không tồn tại. */
    private Employee loadManageable(UUID id) {
        Employee employee = support.load(id);
        if (!dataScopeService.canAccessEmployee(PermissionCodes.EMPLOYEE_MANAGE, id)) {
            throw new BusinessException(ErrorCode.EMPLOYEE_NOT_FOUND);
        }
        return employee;
    }

    /** Phạm vi employee:manage hẹp hơn ALL (HR văn phòng) → chỉ được đặt hồ sơ vào văn phòng của mình. */
    private void requireOwnOffice(UUID officeId) {
        Optional<DataScope> scope = dataScopeService.scopeOf(PermissionCodes.EMPLOYEE_MANAGE);
        if (scope.isPresent() && scope.get() == DataScope.ALL) {
            return;
        }
        boolean ownOffice = currentUser.employeeId()
                .flatMap(employeeQueryService::findById)
                .map(EmployeeSummary::officeId)
                .map(officeId::equals)
                .orElse(false);
        if (!ownOffice) {
            throw new BusinessException(ErrorCode.EMPLOYEE_OUTSIDE_OFFICE);
        }
    }

    private static void applyJob(Employee e, EmployeeRequest request, String workEmail) {
        e.setFullName(request.fullName().trim());
        e.setWorkEmail(workEmail);
        e.setOfficeId(request.officeId());
        e.setDepartmentId(request.departmentId());
        e.setTeamId(request.teamId());
        e.setPositionId(request.positionId());
        e.setLevel(request.level());
        e.setEmploymentType(request.employmentType());
        e.setHireDate(request.hireDate());
    }

    /** Trường tổ chức / công việc dạng chuỗi để so sánh và ghi audit (thông tin cá nhân không ghi giá trị). */
    private static Map<String, Object> jobFields(Employee e) {
        Map<String, Object> fields = new LinkedHashMap<>();
        fields.put("fullName", e.getFullName());
        fields.put("workEmail", e.getWorkEmail());
        fields.put("officeId", Objects.toString(e.getOfficeId(), null));
        fields.put("departmentId", Objects.toString(e.getDepartmentId(), null));
        fields.put("teamId", Objects.toString(e.getTeamId(), null));
        fields.put("positionId", Objects.toString(e.getPositionId(), null));
        fields.put("level", Objects.toString(e.getLevel(), null));
        fields.put("employmentType", Objects.toString(e.getEmploymentType(), null));
        fields.put("hireDate", Objects.toString(e.getHireDate(), null));
        return fields;
    }

    private static Map<String, Object> diff(Map<String, Object> before, Map<String, Object> after) {
        Map<String, Object> changes = new LinkedHashMap<>();
        before.forEach((field, value) -> {
            if (!Objects.equals(value, after.get(field))) {
                Map<String, Object> change = new LinkedHashMap<>();
                change.put("before", value);
                change.put("after", after.get(field));
                changes.put(field, change);
            }
        });
        return changes;
    }
}
