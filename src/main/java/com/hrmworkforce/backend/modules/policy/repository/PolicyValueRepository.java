package com.hrmworkforce.backend.modules.policy.repository;

import com.hrmworkforce.backend.modules.policy.entity.PolicyValue;
import org.springframework.data.jpa.repository.JpaRepository;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface PolicyValueRepository extends JpaRepository<PolicyValue, UUID> {

    List<PolicyValue> findByPolicyKeyOrderByValidFromDesc(String policyKey);

    /** Giá trị toàn công ty (office_id null) của một ngày. Tách 2 hàm vì so sánh "= null" trong SQL luôn sai. */
    Optional<PolicyValue> findByPolicyKeyAndOfficeIdIsNullAndValidFrom(String policyKey, LocalDate validFrom);

    Optional<PolicyValue> findByPolicyKeyAndOfficeIdAndValidFrom(String policyKey, UUID officeId,
                                                                  LocalDate validFrom);
}
