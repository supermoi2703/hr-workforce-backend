package com.hrmworkforce.backend.modules.organization.repository;

import com.hrmworkforce.backend.modules.organization.entity.OrgUnitHeadHistory;
import com.hrmworkforce.backend.modules.organization.enums.OrgUnitType;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface OrgUnitHeadHistoryRepository extends JpaRepository<OrgUnitHeadHistory, UUID> {

    /** Khoảng đang mở (người đang giữ); DB bảo đảm mỗi đơn vị tối đa một dòng. */
    Optional<OrgUnitHeadHistory> findByUnitTypeAndUnitIdAndValidToIsNull(OrgUnitType unitType, UUID unitId);

    List<OrgUnitHeadHistory> findAllByUnitTypeAndUnitIdOrderByValidFromDesc(OrgUnitType unitType, UUID unitId);
}
