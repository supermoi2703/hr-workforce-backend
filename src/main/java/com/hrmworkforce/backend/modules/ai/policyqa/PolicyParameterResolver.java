package com.hrmworkforce.backend.modules.ai.policyqa;

import com.hrmworkforce.backend.modules.ai.policyqa.dto.PolicyQaDtos.ParameterValue;
import com.hrmworkforce.backend.modules.policy.service.PolicySettings;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Lấy giá trị HIỆN HÀNH của các tham số được nhắc trong đoạn tài liệu, vì tài liệu chỉ ghi giá trị mặc định còn HR có
 * thể đã đổi. Chỉ đọc tham số trong {@link PolicyParameterWhitelist}; khóa chưa có giá trị trong DB thì bỏ qua (khi đó
 * câu trả lời dùng số trong tài liệu và nói rõ đó là giá trị mặc định).
 */
@Component
@RequiredArgsConstructor
public class PolicyParameterResolver {

    private final PolicySettings policySettings;

    /**
     * @param officeId văn phòng của người hỏi, null = toàn công ty (vd quản trị viên không có hồ sơ nhân viên)
     */
    public List<ParameterValue> resolve(Collection<PolicyChunk> chunks, UUID officeId, LocalDate today) {
        Set<String> keys = new LinkedHashSet<>();
        for (PolicyChunk chunk : chunks) {
            for (String key : chunk.parameterKeys()) {
                if (PolicyParameterWhitelist.allows(key)) {
                    keys.add(key);
                }
            }
        }
        return keys.stream()
                .map(key -> resolveOne(key, officeId, today))
                .flatMap(Optional::stream)
                .toList();
    }

    private Optional<ParameterValue> resolveOne(String key, UUID officeId, LocalDate today) {
        return policySettings.findRaw(key, officeId, today).map(value -> {
            var next = policySettings.nextChange(key, officeId, today);
            return new ParameterValue(key, value, next.map(PolicySettings.UpcomingValue::value).orElse(null),
                    next.map(PolicySettings.UpcomingValue::validFrom).orElse(null));
        });
    }
}
