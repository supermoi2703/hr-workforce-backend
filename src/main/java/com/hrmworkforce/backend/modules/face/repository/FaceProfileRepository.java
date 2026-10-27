package com.hrmworkforce.backend.modules.face.repository;

import com.hrmworkforce.backend.modules.face.entity.FaceProfile;
import com.hrmworkforce.backend.modules.face.enums.FaceProfileStatus;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface FaceProfileRepository extends JpaRepository<FaceProfile, UUID> {

    Optional<FaceProfile> findByEmployeeId(UUID employeeId);

    List<FaceProfile> findByEmployeeIdIn(Collection<UUID> employeeIds);

    // Nạp sẵn ảnh mẫu: dùng để dựng bộ nhớ đệm so khớp 1:N.
    @EntityGraph(attributePaths = "templates")
    List<FaceProfile> findByStatus(FaceProfileStatus status);
}
