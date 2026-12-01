package com.hrmworkforce.backend.modules.employee.repository;

import com.hrmworkforce.backend.modules.employee.entity.Employee;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/** Chỉ dùng trong module employee. Module khác đi qua EmployeeQueryService. */
public interface EmployeeRepository extends JpaRepository<Employee, UUID>, JpaSpecificationExecutor<Employee> {

    @Query("select e.id from Employee e where e.teamId = :teamId")
    Set<UUID> findIdsByTeamId(@Param("teamId") UUID teamId);

    @Query("select e.id from Employee e where e.officeId = :officeId")
    Set<UUID> findIdsByOfficeId(@Param("officeId") UUID officeId);

    /** Chỉ những hồ sơ đã có ảnh đại diện. */
    @Query("select e.id as employeeId, e.avatarFileId as fileId from Employee e "
            + "where e.id in :ids and e.avatarFileId is not null")
    List<AvatarRef> findAvatarRefs(@Param("ids") Collection<UUID> ids);

    interface AvatarRef {
        UUID getEmployeeId();

        UUID getFileId();
    }

    /** Tham số phải chuẩn hóa chữ thường trước (EmailUtils.normalize), như users.email. */
    boolean existsByWorkEmail(String workEmail);
}
