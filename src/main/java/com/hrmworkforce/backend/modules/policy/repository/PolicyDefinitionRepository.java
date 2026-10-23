package com.hrmworkforce.backend.modules.policy.repository;

import com.hrmworkforce.backend.modules.policy.entity.PolicyDefinition;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface PolicyDefinitionRepository extends JpaRepository<PolicyDefinition, String> {

    List<PolicyDefinition> findAllByOrderByPolicyKeyAsc();

    List<PolicyDefinition> findAllByOwnerModuleOrderByPolicyKeyAsc(String ownerModule);
}
