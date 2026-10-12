package com.hrmworkforce.backend.modules.user.event;

/**
 * Phát ra khi permission của role thay đổi / role bị xóa → xóa cache role → permissions sau khi commit.
 */
public record RolePermissionsChangedEvent(String roleCode) {
}
