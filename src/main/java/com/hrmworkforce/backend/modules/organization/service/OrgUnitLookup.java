package com.hrmworkforce.backend.modules.organization.service;

import com.hrmworkforce.backend.modules.organization.repository.DepartmentRepository;
import com.hrmworkforce.backend.modules.organization.repository.OfficeRepository;
import com.hrmworkforce.backend.modules.organization.repository.PositionRepository;
import com.hrmworkforce.backend.modules.organization.repository.TeamRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

/**
 * Kiểm tra đơn vị tổ chức có trong bảng thật và chưa ngừng dùng. Nội bộ module: {@link MockOrgQueryService} dùng ngay
 * bây giờ cho các hàm {@code *Exists}; bản thật {@code OrgQueryServiceImpl} (1.3) dùng lại.
 */
@Component
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class OrgUnitLookup {

    private final OfficeRepository officeRepository;
    private final DepartmentRepository departmentRepository;
    private final TeamRepository teamRepository;
    private final PositionRepository positionRepository;

    public boolean officeActive(UUID officeId) {
        return officeRepository.existsByIdAndActiveTrue(officeId);
    }

    public boolean departmentActive(UUID departmentId) {
        return departmentRepository.existsByIdAndActiveTrue(departmentId);
    }

    public boolean teamActive(UUID teamId) {
        return teamRepository.existsByIdAndActiveTrue(teamId);
    }

    public boolean positionActive(UUID positionId) {
        return positionRepository.existsByIdAndActiveTrue(positionId);
    }
}
