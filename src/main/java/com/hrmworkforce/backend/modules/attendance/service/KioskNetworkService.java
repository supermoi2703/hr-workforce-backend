package com.hrmworkforce.backend.modules.attendance.service;

import com.hrmworkforce.backend.common.exception.BusinessException;
import com.hrmworkforce.backend.common.exception.ErrorCode;
import com.hrmworkforce.backend.modules.attendance.dto.KioskDtos.IpRangeResponse;
import com.hrmworkforce.backend.modules.attendance.repository.OfficeIpRangeRepository;
import com.hrmworkforce.backend.modules.policy.service.PolicySettings;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Locale;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class KioskNetworkService {

    private static final String POLICY = "attendance.ip_check_mode";

    private final OfficeIpRangeRepository ranges;
    private final KioskOfficeScope scope;
    private final PolicySettings policies;

    @Value("${app.attendance.kiosk-ignore-office-ip:false}")
    private boolean ignoreOfficeIp;

    public List<IpRangeResponse> list(UUID officeId) {
        scope.require(officeId);
        return ranges.findAll(officeId);
    }

    public IpRangeResponse create(UUID officeId, String rawCidr, String note) {
        scope.requireActiveOffice(officeId);
        String value = rawCidr == null ? "" : rawCidr.strip();
        if (value.length() > 49 || !value.contains("/")) {
            throw invalidRange();
        }
        String canonical = ranges.canonicalCidr(value);
        if (canonical == null) {
            throw invalidRange();
        }
        return ranges.insert(officeId, canonical, note == null || note.isBlank() ? null : note.strip())
                .orElseThrow(() -> new BusinessException(ErrorCode.KIOSK_CIDR_DUPLICATE));
    }

    public void delete(UUID officeId, UUID id) {
        scope.require(officeId);
        if (!ranges.delete(officeId, id)) {
            throw new BusinessException(ErrorCode.RESOURCE_NOT_FOUND);
        }
    }

    // Chỉ địa chỉ máy chủ đã xác định từ kết nối hoặc proxy được dùng để so dải.
    boolean outsideNetwork(UUID officeId, String clientIp) {
        Mode mode = ignoreOfficeIp ? Mode.OFF : configuredMode();
        // ENFORCE mà văn phòng chưa khai dải thì không có gì để so: chặn và báo HR cấu hình mạng trước (Trường chốt 26/11).
        if (mode == Mode.ENFORCE && ranges.findAll(officeId).isEmpty()) {
            throw new BusinessException(ErrorCode.KIOSK_OFFICE_NETWORK_NOT_CONFIGURED);
        }
        if (mode == Mode.OFF || !ranges.outsideConfiguredRanges(officeId, clientIp)) {
            return false;
        }
        if (mode == Mode.ENFORCE) {
            throw new BusinessException(ErrorCode.KIOSK_OUTSIDE_OFFICE_NETWORK);
        }
        return true;
    }

    private Mode configuredMode() {
        try {
            return Mode.valueOf(policies.getString(POLICY).strip().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ex) {
            // Giá trị cấu hình sai vẫn giữ chốt kiểm soát cho các văn phòng đã khai báo dải.
            return Mode.ENFORCE;
        }
    }

    private static BusinessException invalidRange() {
        return new BusinessException(ErrorCode.KIOSK_CIDR_INVALID);
    }

    private enum Mode {
        OFF, AUDIT, ENFORCE
    }
}
