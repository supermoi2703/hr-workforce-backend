package com.hrmworkforce.backend.modules.face.service;

import com.hrmworkforce.backend.modules.face.entity.FaceProfile;
import com.hrmworkforce.backend.modules.face.entity.FaceTemplate;
import com.hrmworkforce.backend.modules.face.enums.FaceProfileStatus;
import com.hrmworkforce.backend.modules.face.event.FaceProfileChangedEvent;
import com.hrmworkforce.backend.modules.face.repository.FaceProfileRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/*
 Bộ nhớ đệm embedding của mọi hồ sơ ACTIVE để so khớp 1:N trong RAM (1.000 người × 5 ảnh × 512 số ≈ 10 MB).
 Nạp lại khi có người đăng ký / gỡ (sau commit). Chạy nhiều instance thì phải phát sự kiện xóa đệm cho mọi
 instance (giống PolicySettings); hiện chỉ chạy một instance.
 */
@Component
@RequiredArgsConstructor
public class FaceGallery {

    private final FaceProfileRepository profileRepository;

    private volatile Map<UUID, Entry> entries;

    // Embedding của model khác không so được với nhau: người so khớp phải lọc theo model.
    public record Entry(String model, List<float[]> templates) {
    }

    @Transactional(readOnly = true)
    public Map<UUID, Entry> entries() {
        Map<UUID, Entry> current = entries;
        if (current != null) {
            return current;
        }
        synchronized (this) {
            if (entries == null) {
                entries = load();
            }
            return entries;
        }
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onProfileChanged(FaceProfileChangedEvent event) {
        invalidate();
    }

    public void invalidate() {
        entries = null;
    }

    private Map<UUID, Entry> load() {
        Map<UUID, Entry> byEmployee = new HashMap<>();
        for (FaceProfile profile : profileRepository.findByStatus(FaceProfileStatus.ACTIVE)) {
            List<float[]> vectors = profile.getTemplates().stream().map(FaceTemplate::getEmbedding).toList();
            if (!vectors.isEmpty()) {
                byEmployee.put(profile.getEmployeeId(), new Entry(profile.getModel(), vectors));
            }
        }
        return Map.copyOf(byEmployee);
    }
}
