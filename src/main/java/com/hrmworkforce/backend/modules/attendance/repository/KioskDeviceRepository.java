package com.hrmworkforce.backend.modules.attendance.repository;

import com.hrmworkforce.backend.modules.attendance.entity.KioskDevice;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface KioskDeviceRepository extends JpaRepository<KioskDevice, UUID> {

    List<KioskDevice> findAllByDeletedAtIsNullOrderByNameAscIdAsc();

    List<KioskDevice> findByOfficeIdAndDeletedAtIsNullOrderByNameAscIdAsc(UUID officeId);

    Optional<KioskDevice> findByTokenHash(String tokenHash);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<KioskDevice> findByPairingCodeHash(String pairingCodeHash);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select d from KioskDevice d where d.id = :id")
    Optional<KioskDevice> findForUpdate(UUID id);
}
