package com.hrmworkforce.backend.modules.file.enums;

/*
 Vòng đời một file.
 Trình duyệt tải lên:  PENDING (đã cấp presigned URL) ──complete──► ACTIVE
 Backend tự ghi:       ACTIVE ngay
 Dọn dẹp (sau này):    ACTIVE ──hết thời hạn lưu──► DELETED (xóa object, giữ dòng metadata)
 */
public enum FileStatus {
    PENDING,
    ACTIVE,
    DELETED
}
