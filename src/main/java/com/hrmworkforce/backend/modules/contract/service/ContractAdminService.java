package com.hrmworkforce.backend.modules.contract.service;

import com.hrmworkforce.backend.common.exception.BusinessException;
import com.hrmworkforce.backend.common.exception.ErrorCode;
import com.hrmworkforce.backend.common.security.CurrentUserProvider;
import com.hrmworkforce.backend.modules.audit.dto.AuditEvent;
import com.hrmworkforce.backend.modules.audit.enums.AuditAction;
import com.hrmworkforce.backend.modules.audit.enums.AuditTargetType;
import com.hrmworkforce.backend.modules.audit.service.AuditService;
import com.hrmworkforce.backend.modules.contract.dto.ContractDtos.ContractDetail;
import com.hrmworkforce.backend.modules.contract.dto.ContractDtos.ContractListItem;
import com.hrmworkforce.backend.modules.contract.dto.ContractDtos.CreateContractRequest;
import com.hrmworkforce.backend.modules.contract.dto.ContractDtos.EndContractRequest;
import com.hrmworkforce.backend.modules.contract.dto.ContractDtos.SalaryAmounts;
import com.hrmworkforce.backend.modules.contract.dto.ContractDtos.SalaryRequest;
import com.hrmworkforce.backend.modules.contract.dto.ContractDtos.SalaryResponse;
import com.hrmworkforce.backend.modules.contract.dto.ContractDtos.UpdateContractRequest;
import com.hrmworkforce.backend.modules.contract.entity.ContractSalary;
import com.hrmworkforce.backend.modules.contract.entity.EmploymentContract;
import com.hrmworkforce.backend.modules.contract.enums.ContractState;
import com.hrmworkforce.backend.modules.contract.enums.ContractType;
import com.hrmworkforce.backend.modules.contract.repository.ContractSalaryRepository;
import com.hrmworkforce.backend.modules.contract.repository.ContractSpecifications;
import com.hrmworkforce.backend.modules.contract.repository.EmploymentContractRepository;
import com.hrmworkforce.backend.modules.datascope.service.DataScopeService;
import com.hrmworkforce.backend.modules.employee.dto.EmployeeSummary;
import com.hrmworkforce.backend.modules.employee.enums.EmployeeStatus;
import com.hrmworkforce.backend.modules.employee.service.EmployeeEmploymentService;
import com.hrmworkforce.backend.modules.employee.service.EmployeeQueryService;
import com.hrmworkforce.backend.modules.policy.service.PolicySettings;
import com.hrmworkforce.backend.modules.user.constant.PermissionCodes;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashMap;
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
 * Hợp đồng và lịch sử lương cho HR (06 A6), trong phạm vi DataScopeService của contract:read / contract:manage.
 * <ul>
 *     <li>Hợp đồng chưa bắt đầu sửa / xóa được; đã bắt đầu thì chỉ kết thúc sớm.</li>
 *     <li>Mức lương đã có hiệu lực là bất biến. Sai thì thêm mức mới, được chọn ngày quá khứ, bắt buộc lý do; cùng ngày
 *     thì mức tạo sau thắng và mức cũ còn trong lịch sử. Chênh lệch kỳ đã khóa xử lý ở kỳ sau (payroll.md mục 8).</li>
 *     <li>Số tiền không ghi audit, không ghi log: audit đọc được bởi người không có quyền xem lương.</li>
 * </ul>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ContractAdminService {

    static final String EXPIRY_WARNING_DAYS = "contract.expiry_warning_days";
    private static final int MAX_EXPIRY_DAYS = 365;

    private final EmploymentContractRepository contractRepository;
    private final ContractSalaryRepository salaryRepository;
    private final ContractQueryService contractQueryService;
    private final EmployeeQueryService employeeQueryService;
    private final EmployeeEmploymentService employmentService;
    private final DataScopeService dataScopeService;
    private final CurrentUserProvider currentUser;
    private final PolicySettings policySettings;
    private final AuditService auditService;
    private final JdbcTemplate jdbcTemplate;
    private final Clock clock;

    // ===== Đọc =====

    @Transactional(readOnly = true)
    public Page<ContractListItem> list(UUID employeeId, UUID officeId, ContractType type, ContractState state,
                                       String keyword, Pageable pageable) {
        Optional<Set<UUID>> visible = dataScopeService.visibleEmployeeIds(PermissionCodes.CONTRACT_READ);
        if (visible.isPresent() && visible.get().isEmpty()) {
            return Page.empty(pageable);
        }
        Specification<EmploymentContract> spec = Stream.of(
                        ContractSpecifications.employeeId(employeeId),
                        ContractSpecifications.keyword(keyword, employeeQueryService.idsMatching(keyword)),
                        ContractSpecifications.type(type),
                        ContractSpecifications.state(state, today()),
                        visible.map(ContractSpecifications::employeeIdIn).orElse(null),
                        officeId == null ? null
                                : ContractSpecifications.employeeIdIn(employeeQueryService.idsInOffice(officeId)))
                .filter(Objects::nonNull)
                .reduce((root, query, cb) -> cb.conjunction(), Specification::and);
        Page<EmploymentContract> page = contractRepository.findAll(spec, pageable);
        Map<UUID, EmployeeSummary> people = people(page.getContent().stream()
                .map(EmploymentContract::getEmployeeId).toList());
        return page.map(c -> toItem(c, people.get(c.getEmployeeId())));
    }

    /** Hợp đồng sắp hết hạn trong phạm vi. days null → tham số contract.expiry_warning_days. */
    @Transactional(readOnly = true)
    public List<ContractListItem> expiring(Integer days) {
        int window = days != null ? days : policySettings.getInt(EXPIRY_WARNING_DAYS);
        if (window < 1 || window > MAX_EXPIRY_DAYS) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR, "days must be between 1 and " + MAX_EXPIRY_DAYS);
        }
        LocalDate today = today();
        Optional<Set<UUID>> visible = dataScopeService.visibleEmployeeIds(PermissionCodes.CONTRACT_READ);
        List<EmploymentContract> contracts = contractQueryService.expiringContracts(today, today.plusDays(window))
                .stream()
                .filter(c -> visible.isEmpty() || visible.get().contains(c.getEmployeeId()))
                .toList();
        Map<UUID, EmployeeSummary> people = people(contracts.stream().map(EmploymentContract::getEmployeeId).toList());
        return contracts.stream().map(c -> toItem(c, people.get(c.getEmployeeId()))).toList();
    }

    @Transactional(readOnly = true)
    public ContractDetail get(UUID id) {
        return toDetail(loadInScope(id, PermissionCodes.CONTRACT_READ));
    }

    /** Hợp đồng và lương của chính mình, mới nhất trước. */
    @Transactional(readOnly = true)
    public List<ContractDetail> mine() {
        return contractRepository.findByEmployeeIdOrderByStartDateDesc(currentUser.requireEmployeeId()).stream()
                .map(this::toDetail).toList();
    }

    // ===== Hợp đồng =====

    @Transactional
    public ContractDetail create(CreateContractRequest request) {
        EmployeeSummary employee = employeeQueryService.findById(request.employeeId())
                .filter(e -> dataScopeService.canAccessEmployee(PermissionCodes.CONTRACT_MANAGE, e.id()))
                .orElseThrow(() -> new BusinessException(ErrorCode.EMPLOYEE_NOT_FOUND));
        if (employee.status() == EmployeeStatus.TERMINATED) {
            throw new BusinessException(ErrorCode.EMPLOYEE_TERMINATED);
        }
        lock(employee.id());
        String number = request.contractNumber().trim();
        if (contractRepository.existsByContractNumber(number)) {
            throw new BusinessException(ErrorCode.CONTRACT_NUMBER_EXISTS);
        }
        requireValidDates(employee, request.type(), request.startDate(), request.endDate());
        requireNoOverlap(employee.id(), request.startDate(), request.endDate(), null);

        EmploymentContract contract = new EmploymentContract();
        contract.setEmployeeId(employee.id());
        contract.setContractNumber(number);
        contract.setType(request.type());
        contract.setStartDate(request.startDate());
        contract.setEndDate(request.endDate());
        EmploymentContract saved = contractRepository.saveAndFlush(contract);

        ContractSalary salary = new ContractSalary();
        salary.setContractId(saved.getId());
        salary.setEmployeeId(employee.id());
        salary.setEffectiveFrom(request.startDate());
        applyAmounts(salary, request.salary());
        salaryRepository.saveAndFlush(salary);

        syncEmploymentType(saved);
        log.info("User {} created contract {} for employee {}", currentUser.userId(), saved.getId(), employee.id());
        auditService.record(audit(AuditAction.CONTRACT_CREATED, saved).meta("employeeId", employee.id().toString())
                .meta("type", saved.getType().name()).meta("startDate", saved.getStartDate().toString())
                .meta("endDate", Objects.toString(saved.getEndDate(), null)));
        return toDetail(saved);
    }

    /** Chỉ hợp đồng chưa bắt đầu. Thay cả mức lương đầu tiên. */
    @Transactional
    public ContractDetail update(UUID id, UpdateContractRequest request) {
        EmploymentContract contract = loadInScope(id, PermissionCodes.CONTRACT_MANAGE);
        lock(contract.getEmployeeId());
        requireVersion(contract, request.version());
        requireUpcoming(contract);
        String number = request.contractNumber().trim();
        if (contractRepository.existsByContractNumberAndIdNot(number, id)) {
            throw new BusinessException(ErrorCode.CONTRACT_NUMBER_EXISTS);
        }
        EmployeeSummary employee = employeeQueryService.findById(contract.getEmployeeId()).orElseThrow();
        requireValidDates(employee, request.type(), request.startDate(), request.endDate());
        requireNoOverlap(employee.id(), request.startDate(), request.endDate(), id);

        List<ContractSalary> salaries = salaryRepository.findByContractIdOrderByCreatedAtAscIdAsc(id);
        ContractSalary first = salaries.stream().min(Comparator.comparing(ContractSalary::getEffectiveFrom))
                .orElseThrow();
        for (ContractSalary salary : salaries) {
            if (salary != first && !inRange(salary.getEffectiveFrom(), request.startDate(), request.endDate())) {
                throw new BusinessException(ErrorCode.CONTRACT_SALARY_OUT_OF_RANGE);
            }
        }
        Map<String, Object> before = auditFields(contract);
        first.setEffectiveFrom(request.startDate());
        applyAmounts(first, request.salary());
        contract.setContractNumber(number);
        contract.setType(request.type());
        contract.setStartDate(request.startDate());
        contract.setEndDate(request.endDate());
        EmploymentContract saved = contractRepository.saveAndFlush(contract);
        syncEmploymentType(saved);
        Map<String, Object> changes = diff(before, auditFields(saved));
        auditService.record(audit(AuditAction.CONTRACT_UPDATED, saved)
                .meta("changes", changes.isEmpty() ? null : changes));
        return toDetail(saved);
    }

    /** Chỉ hợp đồng chưa bắt đầu. */
    @Transactional
    public void delete(UUID id) {
        EmploymentContract contract = loadInScope(id, PermissionCodes.CONTRACT_MANAGE);
        lock(contract.getEmployeeId());
        requireUpcoming(contract);
        remove(contract, "MANUAL");
    }

    /** Kết thúc sớm hơn ngày cuối hiện tại. Mức lương tương lai sau ngày kết thúc bị xóa. */
    @Transactional
    public ContractDetail end(UUID id, EndContractRequest request) {
        EmploymentContract contract = loadInScope(id, PermissionCodes.CONTRACT_MANAGE);
        lock(contract.getEmployeeId());
        requireVersion(contract, request.version());
        if (state(contract) == ContractState.ENDED) {
            throw new BusinessException(ErrorCode.CONTRACT_NOT_EDITABLE, "The contract has already ended");
        }
        LocalDate endDate = request.endDate();
        if (endDate.isBefore(contract.getStartDate())
                || (contract.getEndDate() != null && !endDate.isBefore(contract.getEndDate()))) {
            throw new BusinessException(ErrorCode.CONTRACT_INVALID_DATES,
                    "The new end date must be on or after the start date and before the current end date");
        }
        endAt(contract, endDate, request.reason().trim());
        return toDetail(contract);
    }

    // ===== Mức lương =====

    /** effectiveFrom không ở tương lai thì bắt buộc lý do (tăng lương hồi tố hoặc sửa nhầm). */
    @Transactional
    public ContractDetail addSalary(UUID contractId, SalaryRequest request) {
        EmploymentContract contract = loadInScope(contractId, PermissionCodes.CONTRACT_MANAGE);
        lock(contract.getEmployeeId());
        requireInContract(contract, request.effectiveFrom());
        // Hợp đồng chưa bắt đầu: mức đầu tiên sửa qua PUT hợp đồng. Thêm mức cùng ngày sẽ làm PUT sửa nhầm mức bị thay thế.
        if (state(contract) == ContractState.UPCOMING && request.effectiveFrom().equals(contract.getStartDate())) {
            throw new BusinessException(ErrorCode.CONTRACT_SALARY_LOCKED,
                    "Edit the contract to change the first salary of a contract that has not started");
        }
        String reason = blankToNull(request.reason());
        if (!request.effectiveFrom().isAfter(today()) && reason == null) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR,
                    "A reason is required for a salary effective today or earlier");
        }
        ContractSalary salary = new ContractSalary();
        salary.setContractId(contractId);
        salary.setEmployeeId(contract.getEmployeeId());
        salary.setEffectiveFrom(request.effectiveFrom());
        salary.setReason(reason);
        applyAmounts(salary, request.amounts());
        ContractSalary saved = salaryRepository.saveAndFlush(salary);
        auditService.record(auditSalary(AuditAction.CONTRACT_SALARY_ADDED, contract, saved));
        return toDetail(contract);
    }

    /** Chỉ mức ở tương lai, trừ mức đầu tiên của hợp đồng (sửa qua PUT hợp đồng). */
    @Transactional
    public ContractDetail updateSalary(UUID contractId, UUID salaryId, SalaryRequest request) {
        EmploymentContract contract = loadInScope(contractId, PermissionCodes.CONTRACT_MANAGE);
        lock(contract.getEmployeeId());
        ContractSalary salary = loadEditableSalary(contract, salaryId);
        requireInContract(contract, request.effectiveFrom());
        if (!request.effectiveFrom().isAfter(today())) {
            throw new BusinessException(ErrorCode.CONTRACT_SALARY_LOCKED,
                    "To change a salary already in effect, add a new one with a reason");
        }
        salary.setEffectiveFrom(request.effectiveFrom());
        salary.setReason(blankToNull(request.reason()));
        applyAmounts(salary, request.amounts());
        ContractSalary saved = salaryRepository.saveAndFlush(salary);
        auditService.record(auditSalary(AuditAction.CONTRACT_SALARY_UPDATED, contract, saved));
        return toDetail(contract);
    }

    /** Chỉ mức ở tương lai, trừ mức đầu tiên của hợp đồng. */
    @Transactional
    public ContractDetail deleteSalary(UUID contractId, UUID salaryId) {
        EmploymentContract contract = loadInScope(contractId, PermissionCodes.CONTRACT_MANAGE);
        lock(contract.getEmployeeId());
        ContractSalary salary = loadEditableSalary(contract, salaryId);
        salaryRepository.delete(salary);
        salaryRepository.flush();
        auditService.record(auditSalary(AuditAction.CONTRACT_SALARY_DELETED, contract, salary));
        return toDetail(contract);
    }

    // ===== Theo hồ sơ (ContractEmployeeListener, ContractEffectiveJob): không có kiểm tra phạm vi =====

    /**
     * Nhân viên nghỉ việc từ terminationDate: hợp đồng bắt đầu sau ngày đó bị xóa, hợp đồng còn chạy qua ngày đó kết thúc
     * tại ngày đó.
     */
    @Transactional
    public void closeForTermination(UUID employeeId, LocalDate terminationDate) {
        lock(employeeId);
        for (EmploymentContract contract : contractRepository.findByEmployeeIdOrderByStartDateDesc(employeeId)) {
            if (contract.getStartDate().isAfter(terminationDate)) {
                remove(contract, "EMPLOYEE_TERMINATED");
            } else if (contract.getEndDate() == null || contract.getEndDate().isAfter(terminationDate)) {
                endAt(contract, terminationDate, "EMPLOYEE_TERMINATED");
            }
        }
    }

    /**
     * Đồng bộ employment_type cho các hợp đồng đã tới ngày. Chạy lại an toàn.
     *
     * @return số hợp đồng đã xử lý
     */
    @Transactional
    public int syncDueContracts() {
        List<EmploymentContract> due = contractRepository
                .findByEmploymentSyncedFalseAndStartDateLessThanEqualOrderByStartDateAsc(today());
        due.forEach(this::syncEmploymentType);
        return due.size();
    }

    // ===== Tiện ích =====

    /** Hợp đồng đang chạy thì loại nhân viên đổi theo; hợp đồng đã kết thúc chỉ đánh dấu xong. */
    private void syncEmploymentType(EmploymentContract contract) {
        if (contract.isEmploymentSynced() || state(contract) == ContractState.UPCOMING) {
            return;
        }
        if (state(contract) == ContractState.ACTIVE) {
            employmentService.applyContractType(contract.getEmployeeId(), contract.getType().getEmploymentType());
        }
        contract.setEmploymentSynced(true);
        contractRepository.saveAndFlush(contract);
    }

    private void endAt(EmploymentContract contract, LocalDate endDate, String reason) {
        LocalDate today = today();
        salaryRepository.findByContractIdOrderByCreatedAtAscIdAsc(contract.getId()).stream()
                .filter(s -> s.getEffectiveFrom().isAfter(endDate) && s.getEffectiveFrom().isAfter(today))
                .forEach(salaryRepository::delete);
        contract.setEndDate(endDate);
        contractRepository.saveAndFlush(contract);
        auditService.record(audit(AuditAction.CONTRACT_ENDED, contract).meta("endDate", endDate.toString())
                .meta("reason", reason));
    }

    private void remove(EmploymentContract contract, String reason) {
        salaryRepository.deleteAll(salaryRepository.findByContractIdOrderByCreatedAtAscIdAsc(contract.getId()));
        salaryRepository.flush();
        contractRepository.delete(contract);
        contractRepository.flush();
        auditService.record(audit(AuditAction.CONTRACT_DELETED, contract).meta("reason", reason));
    }

    /** Ngoài phạm vi của permission → 404, không lộ là hợp đồng có tồn tại. */
    private EmploymentContract loadInScope(UUID id, String permission) {
        return contractRepository.findById(id)
                .filter(c -> dataScopeService.canAccessEmployee(permission, c.getEmployeeId()))
                .orElseThrow(() -> new BusinessException(ErrorCode.CONTRACT_NOT_FOUND));
    }

    private ContractSalary loadEditableSalary(EmploymentContract contract, UUID salaryId) {
        ContractSalary salary = salaryRepository.findById(salaryId)
                .filter(s -> s.getContractId().equals(contract.getId()))
                .orElseThrow(() -> new BusinessException(ErrorCode.CONTRACT_SALARY_NOT_FOUND));
        if (!salary.getEffectiveFrom().isAfter(today())
                || salary.getEffectiveFrom().equals(contract.getStartDate())) {
            throw new BusinessException(ErrorCode.CONTRACT_SALARY_LOCKED);
        }
        return salary;
    }

    /** Hai thao tác cùng lúc trên hợp đồng của một người chạy lần lượt, nên kiểm tra chồng lấn không bị lọt. */
    private void lock(UUID employeeId) {
        jdbcTemplate.query("select pg_advisory_xact_lock(hashtextextended(?, 0))", rs -> null,
                "contract:" + employeeId);
    }

    private void requireVersion(EmploymentContract contract, Long version) {
        if (!Objects.equals(contract.getVersion(), version)) {
            throw new BusinessException(ErrorCode.CONTRACT_VERSION_CONFLICT);
        }
    }

    private void requireUpcoming(EmploymentContract contract) {
        if (state(contract) != ContractState.UPCOMING) {
            throw new BusinessException(ErrorCode.CONTRACT_NOT_EDITABLE);
        }
    }

    private static void requireValidDates(EmployeeSummary employee, ContractType type, LocalDate start, LocalDate end) {
        boolean indefinite = type == ContractType.INDEFINITE;
        if (indefinite != (end == null) || (end != null && end.isBefore(start))
                || start.isBefore(employee.hireDate())) {
            throw new BusinessException(ErrorCode.CONTRACT_INVALID_DATES);
        }
    }

    private void requireNoOverlap(UUID employeeId, LocalDate start, LocalDate end, UUID ignoredContractId) {
        boolean overlap = contractRepository.findByEmployeeIdOrderByStartDateDesc(employeeId).stream()
                .filter(c -> !c.getId().equals(ignoredContractId))
                .anyMatch(c -> (end == null || !c.getStartDate().isAfter(end))
                        && (c.getEndDate() == null || !c.getEndDate().isBefore(start)));
        if (overlap) {
            throw new BusinessException(ErrorCode.CONTRACT_OVERLAP);
        }
    }

    private static void requireInContract(EmploymentContract contract, LocalDate date) {
        if (!inRange(date, contract.getStartDate(), contract.getEndDate())) {
            throw new BusinessException(ErrorCode.CONTRACT_SALARY_OUT_OF_RANGE);
        }
    }

    private static boolean inRange(LocalDate date, LocalDate start, LocalDate end) {
        return !date.isBefore(start) && (end == null || !date.isAfter(end));
    }

    private static void applyAmounts(ContractSalary salary, SalaryAmounts amounts) {
        salary.setBaseSalary(amounts.baseSalary());
        salary.setLunchAllowance(amounts.lunchAllowance() != null ? amounts.lunchAllowance() : BigDecimal.ZERO);
        salary.setOtherAllowance(amounts.otherAllowance() != null ? amounts.otherAllowance() : BigDecimal.ZERO);
        salary.setInsuranceSalary(amounts.insuranceSalary() != null ? amounts.insuranceSalary() : amounts.baseSalary());
    }

    private ContractDetail toDetail(EmploymentContract contract) {
        List<ContractSalary> salaries = salaryRepository.findByContractIdOrderByCreatedAtAscIdAsc(contract.getId());
        Set<UUID> replaced = SalaryTimeline.replacedIds(salaries);
        List<SalaryResponse> history = salaries.stream()
                .sorted(Comparator.comparing(ContractSalary::getEffectiveFrom)
                        .thenComparing(ContractSalary::getCreatedAt).reversed())
                .map(s -> new SalaryResponse(s.getId(), s.getEffectiveFrom(), s.getBaseSalary(), s.getLunchAllowance(),
                        s.getOtherAllowance(), s.getInsuranceSalary(), s.getReason(), replaced.contains(s.getId()),
                        s.getCreatedAt()))
                .toList();
        EmployeeSummary employee = employeeQueryService.findById(contract.getEmployeeId()).orElse(null);
        return new ContractDetail(toItem(contract, employee), history, contract.getVersion());
    }

    private ContractListItem toItem(EmploymentContract c, EmployeeSummary employee) {
        return new ContractListItem(c.getId(), c.getEmployeeId(), employee == null ? null : employee.employeeCode(),
                employee == null ? null : employee.fullName(), c.getContractNumber(), c.getType(), state(c),
                c.getStartDate(), c.getEndDate());
    }

    private Map<UUID, EmployeeSummary> people(Collection<UUID> employeeIds) {
        return employeeQueryService.findByIds(Set.copyOf(employeeIds)).stream()
                .collect(Collectors.toMap(EmployeeSummary::id, Function.identity()));
    }

    private ContractState state(EmploymentContract c) {
        return ContractState.of(c.getStartDate(), c.getEndDate(), today());
    }

    private LocalDate today() {
        return LocalDate.now(clock);
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    private static AuditEvent audit(AuditAction action, EmploymentContract contract) {
        return AuditEvent.of(action).target(AuditTargetType.CONTRACT, contract.getId().toString(),
                contract.getContractNumber()).subjectEmployee(contract.getEmployeeId());
    }

    /** Trường ghi trước / sau khi sửa hợp đồng. Không có số tiền. */
    private static Map<String, Object> auditFields(EmploymentContract c) {
        Map<String, Object> fields = new LinkedHashMap<>();
        fields.put("contractNumber", c.getContractNumber());
        fields.put("type", c.getType().name());
        fields.put("startDate", c.getStartDate().toString());
        fields.put("endDate", Objects.toString(c.getEndDate(), null));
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

    /** Không ghi số tiền. */
    private static AuditEvent auditSalary(AuditAction action, EmploymentContract contract, ContractSalary salary) {
        return audit(action, contract).meta("salaryId", salary.getId().toString())
                .meta("effectiveFrom", salary.getEffectiveFrom().toString()).meta("reason", salary.getReason());
    }
}
