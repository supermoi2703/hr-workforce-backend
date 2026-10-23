package com.hrmworkforce.backend.modules.organization.service;

import org.junit.jupiter.api.Test;

import java.util.UUID;

import static com.hrmworkforce.backend.modules.organization.service.OrgMockData.AN;
import static com.hrmworkforce.backend.modules.organization.service.OrgMockData.BINH;
import static com.hrmworkforce.backend.modules.organization.service.OrgMockData.CHI;
import static com.hrmworkforce.backend.modules.organization.service.OrgMockData.DEPARTMENT_SOFTWARE;
import static com.hrmworkforce.backend.modules.organization.service.OrgMockData.DUNG;
import static com.hrmworkforce.backend.modules.organization.service.OrgMockData.EM;
import static com.hrmworkforce.backend.modules.organization.service.OrgMockData.GIANG;
import static com.hrmworkforce.backend.modules.organization.service.OrgMockData.HA;
import static com.hrmworkforce.backend.modules.organization.service.OrgMockData.KHOA;
import static com.hrmworkforce.backend.modules.organization.service.OrgMockData.LAN;
import static com.hrmworkforce.backend.modules.organization.service.OrgMockData.MINH;
import static com.hrmworkforce.backend.modules.organization.service.OrgMockData.NGA;
import static com.hrmworkforce.backend.modules.organization.service.OrgMockData.OFFICE_DN;
import static com.hrmworkforce.backend.modules.organization.service.OrgMockData.OFFICE_HN;
import static com.hrmworkforce.backend.modules.organization.service.OrgMockData.POSITION_DEVELOPER;
import static com.hrmworkforce.backend.modules.organization.service.OrgMockData.TEAM_BACKEND;
import static com.hrmworkforce.backend.modules.organization.service.OrgMockData.TEAM_MOBILE;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;

/**
 * Kiểm tra bản giả lập theo bảng "kết quả mong đợi" trong modules/organization/README.md. Bản thật ở 1.3 phải cho
 * cùng kết quả trên cùng dữ liệu.
 */
class MockOrgQueryServiceTest {

    private final OrgQueryService org = new MockOrgQueryService();

    @Test
    void managerFollowsTeamLeadThenDepartmentHead() {
        assertThat(org.managerOf(AN)).contains(BINH);
        assertThat(org.managerOf(LAN)).contains(BINH);
        assertThat(org.managerOf(EM)).contains(DUNG);
        assertThat(org.managerOf(BINH)).contains(CHI);
        assertThat(org.managerOf(DUNG)).contains(CHI);
        assertThat(org.managerOf(GIANG)).contains(CHI);
        assertThat(org.managerOf(MINH)).contains(CHI);
        assertThat(org.managerOf(NGA)).contains(HA);
    }

    @Test
    void departmentHeadsHaveNoManager() {
        assertThat(org.managerOf(CHI)).isEmpty();
        assertThat(org.managerOf(HA)).isEmpty();
    }

    @Test
    void terminatedEmployeeKeepsManagerButIsNotListedAnywhere() {
        assertThat(org.managerOf(KHOA)).contains(BINH);
        assertThat(org.subordinatesOf(BINH, true)).doesNotContain(KHOA);
        assertThat(org.subordinatesOf(CHI, false)).doesNotContain(KHOA);
        assertThat(org.teamMembersOf(TEAM_BACKEND)).doesNotContain(KHOA);
    }

    @Test
    void directSubordinates() {
        assertThat(org.subordinatesOf(CHI, true)).containsExactlyInAnyOrder(BINH, DUNG, GIANG, MINH);
        assertThat(org.subordinatesOf(BINH, true)).containsExactlyInAnyOrder(AN, LAN);
        assertThat(org.subordinatesOf(HA, true)).containsExactly(NGA);
        assertThat(org.subordinatesOf(AN, true)).isEmpty();
    }

    @Test
    void allSubordinatesIncludeEveryLevel() {
        assertThat(org.subordinatesOf(CHI, false))
                .containsExactlyInAnyOrder(BINH, DUNG, GIANG, MINH, AN, LAN, EM);
        assertThat(org.subordinatesOf(DUNG, false)).containsExactly(EM);
    }

    @Test
    void officeOfEmployee() {
        assertThat(org.officeOf(AN)).contains(OFFICE_HN);
        assertThat(org.officeOf(LAN)).contains(OFFICE_DN);
    }

    @Test
    void hrOfReturnsHrOfTheSameOfficeIncludingSelf() {
        assertThat(org.hrOf(AN)).containsExactly(HA);
        assertThat(org.hrOf(LAN)).containsExactly(NGA);
        assertThat(org.hrOf(HA)).containsExactly(HA);
    }

    @Test
    void departmentHeadOfCanBeTheEmployeeThemself() {
        assertThat(org.departmentHeadOf(AN)).contains(CHI);
        assertThat(org.departmentHeadOf(NGA)).contains(HA);
        assertThat(org.departmentHeadOf(CHI)).contains(CHI);
    }

    @Test
    void teamMembersIncludeTheLead() {
        assertThat(org.teamMembersOf(TEAM_BACKEND)).containsExactlyInAnyOrder(BINH, AN, LAN);
        assertThat(org.teamMembersOf(TEAM_MOBILE)).containsExactly(GIANG);
    }

    @Test
    void knownOrgUnitsExist() {
        assertThat(org.officeExists(OFFICE_HN)).isTrue();
        assertThat(org.departmentExists(DEPARTMENT_SOFTWARE)).isTrue();
        assertThat(org.teamExists(TEAM_MOBILE)).isTrue();
        assertThat(org.positionExists(POSITION_DEVELOPER)).isTrue();
    }

    @Test
    void unknownIdsGiveEmptyResultsInsteadOfErrors() {
        UUID unknown = UUID.randomUUID();
        assertThat(org.managerOf(unknown)).isEmpty();
        assertThat(org.subordinatesOf(unknown, true)).isEmpty();
        assertThat(org.subordinatesOf(unknown, false)).isEmpty();
        assertThat(org.officeOf(unknown)).isEmpty();
        assertThat(org.hrOf(unknown)).isEmpty();
        assertThat(org.departmentHeadOf(unknown)).isEmpty();
        assertThat(org.teamMembersOf(unknown)).isEmpty();
        assertThat(org.officeExists(unknown)).isFalse();
        assertThat(org.departmentExists(unknown)).isFalse();
        assertThat(org.teamExists(unknown)).isFalse();
        assertThat(org.positionExists(unknown)).isFalse();
    }

    @Test
    void nullIdIsRejected() {
        assertThatNullPointerException().isThrownBy(() -> org.managerOf(null));
        assertThatNullPointerException().isThrownBy(() -> org.officeExists(null));
    }
}
