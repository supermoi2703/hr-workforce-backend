package com.hrmworkforce.backend.modules.employee.dto.request;

import jakarta.validation.constraints.NotNull;

import java.util.UUID;

/** @param fileId file AVATAR đã tải xong qua /api/files */
public record AvatarRequest(@NotNull UUID fileId) {
}
