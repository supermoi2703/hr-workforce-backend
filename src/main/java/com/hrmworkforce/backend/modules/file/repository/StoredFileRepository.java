package com.hrmworkforce.backend.modules.file.repository;

import com.hrmworkforce.backend.modules.file.entity.StoredFile;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.UUID;

public interface StoredFileRepository extends JpaRepository<StoredFile, UUID> {
}
