package com.hrmworkforce.backend.modules.policy.service;

import com.hrmworkforce.backend.modules.policy.enums.PolicyValueType;
import com.hrmworkforce.backend.modules.policy.service.PolicySettings.CachedPolicy;
import com.hrmworkforce.backend.modules.policy.service.PolicySettings.CachedValue;
import com.hrmworkforce.backend.modules.policy.service.PolicySettings.UpcomingValue;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** nextChange: giá trị đã lên lịch sẽ có hiệu lực sau hôm nay (trợ lý hỏi đáp báo "từ ngày X là Y"). */
class PolicyUpcomingValueTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 11, 17);
    private static final UUID OFFICE = UUID.randomUUID();

    @Test
    void noScheduledChangeMeansEmpty() {
        CachedPolicy policy = policy(true, value(null, "2", TODAY.minusYears(1)));

        assertThat(PolicySettings.upcoming(policy, null, TODAY)).isEmpty();
    }

    @Test
    void theEarliestFutureValueThatActuallyChangesTheResultIsReturned() {
        CachedPolicy policy = policy(true,
                value(null, "2", TODAY.minusYears(1)),
                value(null, "3", TODAY.plusDays(10)),
                value(null, "4", TODAY.plusDays(40)));

        assertThat(PolicySettings.upcoming(policy, null, TODAY))
                .contains(new UpcomingValue(TODAY.plusDays(10), "3"));
    }

    @Test
    void aFutureValueEqualToTheCurrentOneIsNotAChange() {
        CachedPolicy policy = policy(true,
                value(null, "2", TODAY.minusYears(1)),
                value(null, "2", TODAY.plusDays(10)),
                value(null, "5", TODAY.plusDays(20)));

        assertThat(PolicySettings.upcoming(policy, null, TODAY))
                .contains(new UpcomingValue(TODAY.plusDays(20), "5"));
    }

    @Test
    void aCompanyWideChangeDoesNotAffectAnOfficeWithItsOwnValue() {
        CachedPolicy policy = policy(true,
                value(null, "2", TODAY.minusYears(1)),
                value(OFFICE, "1", TODAY.minusDays(5)),
                value(null, "3", TODAY.plusDays(10)));

        assertThat(PolicySettings.upcoming(policy, OFFICE, TODAY)).isEmpty();
        assertThat(PolicySettings.upcoming(policy, null, TODAY)).contains(new UpcomingValue(TODAY.plusDays(10), "3"));
    }

    @Test
    void anOfficeValueScheduledForTheFutureIsReportedToThatOfficeOnly() {
        CachedPolicy policy = policy(true,
                value(null, "2", TODAY.minusYears(1)),
                value(OFFICE, "4", TODAY.plusDays(7)));

        assertThat(PolicySettings.upcoming(policy, OFFICE, TODAY)).contains(new UpcomingValue(TODAY.plusDays(7), "4"));
        assertThat(PolicySettings.upcoming(policy, null, TODAY)).isEmpty();
        assertThat(PolicySettings.upcoming(policy, UUID.randomUUID(), TODAY)).isEmpty();
    }

    @Test
    void aKeyThatIsNotOfficeOverridableIgnoresOfficeValues() {
        CachedPolicy policy = policy(false,
                value(null, "2", TODAY.minusYears(1)),
                value(OFFICE, "9", TODAY.plusDays(7)));

        assertThat(PolicySettings.upcoming(policy, OFFICE, TODAY)).isEmpty();
    }

    private static CachedPolicy policy(boolean officeOverridable, CachedValue... values) {
        // CachedPolicy yêu cầu valid_from giảm dần
        List<CachedValue> sorted = List.of(values).stream()
                .sorted(Comparator.comparing(CachedValue::validFrom).reversed())
                .toList();
        return new CachedPolicy("leave.annual_days", PolicyValueType.INTEGER, officeOverridable, sorted);
    }

    private static CachedValue value(UUID officeId, String raw, LocalDate validFrom) {
        return new CachedValue(officeId, validFrom, raw, Integer.valueOf(raw));
    }
}
