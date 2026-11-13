package com.hrmworkforce.backend.modules.dashboard.service;

import com.hrmworkforce.backend.modules.dashboard.dto.DashboardDtos.Slice;
import com.hrmworkforce.backend.modules.employee.dto.EmployeeSummary;
import com.hrmworkforce.backend.modules.employee.enums.EmployeeLevel;
import com.hrmworkforce.backend.modules.employee.enums.EmployeeStatus;
import com.hrmworkforce.backend.modules.employee.enums.EmploymentType;
import com.hrmworkforce.backend.modules.organization.dto.response.OrgUnitRefResponse;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

// Cơ cấu nhân sự của khối HR (README module dashboard mục 3).
class HeadcountMixTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 11, 13);

    private static EmployeeSummary person(UUID office, EmployeeLevel level, EmploymentType type, LocalDate hired) {
        return new EmployeeSummary(UUID.randomUUID(), "NV", "Người", "a@b.c", office, null, null, null, level, type,
                EmployeeStatus.ACTIVE, hired, null);
    }

    @Test
    void tenureIsCountedInWholeYears() {
        assertThat(HeadcountMix.tenure(TODAY.minusMonths(11), TODAY)).isEqualTo("LT_1");
        assertThat(HeadcountMix.tenure(TODAY.minusYears(1), TODAY)).isEqualTo("1_3");
        assertThat(HeadcountMix.tenure(TODAY.minusYears(3).plusDays(1), TODAY)).isEqualTo("1_3");
        assertThat(HeadcountMix.tenure(TODAY.minusYears(3), TODAY)).isEqualTo("3_5");
        assertThat(HeadcountMix.tenure(TODAY.minusYears(5), TODAY)).isEqualTo("GT_5");
        // Người sắp vào chưa có thâm niên
        assertThat(HeadcountMix.tenure(TODAY.plusDays(3), TODAY)).isEqualTo("LT_1");
    }

    @Test
    void fixedGroupsAreAlwaysPresentInOrder() {
        UUID hn = UUID.randomUUID();
        List<EmployeeSummary> people = List.of(
                person(hn, EmployeeLevel.FRESHER, EmploymentType.INTERN, TODAY.minusMonths(2)),
                person(hn, EmployeeLevel.PRINCIPAL, EmploymentType.FULL_TIME, TODAY.minusYears(6)),
                person(hn, EmployeeLevel.LEAD, EmploymentType.FULL_TIME, TODAY.minusYears(2)));

        assertThat(HeadcountMix.byLevel(people)).extracting(Slice::key, Slice::count).containsExactly(
                tuple("INTERN_FRESHER", 1),
                tuple("JUNIOR", 0),
                tuple("MIDDLE", 0),
                tuple("SENIOR", 0),
                tuple("LEAD_PRINCIPAL", 2));
        assertThat(HeadcountMix.byTenure(people, TODAY)).extracting(Slice::count).containsExactly(1, 1, 0, 1);
        assertThat(HeadcountMix.byEmploymentType(people)).extracting(Slice::key)
                .containsExactly("FULL_TIME", "PROBATION", "INTERN", "CONTRACTOR");
    }

    @Test
    void officesBeyondFiveFoldIntoOther() {
        Map<UUID, OrgUnitRefResponse> refs = new HashMap<>();
        List<EmployeeSummary> people = new ArrayList<>();
        for (int office = 1; office <= 7; office++) {
            UUID id = UUID.randomUUID();
            refs.put(id, new OrgUnitRefResponse(id, "VP" + office, "Văn phòng " + office));
            for (int i = 0; i < office; i++) {
                people.add(person(id, EmployeeLevel.MIDDLE, EmploymentType.FULL_TIME, TODAY.minusYears(2)));
            }
        }

        List<Slice> slices = HeadcountMix.byOffice(people, refs);

        assertThat(slices).hasSize(5);
        assertThat(slices).extracting(Slice::label).containsExactly("Văn phòng 7", "Văn phòng 6", "Văn phòng 5",
                "Văn phòng 4", null);
        assertThat(slices.getLast()).extracting(Slice::key, Slice::count).containsExactly("OTHER", 6);
        // Không quá 5 văn phòng thì không gộp
        assertThat(HeadcountMix.byOffice(people.subList(0, 3), refs)).extracting(Slice::key)
                .doesNotContain("OTHER");
    }
}
