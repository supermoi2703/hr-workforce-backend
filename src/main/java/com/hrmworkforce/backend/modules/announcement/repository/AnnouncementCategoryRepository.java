package com.hrmworkforce.backend.modules.announcement.repository;

import com.hrmworkforce.backend.modules.announcement.entity.AnnouncementCategory;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

/** Chỉ dùng trong module announcement. */
public interface AnnouncementCategoryRepository extends JpaRepository<AnnouncementCategory, UUID> {

    List<AnnouncementCategory> findByActiveTrueOrderBySortOrderAscNameAsc();

    List<AnnouncementCategory> findAllByOrderBySortOrderAscNameAsc();

    boolean existsByNameIgnoreCase(String name);

    boolean existsByNameIgnoreCaseAndIdNot(String name, UUID id);

    boolean existsByNameEnIgnoreCase(String nameEn);

    boolean existsByNameEnIgnoreCaseAndIdNot(String nameEn, UUID id);
}
