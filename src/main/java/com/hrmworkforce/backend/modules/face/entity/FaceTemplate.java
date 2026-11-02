package com.hrmworkforce.backend.modules.face.entity;

import com.hrmworkforce.backend.common.entity.BaseEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.Setter;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.math.BigDecimal;
import java.util.UUID;

/*
 Một ảnh mẫu: embedding cho model so khớp + ảnh (stored_files) cho người xem và để tính lại khi đổi model.
 */
@Getter
@Setter
@Entity
@Table(name = "face_templates")
public class FaceTemplate extends BaseEntity {

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "profile_id", nullable = false)
    private FaceProfile profile;

    // 512 số thực, độ dài 1 (cột real[]).
    @JdbcTypeCode(SqlTypes.ARRAY)
    @Column(name = "embedding", nullable = false, columnDefinition = "real[]")
    private float[] embedding;

    @Column(name = "det_score", precision = 5, scale = 4)
    private BigDecimal detScore;

    @Column(name = "photo_file_id")
    private UUID photoFileId;
}
