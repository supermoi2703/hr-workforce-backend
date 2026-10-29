package com.hrmworkforce.backend.modules.organization.service;

import com.hrmworkforce.backend.common.exception.BusinessException;
import com.hrmworkforce.backend.common.exception.ErrorCode;
import com.hrmworkforce.backend.modules.audit.dto.AuditEvent;
import com.hrmworkforce.backend.modules.audit.enums.AuditAction;
import com.hrmworkforce.backend.modules.audit.enums.AuditTargetType;
import com.hrmworkforce.backend.modules.audit.service.AuditService;
import com.hrmworkforce.backend.modules.employee.dto.EmployeeSearchCriteria;
import com.hrmworkforce.backend.modules.organization.constant.OrgConstants;
import com.hrmworkforce.backend.modules.organization.dto.request.OfficeRequest;
import com.hrmworkforce.backend.modules.organization.dto.response.OfficeResponse;
import com.hrmworkforce.backend.modules.organization.entity.Office;
import com.hrmworkforce.backend.modules.organization.mapper.OrgMapper;
import com.hrmworkforce.backend.modules.organization.repository.OfficeRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.ZoneId;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Quản trị văn phòng: tạo, sửa, ngừng dùng / dùng lại. Không xóa (dữ liệu khác tham chiếu tới văn phòng).
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class OfficeAdminService {

    private final OfficeRepository officeRepository;
    private final WorkingEmployees workingEmployees;
    private final OrgMapper orgMapper;
    private final AuditService auditService;

    /** Mặc định chỉ đơn vị đang dùng (cho ô chọn); includeInactive = true → cả đơn vị đã ngừng dùng. Sắp theo mã. */
    @Transactional(readOnly = true)
    public List<OfficeResponse> list(boolean includeInactive) {
        List<Office> offices = includeInactive
                ? officeRepository.findAllByOrderByCodeAsc()
                : officeRepository.findAllByActiveOrderByCodeAsc(true);
        return offices.stream().map(orgMapper::toResponse).toList();
    }

    @Transactional(readOnly = true)
    public OfficeResponse get(UUID id) {
        return orgMapper.toResponse(load(id));
    }

    @Transactional
    public OfficeResponse create(OfficeRequest request) {
        String code = OrgConstants.normalizeCode(request.code());
        if (officeRepository.existsByCode(code)) {
            throw new BusinessException(ErrorCode.ORG_CODE_EXISTS, "Office code already exists: " + code);
        }
        Office office = new Office();
        apply(office, code, request);
        Office saved = officeRepository.save(office);
        log.info("Office {} created", saved.getCode());
        auditService.record(event(AuditAction.ORG_UNIT_CREATED, saved).meta("after", snapshot(saved)));
        return orgMapper.toResponse(saved);
    }

    @Transactional
    public OfficeResponse update(UUID id, OfficeRequest request) {
        String code = OrgConstants.normalizeCode(request.code());
        Office office = load(id);
        if (officeRepository.existsByCodeAndIdNot(code, id)) {
            throw new BusinessException(ErrorCode.ORG_CODE_EXISTS, "Office code already exists: " + code);
        }
        Map<String, Object> before = snapshot(office);
        apply(office, code, request);
        Office saved = officeRepository.saveAndFlush(office);
        log.info("Office {} updated", saved.getCode());
        auditService.record(event(AuditAction.ORG_UNIT_UPDATED, saved)
                .meta("before", before).meta("after", snapshot(saved)));
        return orgMapper.toResponse(saved);
    }

    /**
     * Ngừng dùng hoặc dùng lại; gọi lại với trạng thái hiện tại thì không làm gì.
     * Chỉ ngừng dùng được khi văn phòng không còn nhân viên đang làm việc (HR điều chuyển hết trước).
     */
    @Transactional
    public OfficeResponse setActive(UUID id, boolean active) {
        Office office = load(id);
        if (office.isActive() == active) {
            return orgMapper.toResponse(office);
        }
        if (!active) {
            long working = workingEmployees.count(new EmployeeSearchCriteria(id, null, null, null, null));
            if (working > 0) {
                throw new BusinessException(ErrorCode.ORG_UNIT_HAS_EMPLOYEES, "Office " + office.getCode()
                        + " still has " + working + " working employee(s); transfer them first");
            }
        }
        office.setActive(active);
        Office saved = officeRepository.saveAndFlush(office);
        log.info("Office {} {}", saved.getCode(), active ? "activated" : "deactivated");
        auditService.record(event(active ? AuditAction.ORG_UNIT_ACTIVATED : AuditAction.ORG_UNIT_DEACTIVATED, saved));
        return orgMapper.toResponse(saved);
    }

    private Office load(UUID id) {
        return officeRepository.findById(id)
                .orElseThrow(() -> new BusinessException(ErrorCode.RESOURCE_NOT_FOUND, "Office not found"));
    }

    private static void apply(Office office, String code, OfficeRequest request) {
        office.setCode(code);
        office.setName(request.name().trim());
        office.setCity(trimToNull(request.city()));
        office.setAddress(trimToNull(request.address()));
        office.setTimezone(resolveTimezone(request.timezone()));
        office.setMinWageRegion(request.minWageRegion());
    }

    private static String resolveTimezone(String timezone) {
        String value = trimToNull(timezone);
        if (value == null) {
            return OrgConstants.DEFAULT_TIMEZONE;
        }
        // Chỉ nhận tên vùng IANA (Asia/Ho_Chi_Minh), không nhận độ lệch cố định (+07:00): độ lệch không theo được
        // thay đổi giờ của vùng (giờ mùa hè), sai với văn phòng ở nước ngoài
        if (!ZoneId.getAvailableZoneIds().contains(value)) {
            throw new BusinessException(ErrorCode.INVALID_TIMEZONE, "Unknown timezone: " + value);
        }
        return value;
    }

    private static String trimToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    private static AuditEvent event(AuditAction action, Office office) {
        return AuditEvent.of(action).target(AuditTargetType.OFFICE, office.getId().toString(), office.getCode());
    }

    /** Các trường sửa được; LinkedHashMap vì city/address/minWageRegion có thể null. */
    private static Map<String, Object> snapshot(Office office) {
        Map<String, Object> values = new LinkedHashMap<>();
        values.put("code", office.getCode());
        values.put("name", office.getName());
        values.put("city", office.getCity());
        values.put("address", office.getAddress());
        values.put("timezone", office.getTimezone());
        values.put("minWageRegion", office.getMinWageRegion());
        return values;
    }
}
