package com.hrmworkforce.backend.modules.file.entity;

import com.hrmworkforce.backend.common.entity.BaseEntity;
import com.hrmworkforce.backend.modules.file.enums.FilePurpose;
import com.hrmworkforce.backend.modules.file.enums.FileStatus;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.Setter;

import java.time.Instant;
import java.util.UUID;

/*
 Metadata một file trên kho object. Nội dung file nằm ở kho (khóa #objectKey), không nằm trong DB.
 Module khác chỉ lưu id của file này (vd attendance_records.photo_file_id).
 */
@Getter
@Setter
@Entity
@Table(name = "stored_files")
public class StoredFile extends BaseEntity {

    @Enumerated(EnumType.STRING)
    @Column(name = "purpose", nullable = false, length = 40)
    private FilePurpose purpose;

    // Dạng <prefix>/yyyy/MM/dd/<uuid>.<ext>; không chứa tên người hay tên file gốc.
    @Column(name = "object_key", nullable = false, unique = true, length = 512)
    private String objectKey;

    // Tên file người dùng chọn (chỉ để hiển thị khi tải về); null với file backend tự sinh.
    @Column(name = "original_name", length = 255)
    private String originalName;

    @Column(name = "content_type", nullable = false, length = 100)
    private String contentType;

    @Column(name = "size_bytes", nullable = false)
    private long sizeBytes;

    // SHA-256 (hex) khi backend tự ghi; null với file trình duyệt tải lên qua presigned URL.
    @Column(name = "checksum_sha256", length = 64)
    private String checksumSha256;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20)
    private FileStatus status;

    // Tài khoản sở hữu file (người tải lên, hoặc nhân viên trong ảnh chấm công). Khác module nên chỉ lưu id.
    @Column(name = "owner_user_id")
    private UUID ownerUserId;

    // Thời điểm nội dung có trên kho (ACTIVE).
    @Column(name = "uploaded_at")
    private Instant uploadedAt;

    public boolean isOwnedBy(UUID userId) {
        return ownerUserId != null && ownerUserId.equals(userId);
    }
}
