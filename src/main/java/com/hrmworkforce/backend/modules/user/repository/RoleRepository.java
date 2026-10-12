package com.hrmworkforce.backend.modules.user.repository;

import com.hrmworkforce.backend.modules.user.entity.Role;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface RoleRepository extends JpaRepository<Role, UUID> {

    Optional<Role> findByCode(String code);

    boolean existsByCode(String code);

    List<Role> findAllByCodeIn(Collection<String> codes);

    @EntityGraph(attributePaths = "permissions")
    Optional<Role> findWithPermissionsByCode(String code);

    @EntityGraph(attributePaths = "permissions")
    List<Role> findAllByOrderByCodeAsc();
}
