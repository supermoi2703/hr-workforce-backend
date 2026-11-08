package com.hrmworkforce.backend.modules.employee.service;

import com.hrmworkforce.backend.common.exception.BusinessException;
import com.hrmworkforce.backend.common.exception.ErrorCode;
import com.hrmworkforce.backend.common.security.CurrentUserProvider;
import com.hrmworkforce.backend.modules.audit.enums.AuditAction;
import com.hrmworkforce.backend.modules.audit.service.AuditService;
import com.hrmworkforce.backend.modules.datascope.service.DataScopeService;
import com.hrmworkforce.backend.modules.employee.dto.request.SensitiveInfoRequest;
import com.hrmworkforce.backend.modules.employee.dto.response.SensitiveInfoResponse;
import com.hrmworkforce.backend.modules.employee.entity.Employee;
import com.hrmworkforce.backend.modules.employee.entity.EmployeeSensitiveInfo;
import com.hrmworkforce.backend.modules.employee.repository.EmployeeSensitiveInfoRepository;
import com.hrmworkforce.backend.modules.user.constant.PermissionCodes;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Function;

/**
 * Thông tin nhạy cảm (CCCD, mã số thuế, BHXH, ngân hàng, người phụ thuộc). HR sửa (employee:sensitive, trong phạm
 * vi); nhân viên chỉ XEM của mình (muốn sửa thì nhờ HR đối chiếu giấy tờ); Manager không xem. Audit chỉ ghi tên trường.
 */
@Service
@RequiredArgsConstructor
public class EmployeeSensitiveService {

    private final EmployeeSensitiveInfoRepository repository;
    private final EmployeeProfileSupport support;
    private final DataScopeService dataScopeService;
    private final CurrentUserProvider currentUser;
    private final AuditService auditService;

    @Transactional(readOnly = true)
    public SensitiveInfoResponse get(UUID employeeId) {
        loadInScope(employeeId);
        return toResponse(employeeId);
    }

    @Transactional(readOnly = true)
    public SensitiveInfoResponse mine() {
        return toResponse(currentUser.requireEmployeeId());
    }

    @Transactional
    public SensitiveInfoResponse update(UUID employeeId, SensitiveInfoRequest request) {
        Employee employee = loadInScope(employeeId);
        EmployeeSensitiveInfo info = repository.findById(employeeId).orElseGet(() -> new EmployeeSensitiveInfo(employeeId));
        if (info.getVersion() != null && !info.getVersion().equals(request.version())) {
            throw new BusinessException(ErrorCode.EMPLOYEE_VERSION_CONFLICT);
        }
        String nationalId = EmployeeProfileSupport.blankToNull(request.nationalId());
        String taxCode = EmployeeProfileSupport.blankToNull(request.taxCode());
        if ((nationalId != null && repository.existsByNationalIdAndEmployeeIdNot(nationalId, employeeId))
                || (taxCode != null && repository.existsByTaxCodeAndEmployeeIdNot(taxCode, employeeId))) {
            throw new BusinessException(ErrorCode.EMPLOYEE_SENSITIVE_DUPLICATE);
        }

        EmployeeSensitiveInfo before = copy(info);
        info.setNationalId(nationalId);
        info.setNationalIdIssuedOn(request.nationalIdIssuedOn());
        info.setNationalIdIssuedPlace(EmployeeProfileSupport.blankToNull(request.nationalIdIssuedPlace()));
        info.setTaxCode(taxCode);
        info.setSocialInsuranceNo(EmployeeProfileSupport.blankToNull(request.socialInsuranceNo()));
        info.setBankName(EmployeeProfileSupport.blankToNull(request.bankName()));
        info.setBankAccountNo(EmployeeProfileSupport.blankToNull(request.bankAccountNo()));
        info.setBankAccountHolder(EmployeeProfileSupport.blankToNull(request.bankAccountHolder()));
        info.setTaxDependents(request.taxDependents());

        List<String> changed = changedFields(before, info);
        if (changed.isEmpty()) {
            // Không tạo dòng rỗng lần đầu: chưa có thông tin nào để lưu hay để ghi lịch sử
            return toResponse(employeeId);
        }
        EmployeeSensitiveInfo saved = repository.saveAndFlush(info);
        // Chỉ tên trường, không ghi giá trị (CCCD, số tài khoản... không được nằm trong audit / log)
        auditService.record(EmployeeProfileSupport.audit(AuditAction.EMPLOYEE_SENSITIVE_UPDATED, employee)
                .meta("fields", changed));
        return toResponse(saved);
    }

    /** Có permission employee:sensitive (controller kiểm tra) và hồ sơ trong phạm vi của permission đó; không → 404. */
    private Employee loadInScope(UUID employeeId) {
        Employee employee = support.load(employeeId);
        if (!dataScopeService.canAccessEmployee(PermissionCodes.EMPLOYEE_SENSITIVE, employeeId)) {
            throw new BusinessException(ErrorCode.EMPLOYEE_NOT_FOUND);
        }
        return employee;
    }

    private SensitiveInfoResponse toResponse(UUID employeeId) {
        return repository.findById(employeeId).map(EmployeeSensitiveService::toResponse)
                .orElseGet(() -> new SensitiveInfoResponse(employeeId, null, null, null, null, null, null, null, null,
                        0, null));
    }

    private static SensitiveInfoResponse toResponse(EmployeeSensitiveInfo i) {
        return new SensitiveInfoResponse(i.getEmployeeId(), i.getNationalId(), i.getNationalIdIssuedOn(),
                i.getNationalIdIssuedPlace(), i.getTaxCode(), i.getSocialInsuranceNo(), i.getBankName(),
                i.getBankAccountNo(), i.getBankAccountHolder(), i.getTaxDependents(), i.getVersion());
    }

    private static EmployeeSensitiveInfo copy(EmployeeSensitiveInfo i) {
        EmployeeSensitiveInfo c = new EmployeeSensitiveInfo(i.getEmployeeId());
        c.setNationalId(i.getNationalId());
        c.setNationalIdIssuedOn(i.getNationalIdIssuedOn());
        c.setNationalIdIssuedPlace(i.getNationalIdIssuedPlace());
        c.setTaxCode(i.getTaxCode());
        c.setSocialInsuranceNo(i.getSocialInsuranceNo());
        c.setBankName(i.getBankName());
        c.setBankAccountNo(i.getBankAccountNo());
        c.setBankAccountHolder(i.getBankAccountHolder());
        c.setTaxDependents(i.getTaxDependents());
        return c;
    }

    private static List<String> changedFields(EmployeeSensitiveInfo a, EmployeeSensitiveInfo b) {
        List<String> changed = new ArrayList<>();
        check(changed, "nationalId", a, b, EmployeeSensitiveInfo::getNationalId);
        check(changed, "nationalIdIssuedOn", a, b, EmployeeSensitiveInfo::getNationalIdIssuedOn);
        check(changed, "nationalIdIssuedPlace", a, b, EmployeeSensitiveInfo::getNationalIdIssuedPlace);
        check(changed, "taxCode", a, b, EmployeeSensitiveInfo::getTaxCode);
        check(changed, "socialInsuranceNo", a, b, EmployeeSensitiveInfo::getSocialInsuranceNo);
        check(changed, "bankName", a, b, EmployeeSensitiveInfo::getBankName);
        check(changed, "bankAccountNo", a, b, EmployeeSensitiveInfo::getBankAccountNo);
        check(changed, "bankAccountHolder", a, b, EmployeeSensitiveInfo::getBankAccountHolder);
        check(changed, "taxDependents", a, b, EmployeeSensitiveInfo::getTaxDependents);
        return changed;
    }

    private static void check(List<String> changed, String field, EmployeeSensitiveInfo a, EmployeeSensitiveInfo b,
                              Function<EmployeeSensitiveInfo, Object> getter) {
        if (!Objects.equals(getter.apply(a), getter.apply(b))) {
            changed.add(field);
        }
    }
}
