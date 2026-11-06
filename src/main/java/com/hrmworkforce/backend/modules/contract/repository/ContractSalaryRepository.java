package com.hrmworkforce.backend.modules.contract.repository;

import com.hrmworkforce.backend.modules.contract.entity.ContractSalary;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

/** Chỉ dùng trong module contract. Thứ tự theo lúc tạo: cùng effectiveFrom thì mức tạo sau thắng (SalaryTimeline). */
public interface ContractSalaryRepository extends JpaRepository<ContractSalary, UUID> {

    List<ContractSalary> findByContractIdOrderByCreatedAtAscIdAsc(UUID contractId);

    List<ContractSalary> findByContractIdInOrderByCreatedAtAscIdAsc(Collection<UUID> contractIds);
}
