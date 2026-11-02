package com.hrmworkforce.backend.modules.organization.service;

import com.hrmworkforce.backend.modules.approval.spi.OrgDirectory;
import com.hrmworkforce.backend.modules.employee.enums.EmployeeStatus;
import com.hrmworkforce.backend.modules.organization.OrgTestData;
import com.hrmworkforce.backend.support.AbstractIntegrationTest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;

/**
 * OrgQueryService bản thật và bản cài OrgDirectory cho bộ máy duyệt, trên một công ty dựng trong DB:
 * <pre>
 * Ban Giám đốc (BGD, executive): Giám đốc (trưởng) · Phó giám đốc · Trợ lý
 * Phòng PTPM (trưởng Chi):  team BACKEND (trưởng Bình): An (HN), Lan (ĐN), Cũ (đã nghỉ việc)
 *                           team QA (trưởng Dũng): Em
 * Phòng NS (trưởng Hà, HR Hà Nội) · Nga (HR Đà Nẵng)
 * </pre>
 */
@Transactional
class OrgQueryServiceImplIntegrationTest extends AbstractIntegrationTest {

    @Autowired
    private OrgTestData org;
    @Autowired
    private OrgQueryService orgQueryService;
    @Autowired
    private OrgDirectory approvalDirectory;

    private UUID hn;
    private UUID dn;
    private UUID bgd;
    private UUID ptpm;
    private UUID backend;
    private UUID qa;
    private UUID director;
    private UUID deputy;
    private UUID assistant;
    private UUID chi;
    private UUID binh;
    private UUID an;
    private UUID lan;
    private UUID formerMember;
    private UUID dung;
    private UUID em;
    private UUID ha;
    private UUID nga;

    @BeforeEach
    void setUp() {
        hn = org.office("HN");
        dn = org.office("DN");
        bgd = org.department("BGD", true);
        ptpm = org.department("PTPM", false);
        UUID ns = org.department("NS", false);
        backend = org.team("BACKEND", ptpm);
        qa = org.team("QA", ptpm);

        director = org.employee("Giam Doc", hn, bgd, null);
        deputy = org.employee("Pho Giam Doc", hn, bgd, null);
        assistant = org.employee("Tro Ly", hn, bgd, null);
        chi = org.employee("Chi", hn, ptpm, null);
        binh = org.employee("Binh", hn, ptpm, backend);
        an = org.employee("An", hn, ptpm, backend);
        lan = org.employee("Lan", dn, ptpm, backend);
        formerMember = org.employee("Cu", hn, ptpm, backend, EmployeeStatus.TERMINATED);
        dung = org.employee("Dung", hn, ptpm, qa);
        em = org.employee("Em", hn, ptpm, qa);
        ha = org.employee("Ha", hn, ns, null);
        nga = org.employee("Nga", dn, ns, null);

        org.head(bgd, director);
        org.head(ptpm, chi);
        org.head(ns, ha);
        org.lead(backend, binh);
        org.lead(qa, dung);
        org.hrAccount("ha.hr@org.test", ha);
        org.hrAccount("nga.hr@org.test", nga);
    }

    @Test
    void managerChainGoesTeamLeadThenDepartmentHeadThenDirector() {
        assertThat(orgQueryService.managerOf(an)).contains(binh);
        assertThat(orgQueryService.managerOf(lan)).contains(binh);
        assertThat(orgQueryService.managerOf(binh)).contains(chi);
        assertThat(orgQueryService.managerOf(chi)).contains(director);
        assertThat(orgQueryService.managerOf(ha)).contains(director);
        assertThat(orgQueryService.managerOf(nga)).contains(ha);
        assertThat(orgQueryService.managerOf(deputy)).contains(director);
        assertThat(orgQueryService.managerOf(assistant)).contains(director);
        assertThat(orgQueryService.managerOf(director)).isEmpty();
        // Người đã nghỉ việc vẫn tra được (xem lại đơn cũ)
        assertThat(orgQueryService.managerOf(formerMember)).contains(binh);
        assertThat(orgQueryService.managerOf(UUID.randomUUID())).isEmpty();
    }

    @Test
    void vacantOrNoLongerValidHeadsAreSkipped() {
        org.lead(backend, formerMember);
        assertThat(orgQueryService.managerOf(an)).as("trưởng team đã nghỉ việc").contains(chi);

        org.lead(backend, em);
        assertThat(orgQueryService.managerOf(an)).as("trưởng team không thuộc team").contains(chi);

        org.head(ptpm, null);
        assertThat(orgQueryService.managerOf(an)).as("cả trưởng team lẫn trưởng phòng trống").contains(director);
        assertThat(orgQueryService.managerOf(dung)).contains(director);
    }

    @Test
    void withoutAnExecutiveBoardDepartmentHeadsHaveNoManager() {
        org.executive(bgd, false);

        assertThat(orgQueryService.managerOf(chi)).isEmpty();
        assertThat(orgQueryService.managerOf(binh)).contains(chi);
    }

    @Test
    void subordinatesAreTheInverseOfManagerOfAndExcludeFormerEmployees() {
        assertThat(orgQueryService.subordinatesOf(binh, true)).containsExactlyInAnyOrder(an, lan);
        assertThat(orgQueryService.subordinatesOf(chi, true)).containsExactlyInAnyOrder(binh, dung);
        assertThat(orgQueryService.subordinatesOf(chi, false)).containsExactlyInAnyOrder(binh, an, lan, dung, em);
        // Giám đốc quản lý cả công ty. Dùng contains (không containsExactly): nhân viên do test khác để lại trong DB,
        // thuộc phòng không có trưởng, cũng có sếp là giám đốc.
        assertThat(orgQueryService.subordinatesOf(director, true))
                .contains(deputy, assistant, chi, ha)
                .doesNotContain(director, binh, an, nga, formerMember);
        assertThat(orgQueryService.subordinatesOf(director, false))
                .contains(deputy, assistant, chi, binh, an, lan, dung, em, ha, nga)
                .doesNotContain(director, formerMember);
        assertThat(orgQueryService.subordinatesOf(an, false)).isEmpty();
        assertThat(orgQueryService.subordinatesOf(formerMember, false)).isEmpty();
    }

    @Test
    void officeHrDepartmentHeadAndTeamMembers() {
        assertThat(orgQueryService.officeOf(lan)).contains(dn);
        assertThat(orgQueryService.hrOf(an)).containsExactly(ha);
        assertThat(orgQueryService.hrOf(lan)).containsExactly(nga);
        assertThat(orgQueryService.departmentHeadOf(an)).contains(chi);
        assertThat(orgQueryService.departmentHeadOf(chi)).as("tra cứu dữ liệu: có thể là chính mình").contains(chi);
        assertThat(orgQueryService.teamMembersOf(backend)).containsExactlyInAnyOrder(binh, an, lan);
        assertThat(orgQueryService.officeExists(hn)).isTrue();
        assertThat(orgQueryService.teamExists(qa)).isTrue();
        assertThat(orgQueryService.hrOf(UUID.randomUUID())).isEmpty();
        assertThatNullPointerException().isThrownBy(() -> orgQueryService.managerOf(null));
    }

    @Test
    void approvalUsesTheRealOrgChartInsteadOfTheStub() {
        assertThat(approvalDirectory).isInstanceOf(ApprovalOrgDirectory.class);
        assertThat(approvalDirectory.managerOf(an)).contains(binh);
        assertThat(approvalDirectory.departmentHeadOf(an)).contains(chi);
        assertThat(approvalDirectory.departmentHeadOf(chi)).as("theo OrgDirectory: rỗng nếu chính là trưởng phòng")
                .isEmpty();
        assertThat(approvalDirectory.managerOf(director)).isEmpty();
    }

    /** Người vắng dài vẫn là trưởng trên sơ đồ, nhưng bộ máy duyệt đi tiếp lên cấp trên để đơn không nằm chờ. */
    @Test
    void approvalSkipsApproversOnLongLeave() {
        org.status(binh, EmployeeStatus.ON_LEAVE);
        assertThat(orgQueryService.managerOf(an)).contains(binh);
        assertThat(approvalDirectory.managerOf(an)).contains(chi);

        org.status(chi, EmployeeStatus.ON_LEAVE);
        assertThat(approvalDirectory.managerOf(an)).contains(director);
        assertThat(approvalDirectory.departmentHeadOf(an)).contains(director);

        org.status(director, EmployeeStatus.ON_LEAVE);
        assertThat(approvalDirectory.managerOf(an)).as("không còn ai ở trên: bộ máy duyệt tự đẩy lên HR").isEmpty();
    }
}
