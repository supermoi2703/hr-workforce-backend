package com.hrmworkforce.backend.modules.user.dto;

import java.util.UUID;

/** Tên hiển thị của một tài khoản (để module khác hiện tên thay cho user id, vd người gửi / người duyệt). */
public record UserName(UUID userId, String displayName) {
}
