package com.hrmworkforce.backend.modules.policy.service;

import com.hrmworkforce.backend.common.exception.BusinessException;
import com.hrmworkforce.backend.common.exception.ErrorCode;
import com.hrmworkforce.backend.common.security.CurrentUserProvider;
import com.hrmworkforce.backend.common.security.DataScope;
import com.hrmworkforce.backend.modules.audit.dto.AuditEvent;
import com.hrmworkforce.backend.modules.audit.enums.AuditAction;
import com.hrmworkforce.backend.modules.audit.enums.AuditTargetType;
import com.hrmworkforce.backend.modules.audit.service.AuditService;
import com.hrmworkforce.backend.modules.datascope.service.DataScopeService;
import com.hrmworkforce.backend.modules.organization.service.OrgQueryService;
import com.hrmworkforce.backend.modules.policy.dto.PolicyDtos.ManageScope;
import com.hrmworkforce.backend.modules.policy.dto.PolicyDtos.PolicyDetailResponse;
import com.hrmworkforce.backend.modules.policy.dto.PolicyDtos.PolicySummaryResponse;
import com.hrmworkforce.backend.modules.policy.dto.PolicyDtos.PolicyValueResponse;
import com.hrmworkforce.backend.modules.policy.entity.PolicyDefinition;
import com.hrmworkforce.backend.modules.policy.entity.PolicyValue;
import com.hrmworkforce.backend.modules.policy.event.PolicyChangedEvent;
import com.hrmworkforce.backend.modules.policy.repository.PolicyDefinitionRepository;
import com.hrmworkforce.backend.modules.policy.repository.PolicyValueRepository;
import com.hrmworkforce.backend.modules.user.constant.PermissionCodes;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * Xem và thay đổi giá trị chính sách (Admin, HR). Quy tắc:
 * <ul>
 *     <li>Không sửa quá khứ: chỉ thêm giá trị có hiệu lực từ hôm nay trở đi (tính lại tháng cũ vẫn ra kết quả cũ).</li>
 *     <li>Trùng (khóa, văn phòng, ngày) mà ngày đó CHƯA tới → cập nhật; đã tới → 409.</li>
 *     <li>Chỉ xóa được giá trị chưa có hiệu lực.</li>
 *     <li>Phạm vi dữ liệu của policy:manage: ALL sửa mọi giá trị; OFFICE chỉ sửa giá trị của văn phòng mình; phạm vi
 *     khác hoặc chưa gắn hồ sơ thì không sửa được. Xem không bị giới hạn.</li>
 *     <li>Mỗi thay đổi ghi audit (trước / sau) chung transaction.</li>
 * </ul>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class PolicyAdminService {

    private final PolicyDefinitionRepository definitionRepository;
    private final PolicyValueRepository valueRepository;
    private final PolicySettings policySettings;
    private final AuditService auditService;
    private final ApplicationEventPublisher eventPublisher;
    private final Clock clock;
    private final CurrentUserProvider currentUserProvider;
    private final DataScopeService dataScopeService;
    private final OrgQueryService orgQueryService;

    @Transactional(readOnly = true)
    public List<PolicySummaryResponse> list(String ownerModule) {
        List<PolicyDefinition> definitions = ownerModule == null || ownerModule.isBlank()
                ? definitionRepository.findAllByOrderByPolicyKeyAsc()
                : definitionRepository.findAllByOwnerModuleOrderByPolicyKeyAsc(ownerModule.trim());
        LocalDate today = today();
        return definitions.stream().map(definition -> {
            List<PolicyValue> values = valueRepository.findByPolicyKeyOrderByValidFromDesc(definition.getPolicyKey());
            long offices = values.stream().map(PolicyValue::getOfficeId).filter(Objects::nonNull).distinct().count();
            return new PolicySummaryResponse(definition.getPolicyKey(), definition.getValueType(),
                    definition.getDescription(), definition.getOwnerModule(), definition.getMinValue(),
                    definition.getMaxValue(), definition.isOfficeOverridable(),
                    policySettings.findRaw(definition.getPolicyKey(), null, today).orElse(null), offices);
        }).toList();
    }

    @Transactional(readOnly = true)
    public PolicyDetailResponse detail(String key) {
        PolicyDefinition definition = loadDefinition(key);
        LocalDate today = today();
        List<PolicyValueResponse> values = valueRepository.findByPolicyKeyOrderByValidFromDesc(key).stream()
                .map(v -> new PolicyValueResponse(v.getId(), v.getOfficeId(), v.getValue(), v.getValidFrom(),
                        !v.getValidFrom().isAfter(today)))
                .toList();
        return new PolicyDetailResponse(definition.getPolicyKey(), definition.getValueType(),
                definition.getDescription(), definition.getOwnerModule(), definition.getMinValue(),
                definition.getMaxValue(), definition.isOfficeOverridable(), values, manageScope());
    }

    @Transactional
    public PolicyValueResponse addValue(String key, UUID officeId, String rawValue, LocalDate validFrom) {
        boolean payroll = requirePayrollConfig(key);
        requireInScope(officeId);
        PolicyDefinition definition = loadDefinition(key);
        if (officeId != null && !definition.isOfficeOverridable()) {
            throw new BusinessException(ErrorCode.INVALID_POLICY_VALUE,
                    "Policy " + key + " cannot be overridden per office");
        }
        String value = validate(definition, rawValue, payroll);
        LocalDate today = today();
        if (validFrom.isBefore(today)) {
            throw new BusinessException(ErrorCode.POLICY_VALUE_IN_EFFECT,
                    "Policy values cannot be added for a past date");
        }

        Optional<PolicyValue> sameDay = officeId == null
                ? valueRepository.findByPolicyKeyAndOfficeIdIsNullAndValidFrom(key, validFrom)
                : valueRepository.findByPolicyKeyAndOfficeIdAndValidFrom(key, officeId, validFrom);
        if (sameDay.isPresent() && !validFrom.isAfter(today)) {
            throw new BusinessException(ErrorCode.POLICY_VALUE_IN_EFFECT);
        }
        // Giá trị đang áp dụng cho ngày đó TRƯỚC thay đổi (để audit "từ → thành")
        String previous = payroll ? null : policySettings.findRaw(key, officeId, validFrom).orElse(null);

        PolicyValue entity = sameDay.orElseGet(PolicyValue::new);
        entity.setPolicyKey(key);
        entity.setOfficeId(officeId);
        entity.setValue(value);
        entity.setValidFrom(validFrom);
        PolicyValue saved = valueRepository.saveAndFlush(entity);

        changed(key);
        AuditEvent audit = AuditEvent.of(AuditAction.POLICY_UPDATED)
                .target(AuditTargetType.POLICY, key, key)
                .meta("officeId", officeId)
                .meta("validFrom", validFrom.toString());
        if (payroll) {
            log.info("Payroll policy {} changed from {} (office {})", key, validFrom, officeId);
        } else {
            audit.meta("from", previous).meta("to", value);
            log.info("Policy {} set to {} from {} (office {})", key, value, validFrom, officeId);
        }
        auditService.record(audit);
        return new PolicyValueResponse(saved.getId(), saved.getOfficeId(), saved.getValue(), saved.getValidFrom(),
                !saved.getValidFrom().isAfter(today));
    }

    @Transactional
    public void deleteValue(String key, UUID valueId) {
        boolean payroll = requirePayrollConfig(key);
        PolicyValue value = valueRepository.findById(valueId)
                .filter(v -> v.getPolicyKey().equals(key))
                .orElseThrow(() -> new BusinessException(ErrorCode.POLICY_NOT_FOUND, "Policy value not found"));
        requireInScope(value.getOfficeId());
        if (!value.getValidFrom().isAfter(today())) {
            throw new BusinessException(ErrorCode.POLICY_VALUE_IN_EFFECT);
        }
        valueRepository.delete(value);
        valueRepository.flush();

        changed(key);
        AuditEvent audit = AuditEvent.of(AuditAction.POLICY_VALUE_DELETED)
                .target(AuditTargetType.POLICY, key, key)
                .meta("officeId", value.getOfficeId())
                .meta("validFrom", value.getValidFrom().toString());
        if (!payroll) {
            audit.meta("value", value.getValue());
        }
        auditService.record(audit);
    }

    private boolean requirePayrollConfig(String key) {
        boolean payroll = key.startsWith("payroll.");
        if (payroll && !currentUserProvider.hasPermission("payroll:config")) {
            throw new BusinessException(ErrorCode.FORBIDDEN);
        }
        return payroll;
    }

    /** @param officeId phạm vi của giá trị bị thay đổi; null = toàn công ty */
    private void requireInScope(UUID officeId) {
        ManageScope scope = manageScope();
        if (!scope.companyWide() && (officeId == null || !officeId.equals(scope.officeId()))) {
            throw new BusinessException(ErrorCode.POLICY_OUT_OF_SCOPE);
        }
    }

    private ManageScope manageScope() {
        Optional<DataScope> scope = dataScopeService.scopeOf(PermissionCodes.POLICY_MANAGE);
        if (scope.filter(s -> s == DataScope.ALL).isPresent()) {
            return new ManageScope(true, null);
        }
        UUID officeId = scope.filter(s -> s == DataScope.OFFICE)
                .flatMap(s -> currentUserProvider.employeeId())
                .flatMap(orgQueryService::officeOf)
                .orElse(null);
        return new ManageScope(false, officeId);
    }

    /** Kiểm tra kiểu + min/max, trả dạng chuỗi chuẩn để lưu. */
    private static String validate(PolicyDefinition definition, String rawValue, boolean payroll) {
        Object parsed;
        try {
            parsed = definition.getValueType().parse(rawValue);
        } catch (IllegalArgumentException | java.time.format.DateTimeParseException ex) {
            String label = payroll ? "Value" : "Value '" + rawValue + "'";
            throw new BusinessException(ErrorCode.INVALID_POLICY_VALUE, label + " is not a valid " + definition.getValueType());
        }
        if (definition.getValueType().isNumeric()) {
            BigDecimal number = new BigDecimal(parsed.toString());
            if (definition.getMinValue() != null && number.compareTo(definition.getMinValue()) < 0
                    || definition.getMaxValue() != null && number.compareTo(definition.getMaxValue()) > 0) {
                throw new BusinessException(ErrorCode.INVALID_POLICY_VALUE,
                        "Value must be between " + definition.getMinValue() + " and " + definition.getMaxValue());
            }
        }
        return definition.getValueType().normalize(rawValue);
    }

    /** Xóa cache ngay (các lần đọc sau trong cùng transaction thấy giá trị mới) và sau khi transaction kết thúc. */
    private void changed(String key) {
        policySettings.evict();
        eventPublisher.publishEvent(new PolicyChangedEvent(key));
    }

    private PolicyDefinition loadDefinition(String key) {
        return definitionRepository.findById(key)
                .orElseThrow(() -> new BusinessException(ErrorCode.POLICY_NOT_FOUND));
    }

    private LocalDate today() {
        return LocalDate.now(clock);
    }
}
