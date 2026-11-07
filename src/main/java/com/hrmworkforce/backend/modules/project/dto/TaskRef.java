package com.hrmworkforce.backend.modules.project.dto;

import java.util.UUID;

// Thông tin tối thiểu của một việc cho module khác.
public record TaskRef(UUID id, UUID projectId, String key) {
}
