package com.hrmworkforce.backend.modules.policy.service;

import com.hrmworkforce.backend.modules.policy.enums.PolicyValueType;
import com.hrmworkforce.backend.modules.policy.service.PolicySettings.CachedPolicy;
import com.hrmworkforce.backend.modules.policy.service.PolicySettings.CachedValue;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** Kiểm tra lúc khởi động: khóa thiếu giá trị toàn công ty hiệu lực hôm nay bị phát hiện. */
class PolicyStartupValidationTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 10, 23);

    @Test
    void keysWithoutCompanyWideValueInEffectAreReported() {
        Map<String, CachedPolicy> policies = Map.of(
                "a.ok", policy("a.ok", value(null, TODAY.minusYears(1))),
                "b.future_only", policy("b.future_only", value(null, TODAY.plusDays(1))),
                "c.office_only", policy("c.office_only", value(UUID.randomUUID(), TODAY.minusYears(1))),
                "d.none", policy("d.none"));

        assertThat(PolicySettings.missingCompanyWideValues(policies, TODAY))
                .containsExactly("b.future_only", "c.office_only", "d.none");
    }

    private static CachedPolicy policy(String key, CachedValue... values) {
        return new CachedPolicy(key, PolicyValueType.INTEGER, true, List.of(values));
    }

    private static CachedValue value(UUID officeId, LocalDate validFrom) {
        return new CachedValue(officeId, validFrom, "1", 1);
    }
}
