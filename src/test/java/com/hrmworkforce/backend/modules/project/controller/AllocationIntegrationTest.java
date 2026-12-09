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
import static org.hamcrest.Matchers.startsWith;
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

        crm = project("CRM", sales, lan, null);
        hrm = project("HRM", ptpm, chi, null);
    }

    // ===== Ai duyệt =====

    @Test
    void pmProposesAndTheDepartmentHeadApproves() throws Exception {
        LocalDate from = today.plusDays(7);
        ResultActions created = propose(lanToken, crm, from, null, an)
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
            assertThat(row.getAllocationPercent()).isNull(); // không còn % (workload bước 3)
            assertThat(row.getFromDate()).isEqualTo(from);
            assertThat(row.getToDate()).isNull();
        });
        requests(lanToken, crm).andExpect(jsonPath("$.data[0].status").value("APPROVED"));
        assertThat(count("select count(*) from audit_logs where action = 'ALLOCATION_APPLIED' and target_label = 'CRM'"))
                .isEqualTo(1);
        assertThat(events.stream(AllocationChangedEvent.class)).singleElement()
                .satisfies(event -> assertThat(event.ended()).isFalse());
    }

    @Test
    void departmentHeadOffersOwnStaffAndThePmApproves() throws Exception {
        String approval = read(propose(chiToken, crm, today.plusDays(3), null, an).andExpect(status().isCreated()),
                "$.data[0].approvalRequestId");

        detail(chiToken, approval)
                .andExpect(jsonPath("$.data.steps[0].approvers[?(@.employeeId == '%s')].assignment".formatted(chi))
                        .value("REQUESTER_PRE_APPROVED"));
        approve(lanToken, approval).andExpect(jsonPath("$.data.status").value("APPROVED"));

        assertThat(rows(crm, an)).extracting(ProjectMember::getRole).containsExactly(ProjectRole.MEMBER);
    }

    @Test
    void pmWhoIsAlsoTheDepartmentHeadPassesStraightThrough() throws Exception {
        propose(chiToken, hrm, today, null, an)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data[0].status").value("APPROVED"));

        assertThat(rows(hrm, an)).extracting(ProjectMember::getRole).containsExactly(ProjectRole.MEMBER);
    }

    @Test
    void departmentHeadAllocatingHerselfNeedsTheDirectorAndThePm() throws Exception {
        String approval = read(propose(chiToken, crm, today.plusDays(1), null, chi)
                .andExpect(status().isCreated()), "$.data[0].approvalRequestId");

        // Không tự duyệt phía nhân sự: giám đốc Thành giữ ghế đó, Chi không được ghi đồng ý sẵn
        detail(chiToken, approval)
                .andExpect(jsonPath("$.data.steps[0].approvers[*].employeeId",
                        containsInAnyOrder(thanh.toString(), lan.toString())))
                .andExpect(jsonPath("$.data.steps[0].approvers[*].decision", containsInAnyOrder("PENDING", "PENDING")));
        approve(thanhToken, approval).andExpect(jsonPath("$.data.status").value("PENDING"));
        approve(lanToken, approval).andExpect(jsonPath("$.data.status").value("APPROVED"));

        assertThat(rows(crm, chi)).extracting(ProjectMember::getRole).containsExactly(ProjectRole.MEMBER);
    }

    @Test
    void rejectedAndWithdrawnRequestsChangeNothing() throws Exception {
        String rejected = read(propose(lanToken, crm, today.plusDays(1), null, an), "$.data[0].approvalRequestId");
        reject(chiToken, rejected).andExpect(jsonPath("$.data.status").value("REJECTED"));
        String withdrawn = read(propose(lanToken, crm, today.plusDays(1), null, an),
                "$.data[0].approvalRequestId");
        send(post("/api/approvals/" + withdrawn + "/withdraw"), lanToken, "{}")
                .andExpect(jsonPath("$.data.status").value("WITHDRAWN"));

        assertThat(rows(crm, an)).isEmpty();
        requests(lanToken, crm).andExpect(jsonPath("$.data[*].status", containsInAnyOrder("REJECTED", "WITHDRAWN")));
        requests(lanToken, crm, "PENDING").andExpect(jsonPath("$.data", hasSize(0)));
    }

    // ===== Không còn trần % (workload bước 3) =====

    @Test
    void thereIsNoPercentLimitAndTheApprovalShowsTheLoad() throws Exception {
        member(hrm, an, 60, today.minusDays(10), null);
        LocalDate monday = nextMonday();
        task(chiToken, hrm, an, 1200, monday, monday.plusDays(4));

        String approval = read(propose(lanToken, crm, today.plusDays(1), null, an)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data[0].percent").value(nullValue())), "$.data[0].approvalRequestId");
        // Người duyệt không còn số %: phần tóm tắt ghi tải của An lúc gửi
        detail(chiToken, approval)
                .andExpect(jsonPath("$.data.request.title", startsWith("Đưa An vào dự án CRM")))
                .andExpect(jsonPath("$.data.request.summary", containsString("Ghi chú: Cần người")))
                .andExpect(jsonPath("$.data.request.summary",
                        containsString("Tải của An lúc gửi đề xuất: tuần nặng nhất")));
        // Dự án thứ ba cũng không bị chặn: tải kiểm khi giao task, không kiểm khi vào dự án
        UUID third = project("ERP", sales, dung, null);
        propose(dungToken, third, today.plusDays(1), null, an).andExpect(status().isCreated());
    }

    @Test
    void anOldRequestWithAPercentIsStillApproved() throws Exception {
        String approval = read(propose(lanToken, crm, today.plusDays(1), null, an), "$.data[0].approvalRequestId");
        // Đơn gửi trước workload bước 3 có %; An đã "đủ 100%" ở HRM theo cách cũ
        entityManager.flush();
        jdbcTemplate.update("update allocation_requests set percent = 50 where employee_id = ?", an);
        entityManager.clear();
        member(hrm, an, 100, today, null);

        approve(chiToken, approval).andExpect(jsonPath("$.data.status").value("APPROVED"));
        assertThat(rows(crm, an)).extracting(ProjectMember::getAllocationPercent).containsExactly((Integer) null);
    }

    @Test
    void thePmTakesNoPercent() throws Exception {
        member(crm, dung, 100, today.minusDays(5), null);

        send(post("/api/projects"), adminToken, projectJson("PMX", ptpm, dung, null)).andExpect(status().isCreated());
        send(put("/api/projects/" + hrm + "/pm"), chiToken, "{\"employeeId\": \"%s\"}".formatted(dung))
                .andExpect(status().isOk());
        assertThat(rows(hrm, dung)).extracting(ProjectMember::getRole, ProjectMember::getAllocationPercent)
                .containsExactly(tuple(ProjectRole.PM, null));
        // Client cũ còn gửi %: bỏ qua, chọn lại đúng PM hiện tại thì không có gì đổi
        send(put("/api/projects/" + crm + "/pm"), minhToken, "{\"employeeId\": \"%s\", \"allocationPercent\": 70}"
                .formatted(lan)).andExpect(status().isOk());
    }

    // ===== Đổi theo giai đoạn, kết thúc sớm =====

    @Test
    void aRequestSetsThePeriodAndKeepsTheRest() throws Exception {
        member(crm, an, 50, today.minusDays(30), today.plusDays(15));

        // Gia hạn: một phần khoảng xin nằm ngoài thời gian đang tham gia
        String approval = read(propose(lanToken, crm, today.plusDays(10), today.plusDays(20), an),
                "$.data[0].approvalRequestId");
        approve(chiToken, approval).andExpect(jsonPath("$.data.status").value("APPROVED"));

        // Phần trước giữ dòng cũ (kể cả % cũ); khoảng mới là dòng không có %
        assertThat(rows(crm, an)).extracting(ProjectMember::getFromDate, ProjectMember::getToDate,
                ProjectMember::getAllocationPercent).containsExactly(
                tuple(today.minusDays(30), today.plusDays(9), 50),
                tuple(today.plusDays(10), today.plusDays(20), null));
        // Danh sách người tham gia hiện mọi giai đoạn chưa kết thúc
        send(get("/api/projects/" + crm + "/members"), lanToken, null)
                .andExpect(jsonPath("$.data[?(@.employee.id == '%s')]".formatted(an), hasSize(2)));
    }

    @Test
    void aProposalThatChangesNothingIsRefused() throws Exception {
        member(crm, an, 50, today.minusDays(30), null);

        propose(lanToken, crm, today.plusDays(1), null, an)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("ALLOCATION_ALREADY_MEMBER"));
        propose(lanToken, crm, today.plusDays(10), today.plusDays(20), an)
                .andExpect(jsonPath("$.code").value("ALLOCATION_ALREADY_MEMBER"));
        // Một người vướng thì cả lô không gửi
        propose(lanToken, crm, today, null, dung, an)
                .andExpect(jsonPath("$.code").value("ALLOCATION_ALREADY_MEMBER"));
        requests(lanToken, crm).andExpect(jsonPath("$.data", hasSize(0)));
    }

    @Test
    void consecutiveRowsCoverThePeriodTogether() throws Exception {
        member(crm, an, 50, today.minusDays(10), today.plusDays(9));
        member(crm, an, 50, today.plusDays(10), today.plusDays(30));

        propose(lanToken, crm, today.plusDays(5), today.plusDays(25), an)
                .andExpect(jsonPath("$.code").value("ALLOCATION_ALREADY_MEMBER"));
        // Vượt ngày cuối là gia hạn: nhận
        propose(lanToken, crm, today.plusDays(5), today.plusDays(31), an).andExpect(status().isCreated());
    }

    @Test
    void anObserverBecomesAMemberForThePeriod() throws Exception {
        send(post("/api/projects/" + crm + "/observers"), lanToken, "{\"employeeId\": \"%s\"}".formatted(dung))
                .andExpect(status().isCreated());

        String approval = read(propose(lanToken, crm, today.plusDays(5), null, dung),
                "$.data[0].approvalRequestId");
        approve(minhToken, approval).andExpect(jsonPath("$.data.status").value("APPROVED"));

        assertThat(rows(crm, dung)).extracting(ProjectMember::getRole, ProjectMember::getToDate)
                .containsExactly(tuple(ProjectRole.OBSERVER, today.plusDays(4)), tuple(ProjectRole.MEMBER, null));
    }

    @Test
    void endingEarlyNeedsNoApprovalAndDropsLaterRequests() throws Exception {
        member(crm, an, 50, today.minusDays(30), today.plusDays(20));
        // Gia hạn từ sau một khoảng nghỉ: đề xuất có thay đổi, được nhận
        String later = read(propose(lanToken, crm, today.plusDays(30), null, an),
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
        String approval = read(propose(chiToken, crm, today.plusDays(1), null, an),
                "$.data[0].approvalRequestId");

        send(put("/api/projects/" + crm + "/pm"), minhToken, "{\"employeeId\": \"%s\", \"allocationPercent\": 20}"
                .formatted(dung)).andExpect(status().isOk());

        detail(chiToken, approval).andExpect(jsonPath("$.data.request.status").value("WITHDRAWN"));
        requests(minhToken, crm).andExpect(jsonPath("$.data[0].status").value("WITHDRAWN"));
    }

    @Test
    void closingTheProjectWithdrawsPendingRequestsAndEndsLaterAllocations() throws Exception {
        member(crm, dung, 50, today.minusDays(5), today.plusDays(60));
        String approval = read(propose(lanToken, crm, today.plusDays(1), null, an),
                "$.data[0].approvalRequestId");

        send(post("/api/projects/" + crm + "/close"), minhToken, null).andExpect(status().isOk());

        detail(lanToken, approval).andExpect(jsonPath("$.data.request.status").value("WITHDRAWN"));
        assertThat(rows(crm, dung)).extracting(ProjectMember::getToDate).containsExactly(today);
    }

    @Test
    void leavingTheCompanyWithdrawsRequestsAboutThePerson() throws Exception {
        String approval = read(propose(lanToken, crm, today.plusDays(1), null, an),
                "$.data[0].approvalRequestId");

        org.status(an, EmployeeStatus.TERMINATED);
        publisher.publishEvent(new EmployeeStatusChangedEvent(an, EmployeeStatus.ACTIVE, EmployeeStatus.TERMINATED));

        detail(lanToken, approval).andExpect(jsonPath("$.data.request.status").value("WITHDRAWN"));
    }

    // ===== Kiểm tra đầu vào, quyền =====

    @Test
    void onlyProjectManagersAndTheHeadOfThePersonCanPropose() throws Exception {
        propose(anToken, crm, today, null, an).andExpect(status().isForbidden());
        propose(binhToken, crm, today, null, an).andExpect(status().isForbidden());
        propose(hrToken, crm, today, null, an).andExpect(status().isForbidden());
        propose(minhToken, hrm, today, null, an).andExpect(status().isForbidden());
        propose(minhToken, hrm, today, null, dung).andExpect(status().isCreated());
        propose(adminToken, crm, today, null, an).andExpect(status().isCreated());

        requests(dungToken, crm).andExpect(status().isForbidden());
        // Đơn phân bổ hiện % của cả đội: chỉ người xem được mọi người (HR toàn công ty), HR văn phòng thì không
        requests(hrToken, crm).andExpect(status().isForbidden());
        requests(companyHrToken(), crm).andExpect(status().isOk());
    }

    @Test
    void invalidRequestsAreRejected() throws Exception {
        UUID ending = project("FIX", sales, lan, today.plusDays(60));

        propose(lanToken, crm, today.minusDays(1), null, an)
                .andExpect(jsonPath("$.code").value("ALLOCATION_DATES_INVALID"));
        propose(lanToken, ending, today, null, an)
                .andExpect(jsonPath("$.code").value("ALLOCATION_DATES_INVALID"));
        propose(lanToken, ending, today, today.plusDays(61), an)
                .andExpect(jsonPath("$.code").value("ALLOCATION_DATES_INVALID"));
        propose(lanToken, crm, today, null, lan)
                .andExpect(jsonPath("$.code").value("ALLOCATION_EMPLOYEE_IS_PM"));
        send(post("/api/projects/" + crm + "/allocation-requests"), lanToken,
                "{\"employeeIds\": [], \"percent\": 20, \"fromDate\": \"%s\"}".formatted(today))
                .andExpect(status().isBadRequest());

        propose(lanToken, ending, today, today.plusDays(60), an).andExpect(status().isCreated());
        propose(lanToken, ending, today.plusDays(30), today.plusDays(40), an)
                .andExpect(jsonPath("$.code").value("ALLOCATION_REQUEST_PENDING"));

        org.status(dung, EmployeeStatus.ON_LEAVE);
        propose(lanToken, crm, today, null, dung)
                .andExpect(jsonPath("$.code").value("PROJECT_EMPLOYEE_NOT_ACTIVE"));
    }

    @Test
    void aWholeBatchFailsWhenOnePersonIsInvalid() throws Exception {
        propose(lanToken, crm, today, null, dung, lan)
                .andExpect(jsonPath("$.code").value("ALLOCATION_EMPLOYEE_IS_PM"));
        requests(lanToken, crm).andExpect(jsonPath("$.data", hasSize(0)));
        propose(lanToken, crm, today, null, dung, an)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data", hasSize(2)));
    }

    // ===== Còn trống, lịch phân bổ =====

    @Test
    void availabilityAndCandidatesShowTheLoadFromTasks() throws Exception {
        member(hrm, an, 60, today.minusDays(10), null);
        LocalDate monday = nextMonday();
        // 96 giờ trong hai tuần: 48 giờ/tuần trên 40, vượt 100%
        task(chiToken, hrm, an, 96 * 60, monday, monday.plusDays(11));

        send(get("/api/projects/" + crm + "/allocation-availability")
                .param("employeeId", an.toString()).param("from", monday.toString())
                .param("to", monday.plusDays(13).toString()), lanToken, null)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.load.zone").value(not("GREEN")))
                .andExpect(jsonPath("$.data.load.peakWeek.loadMinutes").value(48 * 60))
                .andExpect(jsonPath("$.data.load.weeks", hasSize(2)));
        send(get("/api/projects/" + crm + "/member-candidates").param("sourceTeamId", teamOf(an).toString())
                .param("from", monday.toString()).param("to", monday.plusDays(13).toString()), lanToken, null)
                .andExpect(jsonPath("$.data[?(@.person.id == '%s')].load.peakWeek.loadMinutes".formatted(an),
                        contains(48 * 60)))
                .andExpect(jsonPath("$.data[?(@.person.id == '%s')].load.weeks[*]".formatted(an), hasSize(0)));
        send(get("/api/projects/" + crm + "/allocation-availability").param("employeeId", an.toString()), dungToken,
                null).andExpect(status().isForbidden());
    }

    @Test
    void scheduleOfAPersonIsForThemTheirManagersAndHr() throws Exception {
        member(crm, an, 30, today.minusDays(3), null);
        propose(chiToken, hrm, today.plusDays(5), null, an).andExpect(status().isCreated());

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
        String approval = read(propose(lanToken, crm, today.plusDays(7), null, an)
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
    void officeHrSeesProjectLoadOfTheirOwnOfficeOnly() throws Exception {
        UUID hcm = org.office("ALHCM");
        UUID khoa = org.employee("Khoa", hcm, sales, null);
        member(crm, an, 40, today.minusDays(5), null);
        member(crm, khoa, 60, today.minusDays(5), null);
        LocalDate monday = nextMonday();
        // 16 giờ ở CRM trong 4 tuần tới: trung bình 4 giờ/tuần
        task(lanToken, crm, an, 960, monday, monday.plusDays(4));

        // HR văn phòng Hà Nội: tải của An (Hà Nội), không có của Khoa (HCM); không mở màn năng lực của cả đội
        send(get("/api/projects/" + crm + "/members"), hrToken, null)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[?(@.employee.id == '%s')].projectMinutesPerWeek".formatted(an),
                        contains(240)))
                .andExpect(jsonPath("$.data[?(@.employee.id == '%s')].zone".formatted(an), contains("GREEN")))
                .andExpect(jsonPath("$.data[?(@.employee.id == '%s')].projectMinutesPerWeek".formatted(khoa),
                        contains(nullValue())));
        send(get("/api/projects/" + crm + "/capacity"), hrToken, null).andExpect(status().isForbidden());
        // Trưởng team Binh thấy tải của An (cấp dưới), không thấy của Khoa
        send(get("/api/projects/" + crm + "/members"), binhToken, null)
                .andExpect(jsonPath("$.data[?(@.employee.id == '%s')].projectMinutesPerWeek".formatted(an),
                        contains(240)))
                .andExpect(jsonPath("$.data[?(@.employee.id == '%s')].projectMinutesPerWeek".formatted(khoa),
                        contains(nullValue())));
        // HR toàn công ty thấy mọi người
        String companyHr = companyHrToken();
        send(get("/api/projects/" + crm + "/members"), companyHr, null)
                .andExpect(jsonPath("$.data[?(@.employee.id == '%s')].projectMinutesPerWeek".formatted(khoa),
                        contains(0)));
        send(get("/api/projects/" + crm + "/capacity"), companyHr, null).andExpect(status().isOk());
    }

    @Test
    void theQueryServiceComputesPercentFromTasksAndStopsAtTheProjectEnd() throws Exception {
        UUID ending = project("END", ptpm, binh, today.plusDays(30));
        member(crm, binh, 20, today.minusDays(5), null);
        LocalDate monday = nextMonday();
        task(binhToken, ending, binh, 2400, monday, monday.plusDays(4));

        List<AllocationView> views = allocationQueryService.allocationsOf(binh, today, today.plusDays(60));
        // Dòng PM không có ngày kết thúc chỉ tới ngày kết thúc dự kiến của dự án
        assertThat(views).filteredOn(view -> view.projectId().equals(ending))
                .extracting(AllocationView::toDate)
                .contains(today.plusDays(30))
                .allMatch(day -> !day.isAfter(today.plusDays(30)));
        // % tính ra: 40 giờ ở END trong tuần đó (100%), CRM không có việc (0%) nhưng vẫn có dòng
        assertThat(allocationQueryService.allocatedPercentOn(binh, monday.plusDays(2))).isEqualTo(100);
        assertThat(views).filteredOn(view -> view.projectId().equals(crm)).isNotEmpty()
                .allMatch(view -> view.percent() == 0);
        assertThat(allocationQueryService.allocatedPercentOn(binh, today.plusDays(45))).isZero();
        // Đọc theo lô cho kết quả như từng người
        assertThat(allocationQueryService.allocationsOf(List.of(binh, an), today, today.plusDays(60)))
                .filteredOn(view -> view.employeeId().equals(binh))
                .containsExactlyInAnyOrderElementsOf(views);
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

    private UUID project(String code, UUID departmentId, UUID pm, LocalDate end) throws Exception {
        String body = send(post("/api/projects"), adminToken, projectJson(code, departmentId, pm, end))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return UUID.fromString(JsonPath.read(body, "$.data.id"));
    }

    /** Không có % của PM (workload bước 3). */
    private String projectJson(String code, UUID departmentId, UUID pm, LocalDate end) {
        return """
                {"code": "%s", "name": "Project %s", "type": "INTERNAL", "billable": false,
                 "ownerDepartmentId": "%s", "officeId": "%s", "pmEmployeeId": "%s",
                 "startDate": "%s", "endDate": %s}
                """.formatted(code, code, departmentId, hn, pm, today.minusDays(60),
                end == null ? "null" : "\"" + end + "\"");
    }

    /** Đưa người vào dự án: không có % (workload bước 3). */
    private ResultActions propose(String token, UUID projectId, LocalDate from, LocalDate to,
                                  UUID... employees) throws Exception {
        String ids = Arrays.stream(employees).map(id -> "\"" + id + "\"").collect(Collectors.joining(", "));
        return send(post("/api/projects/" + projectId + "/allocation-requests"), token, """
                {"employeeIds": [%s], "fromDate": "%s", "toDate": %s, "note": "Cần người"}
                """.formatted(ids, from, to == null ? "null" : "\"" + to + "\""));
    }

    /** Việc giao cho {@code assignee}, tạo bằng API như PM làm. */
    private void task(String token, UUID projectId, UUID assignee, int minutes, LocalDate start, LocalDate due)
            throws Exception {
        send(post("/api/projects/" + projectId + "/tasks"), token, """
                {"title": "Việc", "assigneeId": "%s", "estimateMinutes": %d, "startDate": "%s", "dueDate": "%s"}
                """.formatted(assignee, minutes, start, due)).andExpect(status().isCreated());
    }

    /** Thứ Hai của tuần sau: hai tuần làm việc đủ, không phụ thuộc hôm chạy test. */
    private LocalDate nextMonday() {
        return today.with(java.time.temporal.TemporalAdjusters.next(java.time.DayOfWeek.MONDAY));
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
