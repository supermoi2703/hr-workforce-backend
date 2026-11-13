package com.hrmworkforce.backend.modules.announcement.repository;

import com.hrmworkforce.backend.modules.announcement.entity.Announcement;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;

import java.util.UUID;

/** Chỉ dùng trong module announcement. */
public interface AnnouncementRepository extends JpaRepository<Announcement, UUID>,
        JpaSpecificationExecutor<Announcement> {
}
