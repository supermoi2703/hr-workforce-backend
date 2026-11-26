package com.hrmworkforce.backend.modules.face.repository;

import com.hrmworkforce.backend.modules.face.entity.FaceProfile;
import com.hrmworkforce.backend.modules.face.enums.FaceProfileStatus;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface FaceProfileRepository extends JpaRepository<FaceProfile, UUID> {

    Optional<FaceProfile> findByEmployeeId(UUID employeeId);

    @Query("""
            select p.employeeId as employeeId, p.status as status, p.enrolledAt as enrolledAt,
                count(t.id) as templateCount
            from FaceProfile p left join p.templates t where p.employeeId in :employeeIds
            group by p.employeeId, p.status, p.enrolledAt
            """)
    List<RegistrationSummary> summarizeByEmployeeIds(Collection<UUID> employeeIds);

    interface RegistrationSummary {
        UUID getEmployeeId();
        FaceProfileStatus getStatus();
        Instant getEnrolledAt();
        long getTemplateCount();
    }

    // Nạp sẵn ảnh mẫu: dùng để dựng bộ nhớ đệm so khớp 1:N.
    @EntityGraph(attributePaths = "templates")
    List<FaceProfile> findByStatus(FaceProfileStatus status);

    // Nhân viên sở hữu ảnh mẫu (null nếu file không phải ảnh mẫu).
    @Query("select t.profile.employeeId from FaceTemplate t where t.photoFileId = :photoId")
    Optional<UUID> employeeOfTemplatePhoto(UUID photoId);
}
