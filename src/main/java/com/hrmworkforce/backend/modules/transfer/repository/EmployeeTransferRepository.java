package com.hrmworkforce.backend.modules.transfer.repository;

import com.hrmworkforce.backend.modules.transfer.entity.EmployeeTransfer;
import com.hrmworkforce.backend.modules.transfer.enums.TransferStatus;
import org.springframework.data.jpa.repository.JpaRepository;

import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Chỉ dùng trong module transfer. */
public interface EmployeeTransferRepository extends JpaRepository<EmployeeTransfer, UUID> {

    List<EmployeeTransfer> findByEmployeeIdOrderByCreatedAtDesc(UUID employeeId);

    boolean existsByEmployeeIdAndStatusIn(UUID employeeId, Collection<TransferStatus> statuses);

    Optional<EmployeeTransfer> findFirstByEmployeeIdAndStatusIn(UUID employeeId, Collection<TransferStatus> statuses);

    /** Đã duyệt và tới ngày hiệu lực; ngày sớm hơn xử lý trước. */
    List<EmployeeTransfer> findByStatusAndEffectiveDateLessThanEqualOrderByEffectiveDateAscCreatedAtAsc(
            TransferStatus status, LocalDate date);
}
