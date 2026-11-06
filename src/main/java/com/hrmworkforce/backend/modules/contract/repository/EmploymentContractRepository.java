package com.hrmworkforce.backend.modules.contract.repository;

import com.hrmworkforce.backend.modules.contract.entity.EmploymentContract;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.UUID;

/** Chỉ dùng trong module contract. Module khác đi qua ContractQueryService. */
public interface EmploymentContractRepository extends JpaRepository<EmploymentContract, UUID>,
        JpaSpecificationExecutor<EmploymentContract> {

    List<EmploymentContract> findByEmployeeIdOrderByStartDateDesc(UUID employeeId);

    boolean existsByContractNumber(String contractNumber);

    boolean existsByContractNumberAndIdNot(String contractNumber, UUID id);

    /** Hợp đồng có ít nhất một ngày nằm trong [from, to]. */
    @Query("""
            select c from EmploymentContract c
            where c.employeeId in :employeeIds and c.startDate <= :to and (c.endDate is null or c.endDate >= :from)
            """)
    List<EmploymentContract> findOverlapping(@Param("employeeIds") Collection<UUID> employeeIds,
                                             @Param("from") LocalDate from, @Param("to") LocalDate to);

    /** Kết thúc trong [from, to] và chưa có hợp đồng nối tiếp (đã có thì không cần cảnh báo). */
    @Query("""
            select c from EmploymentContract c
            where c.endDate between :from and :to
              and not exists (select 1 from EmploymentContract n
                              where n.employeeId = c.employeeId and n.startDate > c.endDate)
            order by c.endDate
            """)
    List<EmploymentContract> findExpiring(@Param("from") LocalDate from, @Param("to") LocalDate to);

    /** Hợp đồng đã tới ngày mà employment_type chưa đồng bộ; bắt đầu trước xử lý trước để hợp đồng mới nhất thắng. */
    List<EmploymentContract> findByEmploymentSyncedFalseAndStartDateLessThanEqualOrderByStartDateAsc(LocalDate date);
}
