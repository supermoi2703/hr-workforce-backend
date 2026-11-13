package com.hrmworkforce.backend.modules.project.controller;

import com.hrmworkforce.backend.modules.employee.enums.EmployeeStatus;
import com.hrmworkforce.backend.modules.employee.event.EmployeeStatusChangedEvent;
import com.hrmworkforce.backend.modules.employee.repository.EmployeeRepository;
import com.hrmworkforce.backend.modules.organization.OrgTestData;
import com.hrmworkforce.backend.modules.organization.constant.OrgConstants;
import com.hrmworkforce.backend.modules.project.dto.AllocationView;
import com.hrmworkforce.backend.modules.project.entity.ProjectMember;
import com.hrmworkforce.backend.modules.project.enums.ProjectRole;
import com.hrmworkforce.backend.modules.project.event.AllocationChangedEvent;
import com.hrmworkforce.backend.modules.project.repository.ProjectMemberRepository;
import com.hrmworkforce.backend.modules.project.service.AllocationQueryService;
import com.hrmworkforce.backend.modules.user.constant.RoleCodes;
import com.hrmworkforce.backend.modules.user.entity.User;
import com.hrmworkforce.backend.modules.user.repository.RoleRepository;
import com.hrmworkforce.backend.modules.user.repository.UserRepository;
import com.hrmworkforce.backend.modules.user.enums.UserStatus;
import com.hrmworkforce.backend.support.AbstractIntegrationTest;
import com.hrmworkforce.backend.support.TestEmployeeFactory;
import com.hrmworkforce.backend.support.TestTokens;
import com.hrmworkforce.backend.support.TestUserFactory;
import com.jayway.jsonpath.JsonPath;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.event.ApplicationEvents;
import org.springframework.test.context.event.RecordApplicationEvents;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Đề xuất phân bổ có duyệt (3.4), README module project mục 8.
 * <p>
 * Công ty mẫu: Thành là giám đốc. Phòng PTPM: trưởng phòng Chi, team Backend có trưởng team Bình và An. Phòng Kinh doanh:
 * trưởng phòng Minh, nhân viên Lan (PM dự án CRM của phòng Kinh doanh) và Dũng. Hà là HR. Chi là PM dự án HRM của PTPM.
 */
@Transactional
@RecordApplicationEvents
class AllocationIntegrationTest extends AbstractIntegrationTest {

    @Autowired
    private AllocationQueryService allocationQueryService;
    @Autowired
    private OrgTestData org;
    @Autowired
    private TestUserFactory users;
    @Autowired
    private TestEmployeeFactory employeeFactory;
    @Autowired
    private EmployeeRepository employeeRepository;
    @Autowired
    private TestTokens tokens;
    @Autowired
    private ProjectMemberRepository memberRepository;
    @Autowired
    private JdbcTemplate jdbcTemplate;
    @Autowired
    private EntityManager entityManager;
    @Autowired
    private ApplicationEventPublisher publisher;
    @Autowired
    private ApplicationEvents events;
    @Autowired
    private Clock clock;
    @Autowired
    private RoleRepository roleRepository;
    @Autowired
    private UserRepository userRepository;

    private UUID hn;
    private UUID ptpm;
    private UUID sales;
    private UUID thanh;
    private UUID chi;
    private UUID binh;
    private UUID an;
    private UUID minh;
    private UUID lan;
    private UUID dung;

    private String thanhToken;
    private String chiToken;
    private String binhToken;
    private String anToken;
    private String minhToken;
    private String lanToken;
    private String dungToken;
    private String hrToken;
    private String adminToken;

    private LocalDate today;
    private UUID crm;
    private UUID hrm;

    @BeforeEach
    void setUp() throws Exception {
        today = LocalDate.now(clock.withZone(OrgConstants.BUSINESS_ZONE));
        hn = org.office("ALHN");
        UUID board = org.department("ALBGD", true);
        ptpm = org.department("ALDEV", false);
        sales = org.department("ALSALE", false);
        UUID backend = org.team("ALBACK", ptpm);
        thanh = org.employee("Thanh", hn, board, null);
        chi = org.employee("Chi", hn, ptpm, null);
        binh = org.employee("Binh", hn, ptpm, backend);
        an = org.employee("An", hn, ptpm, backend);
        minh = org.employee("Minh", hn, sales, null);
        lan = org.employee("Lan", hn, sales, null);
        dung = org.employee("Dung", hn, sales, null);
        UUID ha = org.employee("Ha", hn, sales, null);
        org.head(board, thanh);
        org.head(ptpm, chi);
        org.head(sales, minh);
        org.lead(backend, binh);

        thanhToken = token("thanh@alloc.test", RoleCodes.MANAGER, thanh);
        chiToken = token("chi@alloc.test", RoleCodes.MANAGER, chi);
        binhToken = token("binh@alloc.test", RoleCodes.MANAGER, binh);
        anToken = token("an@alloc.test", RoleCodes.EMPLOYEE, an);
        minhToken = token("minh@alloc.test", RoleCodes.MANAGER, minh);
        lanToken = token("lan@alloc.test", RoleCodes.EMPLOYEE, lan);
        dungToken = token("dung@alloc.test", RoleCodes.EMPLOYEE, dung);
        hrToken = token("ha@alloc.test", RoleCodes.HR, ha);
        adminToken = tokens.bearer(users.create("admin@alloc.test", UserStatus.ACTIVE, RoleCodes.ADMIN));

        crm = project("CRM", sales, lan, 50, null);
        hrm = project("HRM", ptpm, chi, 30, null);
    }

    // ===== Ai duyệt =====

    @Test
    void pmProposesAndTheDepartmentHeadApproves() throws Exception {
        LocalDate from = today.plusDays(7);
        ResultActions created = propose(lanToken, crm, 50, from, null, an)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data[0].status").value("PENDING"))
                .andExpect(jsonPath("$.data[0].employee.id").value(an.toString()))
                .andExpect(jsonPath("$.data[0].requestedBy.id").value(lan.toString()))
                .andExpect(jsonPath("$.data[0].projectCode").value("CRM"));
        String approval = read(created, "$.data[0].approvalRequestId");

        // Một bước, cần đủ: Chi (trưởng phòng của An) chờ duyệt, Lan (PM, người tạo) đã đồng ý sẵn
        detail(lanToken, approval)
                .andExpect(jsonPath("$.data.steps", hasSize(1)))
                .andExpect(jsonPath("$.data.steps[0].mode").value("ALL"))
                .andExpect(jsonPath("$.data.steps[0].approvers[?(@.employeeId == '%s')].assignment".formatted(lan))
                        .value("REQUESTER_PRE_APPROVED"))
                .andExpect(jsonPath("$.data.steps[0].approvers[?(@.employeeId == '%s')].decision".formatted(chi))
                        .value("PENDING"))
                .andExpect(jsonPath("$.data.request.subjectEmployeeId").value(an.toString()))
                .andExpect(jsonPath("$.data.request.title", containsString("CRM")));
        // An và trưởng team Bình theo dõi được, không duyệt
        detail(anToken, approval).andExpect(status().isOk());
        detail(binhToken, approval).andExpect(status().isOk());
        assertThat(rows(crm, an)).isEmpty();

        approve(chiToken, approval).andExpect(jsonPath("$.data.status").value("APPROVED"));

        assertThat(rows(crm, an)).singleElement().satisfies(row -> {
            assertThat(row.getRole()).isEqualTo(ProjectRole.MEMBER);
            assertThat(row.getAllocationPercent()).isEqualTo(50);
            assertThat(row.getFromDate()).isEqualTo(from);
            assertThat(row.getToDate()).isNull();
        });
        requests(lanToken, crm).andExpect(jsonPath("$.data[0].status").value("APPROVED"));
        assertThat(count("select count(*) from audit_logs where action = 'ALLOCATION_APPLIED' and target_label = 'CRM'"))
                .isEqualTo(1);
        assertThat(events.stream(AllocationChangedEvent.class)).singleElement()
                .satisfies(event -> assertThat(event.percent()).isEqualTo(50));
    }

    @Test
    void departmentHeadOffersOwnStaffAndThePmApproves() throws Exception {
        String approval = read(propose(chiToken, crm, 40, today.plusDays(3), null, an).andExpect(status().isCreated()),
                "$.data[0].approvalRequestId");

        detail(chiToken, approval)
                .andExpect(jsonPath("$.data.steps[0].approvers[?(@.employeeId == '%s')].assignment".formatted(chi))
                        .value("REQUESTER_PRE_APPROVED"));
        approve(lanToken, approval).andExpect(jsonPath("$.data.status").value("APPROVED"));

        assertThat(rows(crm, an)).extracting(ProjectMember::getAllocationPercent).containsExactly(40);
    }

    @Test
    void pmWhoIsAlsoTheDepartmentHeadPassesStraightThrough() throws Exception {
        propose(chiToken, hrm, 50, today, null, an)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data[0].status").value("APPROVED"));

        assertThat(rows(hrm, an)).extracting(ProjectMember::getAllocationPercent).containsExactly(50);
    }

    @Test
    void departmentHeadAllocatingHerselfNeedsTheDirectorAndThePm() throws Exception {
        String approval = read(propose(chiToken, crm, 20, today.plusDays(1), null, chi)
                .andExpect(status().isCreated()), "$.data[0].approvalRequestId");

        // Không tự duyệt phía nhân sự: giám đốc Thành giữ ghế đó, Chi không được ghi đồng ý sẵn
        detail(chiToken, approval)
                .andExpect(jsonPath("$.data.steps[0].approvers[*].employeeId",
                        containsInAnyOrder(thanh.toString(), lan.toString())))
                .andExpect(jsonPath("$.data.steps[0].approvers[*].decision", containsInAnyOrder("PENDING", "PENDING")));
        approve(thanhToken, approval).andExpect(jsonPath("$.data.status").value("PENDING"));
        approve(lanToken, approval).andExpect(jsonPath("$.data.status").value("APPROVED"));

        assertThat(rows(crm, chi)).extracting(ProjectMember::getAllocationPercent).containsExactly(20);
    }

    @Test
    void rejectedAndWithdrawnRequestsChangeNothing() throws Exception {
        String rejected = read(propose(lanToken, crm, 50, today.plusDays(1), null, an), "$.data[0].approvalRequestId");
        reject(chiToken, rejected).andExpect(jsonPath("$.data.status").value("REJECTED"));
        String withdrawn = read(propose(lanToken, crm, 50, today.plusDays(1), null, an),
                "$.data[0].approvalRequestId");
        send(post("/api/approvals/" + withdrawn + "/withdraw"), lanToken, "{}")
                .andExpect(jsonPath("$.data.status").value("WITHDRAWN"));

        assertThat(rows(crm, an)).isEmpty();
        requests(lanToken, crm).andExpect(jsonPath("$.data[*].status", containsInAnyOrder("REJECTED", "WITHDRAWN")));
        requests(lanToken, crm, "PENDING").andExpect(jsonPath("$.data", hasSize(0)));
    }

    // ===== Trần 100% =====

    @Test
    void goingOverOneHundredPercentIsBlockedCountingPendingRequests() throws Exception {
        member(hrm, an, 60, today.minusDays(10), null);

        propose(lanToken, crm, 50, today.plusDays(1), null, an)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("ALLOCATION_OVER_LIMIT"))
                .andExpect(jsonPath("$.message", containsString("110%")));
        propose(lanToken, crm, 40, today.plusDays(1), null, an).andExpect(status().isCreated());

        // 60 đã duyệt + 40 đang chờ: dự án thứ ba không xin thêm được, kể cả 5%
        UUID third = project("ERP", sales, dung, 50, null);
        propose(dungToken, third, 5, today.plusDays(1), null, an)
                .andExpect(jsonPath("$.code").value("ALLOCATION_OVER_LIMIT"));
        // Hết đề xuất đang chờ thì chỗ được trả lại
        send(post("/api/approvals/" + read(requests(lanToken, crm), "$.data[0].approvalRequestId") + "/withdraw"),
                lanToken, "{}").andExpect(status().isOk());
        propose(dungToken, third, 40, today.plusDays(1), null, an).andExpect(status().isCreated());
    }

    @Test
    void approvalChecksTheLimitAgainOnApprovedAllocations() throws Exception {
        String approval = read(propose(lanToken, crm, 50, today.plusDays(1), null, an),
                "$.data[0].approvalRequestId");
        // Dữ liệu nhập ngoài luồng đề xuất (vd seed) làm An đã đủ 60% ở HRM
        member(hrm, an, 60, today, null);

        approve(chiToken, approval)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("ALLOCATION_OVER_LIMIT"));
        assertThat(rows(crm, an)).isEmpty();
    }

    @Test
    void assigningThePmCountsTowardsTheLimit() throws Exception {
        member(crm, dung, 80, today.minusDays(5), null);

        send(post("/api/projects"), adminToken, projectJson("PMX", ptpm, dung, 30, null))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("ALLOCATION_OVER_LIMIT"));
        send(put("/api/projects/" + hrm + "/pm"), chiToken, "{\"employeeId\": \"%s\", \"allocationPercent\": 30}"
                .formatted(dung)).andExpect(jsonPath("$.code").value("ALLOCATION_OVER_LIMIT"));
        send(put("/api/projects/" + hrm + "/pm"), chiToken, "{\"employeeId\": \"%s\", \"allocationPercent\": 20}"
                .formatted(dung)).andExpect(status().isOk());
        // Đổi % của PM hiện tại cũng tính trần: Lan đang 50% ở CRM, thêm 30% ở HRM
        member(hrm, lan, 30, today, null);
        send(put("/api/projects/" + crm + "/pm"), minhToken, "{\"employeeId\": \"%s\", \"allocationPercent\": 80}"
                .formatted(lan)).andExpect(jsonPath("$.code").value("ALLOCATION_OVER_LIMIT"));
        send(put("/api/projects/" + crm + "/pm"), minhToken, "{\"employeeId\": \"%s\", \"allocationPercent\": 70}"
                .formatted(lan)).andExpect(status().isOk());
    }

    // ===== Đổi theo giai đoạn, kết thúc sớm =====

    @Test
    void aRequestSetsThePercentForItsPeriodAndKeepsTheRest() throws Exception {
        member(crm, an, 50, today.minusDays(30), null);

        String approval = read(propose(lanToken, crm, 100, today.plusDays(10), today.plusDays(20), an),
                "$.data[0].approvalRequestId");
        approve(chiToken, approval).andExpect(jsonPath("$.data.status").value("APPROVED"));

        assertThat(rows(crm, an)).extracting(ProjectMember::getFromDate, ProjectMember::getToDate,
                ProjectMember::getAllocationPercent).containsExactly(
                tuple(today.minusDays(30), today.plusDays(9), 50),
                tuple(today.plusDays(10), today.plusDays(20), 100),
                tuple(today.plusDays(21), null, 50));
        // Danh sách người tham gia hiện mọi giai đoạn chưa kết thúc
        send(get("/api/projects/" + crm + "/members"), lanToken, null)
                .andExpect(jsonPath("$.data[?(@.employee.id == '%s')]".formatted(an), hasSize(3)));
    }

    @Test
    void anObserverBecomesAMemberForThePeriod() throws Exception {
        send(post("/api/projects/" + crm + "/observers"), lanToken, "{\"employeeId\": \"%s\"}".formatted(dung))
                .andExpect(status().isCreated());

        String approval = read(propose(lanToken, crm, 30, today.plusDays(5), null, dung),
                "$.data[0].approvalRequestId");
        approve(minhToken, approval).andExpect(jsonPath("$.data.status").value("APPROVED"));

        assertThat(rows(crm, dung)).extracting(ProjectMember::getRole, ProjectMember::getToDate)
                .containsExactly(tuple(ProjectRole.OBSERVER, today.plusDays(4)), tuple(ProjectRole.MEMBER, null));
    }

    @Test
    void endingEarlyNeedsNoApprovalAndDropsLaterRequests() throws Exception {
        member(crm, an, 50, today.minusDays(30), null);
        String later = read(propose(lanToken, crm, 80, today.plusDays(30), null, an),
                "$.data[0].approvalRequestId");

        send(post("/api/projects/" + crm + "/members/" + an + "/end"), lanToken,
                "{\"lastDay\": \"%s\"}".formatted(today.plusDays(9))).andExpect(status().isOk());

        assertThat(rows(crm, an)).extracting(ProjectMember::getToDate).containsExactly(today.plusDays(9));
        detail(lanToken, later).andExpect(jsonPath("$.data.request.status").value("WITHDRAWN"));
        assertThat(count("select count(*) from audit_logs where action = 'ALLOCATION_ENDED'")).isEqualTo(1);

        // Rời ngay: hôm nay không còn là thành viên
        send(post("/api/projects/" + crm + "/members/" + an + "/end"), lanToken, null).andExpect(status().isOk());
        assertThat(rows(crm, an)).extracting(ProjectMember::getToDate).containsExactly(today.minusDays(1));
        send(post("/api/projects/" + crm + "/members/" + an + "/end"), lanToken, null)
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("ALLOCATION_MEMBER_NOT_FOUND"));
        send(post("/api/projects/" + crm + "/members/" + dung + "/end"), anToken, null)
                .andExpect(status().isForbidden());
    }

    // ===== Rút khi dự án hoặc người thay đổi =====

    @Test
    void changingThePmWithdrawsPendingRequests() throws Exception {
        String approval = read(propose(chiToken, crm, 40, today.plusDays(1), null, an),
                "$.data[0].approvalRequestId");

        send(put("/api/projects/" + crm + "/pm"), minhToken, "{\"employeeId\": \"%s\", \"allocationPercent\": 20}"
                .formatted(dung)).andExpect(status().isOk());

        detail(chiToken, approval).andExpect(jsonPath("$.data.request.status").value("WITHDRAWN"));
        requests(minhToken, crm).andExpect(jsonPath("$.data[0].status").value("WITHDRAWN"));
    }

    @Test
    void closingTheProjectWithdrawsPendingRequestsAndEndsLaterAllocations() throws Exception {
        member(crm, dung, 50, today.minusDays(5), today.plusDays(60));
        String approval = read(propose(lanToken, crm, 40, today.plusDays(1), null, an),
                "$.data[0].approvalRequestId");

        send(post("/api/projects/" + crm + "/close"), minhToken, null).andExpect(status().isOk());

        detail(lanToken, approval).andExpect(jsonPath("$.data.request.status").value("WITHDRAWN"));
        assertThat(rows(crm, dung)).extracting(ProjectMember::getToDate).containsExactly(today);
    }

    @Test
    void leavingTheCompanyWithdrawsRequestsAboutThePerson() throws Exception {
        String approval = read(propose(lanToken, crm, 40, today.plusDays(1), null, an),
                "$.data[0].approvalRequestId");

        org.status(an, EmployeeStatus.TERMINATED);
        publisher.publishEvent(new EmployeeStatusChangedEvent(an, EmployeeStatus.ACTIVE, EmployeeStatus.TERMINATED));

        detail(lanToken, approval).andExpect(jsonPath("$.data.request.status").value("WITHDRAWN"));
    }

    // ===== Kiểm tra đầu vào, quyền =====

    @Test
    void onlyProjectManagersAndTheHeadOfThePersonCanPropose() throws Exception {
        propose(anToken, crm, 20, today, null, an).andExpect(status().isForbidden());
        propose(binhToken, crm, 20, today, null, an).andExpect(status().isForbidden());
        propose(hrToken, crm, 20, today, null, an).andExpect(status().isForbidden());
        propose(minhToken, hrm, 20, today, null, an).andExpect(status().isForbidden());
        propose(minhToken, hrm, 20, today, null, dung).andExpect(status().isCreated());
        propose(adminToken, crm, 20, today, null, an).andExpect(status().isCreated());

        requests(dungToken, crm).andExpect(status().isForbidden());
        // Đơn phân bổ hiện % của cả đội: chỉ người xem được mọi người (HR toàn công ty), HR văn phòng thì không
        requests(hrToken, crm).andExpect(status().isForbidden());
        requests(companyHrToken(), crm).andExpect(status().isOk());
    }

    @Test
    void invalidRequestsAreRejected() throws Exception {
        UUID ending = project("FIX", sales, lan, 10, today.plusDays(60));

        propose(lanToken, crm, 50, today.minusDays(1), null, an)
                .andExpect(jsonPath("$.code").value("ALLOCATION_DATES_INVALID"));
        propose(lanToken, ending, 50, today, null, an)
                .andExpect(jsonPath("$.code").value("ALLOCATION_DATES_INVALID"));
        propose(lanToken, ending, 50, today, today.plusDays(61), an)
                .andExpect(jsonPath("$.code").value("ALLOCATION_DATES_INVALID"));
        propose(lanToken, crm, 33, today, null, an)
                .andExpect(jsonPath("$.code").value("PROJECT_ALLOCATION_PERCENT_INVALID"));
        propose(lanToken, crm, 20, today, null, lan)
                .andExpect(jsonPath("$.code").value("ALLOCATION_EMPLOYEE_IS_PM"));
        send(post("/api/projects/" + crm + "/allocation-requests"), lanToken,
                "{\"employeeIds\": [], \"percent\": 20, \"fromDate\": \"%s\"}".formatted(today))
                .andExpect(status().isBadRequest());

        propose(lanToken, ending, 50, today, today.plusDays(60), an).andExpect(status().isCreated());
        propose(lanToken, ending, 10, today.plusDays(30), today.plusDays(40), an)
                .andExpect(jsonPath("$.code").value("ALLOCATION_REQUEST_PENDING"));

        org.status(dung, EmployeeStatus.ON_LEAVE);
        propose(lanToken, crm, 20, today, null, dung)
                .andExpect(jsonPath("$.code").value("PROJECT_EMPLOYEE_NOT_ACTIVE"));
    }

    @Test
    void aWholeBatchFailsWhenOnePersonIsOverTheLimit() throws Exception {
        member(hrm, an, 90, today, null);

        propose(lanToken, crm, 20, today, null, dung, an)
                .andExpect(jsonPath("$.code").value("ALLOCATION_OVER_LIMIT"));
        requests(lanToken, crm).andExpect(jsonPath("$.data", hasSize(0)));
        propose(lanToken, crm, 10, today, null, dung, an)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data", hasSize(2)));
    }

    // ===== Còn trống, lịch phân bổ =====

    @Test
    void availabilityAndCandidatesShowWhatIsLeft() throws Exception {
        member(hrm, an, 60, today, today.plusDays(9));
        UUID erp = project("ERP", sales, dung, 50, null);
        propose(dungToken, erp, 20, today.plusDays(20), null, an)
                .andExpect(jsonPath("$.data[0].status").value("PENDING"));

        send(get("/api/projects/" + crm + "/allocation-availability")
                .param("employeeId", an.toString()).param("from", today.toString())
                .param("to", today.plusDays(30).toString()), lanToken, null)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.freePercent").value(40))
                .andExpect(jsonPath("$.data.segments[*].heldPercent").value(contains(60, 0, 20)));
        send(get("/api/projects/" + crm + "/member-candidates").param("sourceTeamId", teamOf(an).toString())
                .param("from", today.toString()), lanToken, null)
                .andExpect(jsonPath("$.data[?(@.person.id == '%s')].freePercent".formatted(an),
                        contains(40)));
        send(get("/api/projects/" + crm + "/allocation-availability").param("employeeId", an.toString()), dungToken,
                null).andExpect(status().isForbidden());
    }

    @Test
    void scheduleOfAPersonIsForThemTheirManagersAndHr() throws Exception {
        member(crm, an, 30, today.minusDays(3), null);
        propose(chiToken, hrm, 20, today.plusDays(5), null, an).andExpect(status().isCreated());

        for (String token : List.of(anToken, binhToken, chiToken, thanhToken, hrToken, adminToken)) {
            schedule(token, an).andExpect(status().isOk());
        }
        schedule(anToken, an)
                .andExpect(jsonPath("$.data.items[*].status", containsInAnyOrder("APPROVED", "APPROVED")))
                .andExpect(jsonPath("$.data.items[*].projectCode", containsInAnyOrder("CRM", "HRM")));
        schedule(dungToken, an).andExpect(status().isForbidden());
        schedule(lanToken, an).andExpect(status().isForbidden());
    }

    @Test
    void aPendingRequestInTheScheduleLinksToItsApproval() throws Exception {
        String approval = read(propose(lanToken, crm, 40, today.plusDays(7), null, an)
                .andExpect(status().isCreated()), "$.data[0].approvalRequestId");

        schedule(anToken, an)
                .andExpect(jsonPath("$.data.items[0].status").value("PENDING"))
                .andExpect(jsonPath("$.data.items[0].approvalRequestId").value(approval))
                .andExpect(jsonPath("$.data.items[0].requestId").isNotEmpty());
    }

    @Test
    void officeHrSeesSchedulesOfTheirOwnOfficeOnly() throws Exception {
        UUID hcm = org.office("ALHCM");
        UUID khoa = org.employee("Khoa", hcm, sales, null);

        // HR văn phòng Hà Nội: phạm vi allocation:read là văn phòng mình
        schedule(hrToken, an).andExpect(status().isOk());
        schedule(hrToken, khoa).andExpect(status().isForbidden());
        // Trưởng phòng Minh vẫn xem được người phòng mình ở văn phòng khác (theo sơ đồ, không theo văn phòng)
        schedule(minhToken, khoa).andExpect(status().isOk());
        schedule(companyHrToken(), khoa).andExpect(status().isOk());
        schedule(adminToken, khoa).andExpect(status().isOk());
    }

    @Test
    void officeHrSeesProjectPercentOfTheirOwnOfficeOnly() throws Exception {
        UUID hcm = org.office("ALHCM");
        UUID khoa = org.employee("Khoa", hcm, sales, null);
        member(crm, an, 40, today.minusDays(5), null);
        member(crm, khoa, 60, today.minusDays(5), null);

        // HR văn phòng Hà Nội: % của An (Hà Nội), không có % của Khoa (HCM); không mở màn năng lực của cả đội
        send(get("/api/projects/" + crm + "/members"), hrToken, null)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[?(@.employee.id == '%s')].allocationPercent".formatted(an), contains(40)))
                .andExpect(jsonPath("$.data[?(@.employee.id == '%s')].allocationPercent".formatted(khoa),
                        contains(nullValue())));
        send(get("/api/projects/" + crm + "/capacity"), hrToken, null).andExpect(status().isForbidden());
        // Trưởng team Binh thấy % của An (cấp dưới), không thấy của Khoa
        send(get("/api/projects/" + crm + "/members"), binhToken, null)
                .andExpect(jsonPath("$.data[?(@.employee.id == '%s')].allocationPercent".formatted(an), contains(40)))
                .andExpect(jsonPath("$.data[?(@.employee.id == '%s')].allocationPercent".formatted(khoa),
                        contains(nullValue())));
        // HR toàn công ty thấy mọi người
        String companyHr = companyHrToken();
        send(get("/api/projects/" + crm + "/members"), companyHr, null)
                .andExpect(jsonPath("$.data[?(@.employee.id == '%s')].allocationPercent".formatted(khoa), contains(60)));
        send(get("/api/projects/" + crm + "/capacity"), companyHr, null).andExpect(status().isOk());
    }

    @Test
    void theQueryServiceCountsAnOpenPmRowOnlyUntilTheProjectEnds() throws Exception {
        UUID ending = project("END", ptpm, binh, 40, today.plusDays(30));
        member(crm, binh, 20, today.minusDays(5), null);

        assertThat(allocationQueryService.allocationsOf(binh, today, today.plusDays(60)))
                .filteredOn(view -> view.projectId().equals(ending))
                .extracting(AllocationView::toDate).containsExactly(today.plusDays(30));
        assertThat(allocationQueryService.allocatedPercentOn(binh, today.plusDays(10))).isEqualTo(60);
        assertThat(allocationQueryService.allocatedPercentOn(binh, today.plusDays(40))).isEqualTo(20);
        // Đọc theo lô cho kết quả như từng người
        assertThat(allocationQueryService.allocationsOf(List.of(binh, an), today, today.plusDays(60)))
                .containsExactlyInAnyOrderElementsOf(allocationQueryService.allocationsOf(binh, today,
                        today.plusDays(60)));
    }

    // ===== Ô chọn người của trang lịch =====

    @Test
    void anEmployeeWithoutSubordinatesPicksNobody() throws Exception {
        people(anToken, null)
                .andExpect(jsonPath("$.data.reach").value("SELF"))
                .andExpect(jsonPath("$.data.people", hasSize(0)));
    }

    @Test
    void aTeamLeadPicksFromTheirTeamOnly() throws Exception {
        people(binhToken, null)
                .andExpect(jsonPath("$.data.reach").value("SCOPED"))
                .andExpect(jsonPath("$.data.people[*].id", contains(an.toString())))
                .andExpect(jsonPath("$.data.people[0].department.code").value("ALDEV"));
        people(binhToken, "Dung").andExpect(jsonPath("$.data.people", hasSize(0)));
    }

    @Test
    void aDepartmentHeadPicksFromTheWholeDepartmentAndCanFilter() throws Exception {
        people(chiToken, null)
                .andExpect(jsonPath("$.data.reach").value("SCOPED"))
                .andExpect(jsonPath("$.data.people[*].fullName", contains("An", "Binh")));
        people(chiToken, "bin").andExpect(jsonPath("$.data.people[*].fullName", contains("Binh")));
    }

    @Test
    void officeHrPicksFromTheirOfficeAndCompanyWideReadersSearch() throws Exception {
        UUID hcm = org.office("ALHCM");
        org.employee("Khoa", hcm, sales, null);

        people(hrToken, null)
                .andExpect(jsonPath("$.data.reach").value("SCOPED"))
                .andExpect(jsonPath("$.data.people[*].fullName", hasItem("An")))
                .andExpect(jsonPath("$.data.people[*].fullName", not(hasItem("Khoa"))))
                .andExpect(jsonPath("$.data.people[*].fullName", not(hasItem("Ha"))));
        for (String token : List.of(companyHrToken(), adminToken, thanhToken)) {
            people(token, "K").andExpect(jsonPath("$.data.reach").value("ALL"))
                    .andExpect(jsonPath("$.data.people", hasSize(0)));
            people(token, "Khoa").andExpect(jsonPath("$.data.people[*].fullName", hasItem("Khoa")));
        }
    }

    // ===== Hỗ trợ =====

    private UUID project(String code, UUID departmentId, UUID pm, int percent, LocalDate end) throws Exception {
        String body = send(post("/api/projects"), adminToken, projectJson(code, departmentId, pm, percent, end))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return UUID.fromString(JsonPath.read(body, "$.data.id"));
    }

    private String projectJson(String code, UUID departmentId, UUID pm, int percent, LocalDate end) {
        return """
                {"code": "%s", "name": "Project %s", "type": "INTERNAL", "billable": false,
                 "ownerDepartmentId": "%s", "officeId": "%s", "pmEmployeeId": "%s", "pmAllocationPercent": %d,
                 "startDate": "%s", "endDate": %s}
                """.formatted(code, code, departmentId, hn, pm, percent, today.minusDays(60),
                end == null ? "null" : "\"" + end + "\"");
    }

    private ResultActions propose(String token, UUID projectId, int percent, LocalDate from, LocalDate to,
                                  UUID... employees) throws Exception {
        String ids = Arrays.stream(employees).map(id -> "\"" + id + "\"").collect(Collectors.joining(", "));
        return send(post("/api/projects/" + projectId + "/allocation-requests"), token, """
                {"employeeIds": [%s], "percent": %d, "fromDate": "%s", "toDate": %s, "note": "Cần người"}
                """.formatted(ids, percent, from, to == null ? "null" : "\"" + to + "\""));
    }

    private ResultActions requests(String token, UUID projectId) throws Exception {
        return send(get("/api/projects/" + projectId + "/allocation-requests"), token, null);
    }

    private ResultActions requests(String token, UUID projectId, String status) throws Exception {
        return send(get("/api/projects/" + projectId + "/allocation-requests").param("status", status), token, null);
    }

    private ResultActions schedule(String token, UUID employeeId) throws Exception {
        return send(get("/api/allocations").param("employeeId", employeeId.toString()), token, null);
    }

    private ResultActions people(String token, String keyword) throws Exception {
        MockHttpServletRequestBuilder request = get("/api/allocations/people");
        if (keyword != null) {
            request.param("keyword", keyword);
        }
        return send(request, token, null).andExpect(status().isOk());
    }

    /** HR trụ sở: mang cả HR và HR_COMPANY (phạm vi toàn công ty), không gắn hồ sơ. */
    private String companyHrToken() {
        User user = users.create("company.hr@alloc.test", UserStatus.ACTIVE, RoleCodes.HR);
        user.addRole(roleRepository.findByCode("HR_COMPANY").orElseThrow());
        return tokens.bearer(userRepository.saveAndFlush(user));
    }

    private ResultActions detail(String token, String approvalId) throws Exception {
        return send(get("/api/approvals/" + approvalId), token, null).andExpect(status().isOk());
    }

    private ResultActions approve(String token, String approvalId) throws Exception {
        return send(post("/api/approvals/" + approvalId + "/approve"), token, "{}");
    }

    private ResultActions reject(String token, String approvalId) throws Exception {
        return send(post("/api/approvals/" + approvalId + "/reject"), token, "{\"comment\": \"Đang thiếu người\"}");
    }

    /** Phân bổ ghi thẳng, như dữ liệu có sẵn trước khi có luồng đề xuất. */
    private void member(UUID projectId, UUID employeeId, int percent, LocalDate from, LocalDate to) {
        ProjectMember row = new ProjectMember();
        row.setProjectId(projectId);
        row.setEmployeeId(employeeId);
        row.setRole(ProjectRole.MEMBER);
        row.setAllocationPercent(percent);
        row.setFromDate(from);
        row.setToDate(to);
        memberRepository.saveAndFlush(row);
    }

    private List<ProjectMember> rows(UUID projectId, UUID employeeId) {
        entityManager.flush();
        return memberRepository.findAllByProjectId(projectId).stream()
                .filter(row -> row.getEmployeeId().equals(employeeId))
                .sorted(Comparator.comparing(ProjectMember::getFromDate))
                .toList();
    }

    private UUID teamOf(UUID employeeId) {
        return employeeRepository.findById(employeeId).orElseThrow().getTeamId();
    }

    private Integer count(String sql) {
        entityManager.flush();
        return jdbcTemplate.queryForObject(sql, Integer.class);
    }

    private static String read(ResultActions result, String path) throws Exception {
        return JsonPath.read(result.andReturn().getResponse().getContentAsString(), path);
    }

    private String token(String email, String role, UUID employeeId) {
        var user = users.create(email, UserStatus.ACTIVE, role);
        return tokens.bearer(employeeFactory.link(user, employeeRepository.findById(employeeId).orElseThrow()));
    }

    private ResultActions send(MockHttpServletRequestBuilder request, String token, String json) throws Exception {
        request.header(HttpHeaders.AUTHORIZATION, token);
        if (json != null) {
            request.contentType(MediaType.APPLICATION_JSON).content(json);
        }
        return mockMvc.perform(request);
    }
}
