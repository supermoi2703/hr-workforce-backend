package com.hrmworkforce.backend.modules.face.service;

import com.hrmworkforce.backend.common.exception.BusinessException;
import com.hrmworkforce.backend.common.exception.ErrorCode;
import com.hrmworkforce.backend.modules.face.client.FaceEmbedding;
import com.hrmworkforce.backend.modules.face.client.FaceServiceClient;
import com.hrmworkforce.backend.modules.face.enums.MatchLevel;
import com.hrmworkforce.backend.modules.policy.service.PolicySettings;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.Map;
import java.util.Set;
import java.util.UUID;

/*
 Service public của module face: nhận diện một ảnh.
  - identify: 1:N trong các hồ sơ ACTIVE thuộc tập ứng viên của văn phòng kiosk.
  - verify:   1:1 với hồ sơ của một nhân viên (chấm công cá nhân).
 Không ghi gì: việc chấm công, lưu ảnh do module attendance quyết định theo MatchLevel.
 */
@Service
@RequiredArgsConstructor
public class FaceRecognitionService {

    private final FaceServiceClient faceServiceClient;
    private final FaceGallery gallery;
    private final PolicySettings policySettings;

    /*
     @param employeeId  người khớp nhất (null nếu chưa ai đăng ký)
     @param score       điểm của người đó
     @param secondScore điểm của người thứ hai (1:N), -1 nếu không có
     @param face        embedding + ảnh vuông của ảnh vừa gửi (dùng để lưu ảnh chấm công)
     */
    public record Recognition(UUID employeeId, double score, double secondScore, MatchLevel level, FaceEmbedding face) {
    }

    public Recognition identify(byte[] image, Set<UUID> eligibleEmployees) {
        FaceEmbedding face = faceServiceClient.embed(image);
        UUID bestEmployee = null;
        double best = -1;
        double second = -1;
        Map<UUID, FaceGallery.Entry> entries = gallery.entries();
        for (UUID employeeId : eligibleEmployees) {
            FaceGallery.Entry candidate = entries.get(employeeId);
            if (candidate == null || !candidate.model().equals(face.model())) {
                continue;
            }
            double score = FaceMath.bestScore(face.embedding(), candidate.templates());
            if (score > best) {
                second = best;
                best = score;
                bestEmployee = employeeId;
            } else if (score > second) {
                second = score;
            }
        }
        MatchLevel level = bestEmployee == null ? MatchLevel.LOW : FaceThresholds.from(policySettings).levelOf(best, second);
        return new Recognition(bestEmployee, Math.max(best, 0), second, level, face);
    }

    public Recognition verify(UUID employeeId, byte[] image) {
        FaceGallery.Entry entry = gallery.entries().get(employeeId);
        if (entry == null) {
            throw new BusinessException(ErrorCode.FACE_NOT_ENROLLED);
        }
        FaceEmbedding face = faceServiceClient.embed(image);
        if (!entry.model().equals(face.model())) {
            // Đổi model sau khi đăng ký: embedding cũ không còn so được, phải đăng ký lại.
            throw new BusinessException(ErrorCode.FACE_NOT_ENROLLED, "The face was registered with another model");
        }
        double score = FaceMath.bestScore(face.embedding(), entry.templates());
        MatchLevel level = FaceThresholds.from(policySettings).levelOf(score);
        return new Recognition(employeeId, Math.max(score, 0), -1, level, face);
    }
}
