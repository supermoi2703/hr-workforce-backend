package com.hrmworkforce.backend.modules.dashboard;

import com.hrmworkforce.backend.modules.calendar.service.OfficeCalendarService;
import com.hrmworkforce.backend.modules.employee.entity.Employee;
import com.hrmworkforce.backend.modules.employee.enums.EmployeeStatus;
import com.hrmworkforce.backend.modules.employee.repository.EmployeeRepository;
import com.hrmworkforce.backend.modules.employee.service.EmployeeAvatarService;
import com.hrmworkforce.backend.modules.organization.OrgTestData;
import com.hrmworkforce.backend.modules.organization.constant.OrgConstants;
import com.hrmworkforce.backend.modules.project.entity.ProjectMember;
import com.hrmworkforce.backend.modules.project.service.CapacityCalculator;
import com.hrmworkforce.backend.modules.project.enums.ProjectRole;
import com.hrmworkforce.backend.modules.project.repository.ProjectMemberRepository;
import com.hrmworkforce.backend.modules.user.constant.RoleCodes;
import com.hrmworkforce.backend.modules.user.enums.UserStatus;
import com.hrmworkforce.backend.support.AbstractIntegrationTest;
import com.hrmworkforce.backend.support.TestEmployeeFactory;
import com.hrmworkforce.backend.support.TestTokens;
import com.hrmworkforce.backend.support.TestUserFactory;
import com.jayway.jsonpath.JsonPath;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;

import java.io.ByteArrayInputStream;
import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.notNullValue;
import static org.hamcrest.Matchers.nullValue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.asyncDispatch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Dashboard 3.6, README module dashboard.
 * <p>
 * Công ty mẫu: văn phòng Hà Nội có phòng PTPM (trưởng phòng Chi, team Backend: trưởng team Bình, An) và phòng Kinh doanh
 * (trưởng phòng Minh, Lan). Khoa ở văn phòng HCM, phòng Kinh doanh. Hà là HR văn phòng Hà Nội. Dự án CRM (tính phí, PM
 * Lan), HRM (không tính phí, PM Chi). Tải tính từ task (workload bước 3), 4 tuần từ thứ Hai tới: An 32 giờ/tuần ở CRM và
 * 20 giờ/tuần ở HRM (52/40 = 130%: đỏ), Chi 12 giờ/tuần ở HRM (30%). Bình và Khoa chưa có việc.
 */
@Transactional
class DashboardIntegrationTest extends AbstractIntegrationTest {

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
    private Clock clock;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private OfficeCalendarService calendarService;
    @Autowired
    private EntityManager entityManager;
    /** Link ảnh hồ sơ: giả lập (mặc định không ai có ảnh), không cần kho file. */
    @MockitoBean
    private EmployeeAvatarService avatars;

    /** Số tuần của kịch bản tải. */
    private static final int PLAN_WEEKS = 4;

    private LocalDate today;
    /** Thứ Hai tuần sau: việc mẫu bắt đầu từ đây, đủ tuần làm việc bất kể hôm chạy test. */
    private LocalDate monday;
    private UUID hn;
    private UUID an;
    private UUID binh;
    private UUID chi;
    private UUID khoa;
    private UUID minh;
    private UUID tuan;
    private UUID dev;
    private UUID backend;
    private UUID crm;

    private String anToken;
    private String binhToken;
    private String chiToken;
    private String hrToken;
    private String companyHrToken;
    private String adminToken;

    @BeforeEach
    void setUp() throws Exception {
        today = LocalDate.now(clock.withZone(OrgConstants.BUSINESS_ZONE));
        hn = org.office("DBHN");
        UUID hcm = org.office("DBHCM");
        dev = org.department("DBDEV", false);
        UUID sales = org.department("DBSALE", false);
        backend = org.team("DBBACK", dev);
        chi = org.employee("Chi", hn, dev, null);
        binh = org.employee("Binh", hn, dev, backend);
        an = org.employee("An", hn, dev, backend);
        minh = org.employee("Minh", hn, sales, null);
        UUID lan = org.employee("Lan", hn, sales, null);
        UUID ha = org.employee("Ha", hn, sales, null);
        khoa = org.employee("Khoa", hcm, sales, null);
        tuan = org.employee("Tuan", hn, sales, null);
        terminate(tuan, today.minusDays(3));
        org.head(dev, chi);
        org.head(sales, minh);
        org.lead(backend, binh);

        anToken = token("an@dash.test", RoleCodes.EMPLOYEE, an);
        binhToken = token("binh@dash.test", RoleCodes.MANAGER, binh);
        chiToken = token("chi@dash.test", RoleCodes.MANAGER, chi);
        hrToken = token("ha@dash.test", RoleCodes.HR, ha);
        companyHrToken = tokens.bearer(users.createCompanyHr("company.hr@dash.test"));
        adminToken = tokens.bearer(users.create("admin@dash.test", UserStatus.ACTIVE, RoleCodes.ADMIN));

        crm = project("DBCRM", sales, lan, true);
        UUID hrm = project("DBHRM", dev, chi, false);
        member(crm, an);
        member(hrm, an);
        monday = CapacityCalculator.mondayOf(today).plusWeeks(1);
        LocalDate lastFriday = monday.plusWeeks(PLAN_WEEKS - 1).plusDays(4);
        task(crm, an, 32 * PLAN_WEEKS, monday, lastFriday);
        task(hrm, an, 20 * PLAN_WEEKS, monday, lastFriday);
        task(hrm, chi, 12 * PLAN_WEEKS, monday, lastFriday);
    }

    // ===== Khối hiện theo quyền =====

    @Test
    void blocksFollowTheOrgChartAndDataScope() throws Exception {
        blocks(anToken).andExpect(jsonPath("$.data.blocks", contains("ME")));
        blocks(binhToken).andExpect(jsonPath("$.data.blocks", contains("ME", "TEAM", "RESOURCES")));
        blocks(hrToken).andExpect(jsonPath("$.data.blocks", contains("ME", "HR", "RESOURCES")));
        blocks(companyHrToken).andExpect(jsonPath("$.data.blocks", contains("ME", "HR", "RESOURCES")));
        blocks(adminToken).andExpect(jsonPath("$.data.blocks", hasItem("RESOURCES")));

        send(get("/api/dashboard/team"), anToken).andExpect(status().isForbidden());
        send(get("/api/dashboard/hr"), anToken).andExpect(status().isForbidden());
        send(get("/api/dashboard/hr"), binhToken).andExpect(status().isForbidden());
        send(get("/api/dashboard/resources"), anToken).andExpect(status().isForbidden());
        send(get("/api/dashboard/resources/export"), anToken).andExpect(status().isForbidden());
    }

    // ===== Nguồn lực =====

    @Test
    void officeHrSeesResourcesOfTheirOfficeOnly() throws Exception {
        resources(hrToken)
                .andExpect(jsonPath("$.data.summary.people").value(6))
                .andExpect(jsonPath("$.data.bench[*].person.fullName", hasItem("Binh")))
                .andExpect(jsonPath("$.data.bench[*].person.fullName", not(hasItem("Khoa"))))
                .andExpect(jsonPath("$.data.summary.actualPercent").value(0));
        resources(companyHrToken).andExpect(jsonPath("$.data.bench[*].person.fullName", hasItem("Khoa")));
        // Trưởng team thấy mình và cấp dưới
        resources(binhToken)
                .andExpect(jsonPath("$.data.summary.people").value(2))
                .andExpect(jsonPath("$.data.bench[*].person.fullName", contains("Binh")));
    }

    @Test
    void loadZonesBillableAndChartsAreComputedFromTasks() throws Exception {
        String from = monday.toString();
        String to = monday.plusWeeks(PLAN_WEEKS).minusDays(1).toString();
        resources(chiToken, "from", from, "to", to)
                .andExpect(jsonPath("$.data.limitPercent").value(100))
                .andExpect(jsonPath("$.data.overloaded[0].person.id").value(an.toString()))
                .andExpect(jsonPath("$.data.overloaded[0].maxDailyPercent").value(130))
                .andExpect(jsonPath("$.data.overloaded[0].firstOverDay").value(from))
                // 12 giờ vượt mỗi tuần; đủ 4 tuần trong một tháng thì thêm lý do tháng vượt 40 giờ
                .andExpect(jsonPath("$.data.overloaded[0].reasons", hasItem("WEEK_OVER_CAPACITY")))
                .andExpect(jsonPath("$.data.overloaded[0].overWeeks", hasSize(PLAN_WEEKS)))
                .andExpect(jsonPath("$.data.weeks", hasSize(PLAN_WEEKS)))
                .andExpect(jsonPath("$.data.trend", hasSize(PLAN_WEEKS)))
                .andExpect(jsonPath("$.data.departments[0].weeks", hasSize(PLAN_WEEKS)))
                .andExpect(jsonPath("$.data.distribution[*].key",
                        contains("0", "1-50", "51-80", "81-100", "over-100")));

        // Phòng PTPM: Chi 30 (HRM), Bình 0, An 130 (80 tính phí) → kế hoạch 53, tính phí 27
        resources(chiToken, "from", from, "to", to, "departmentId", departmentOf(an).toString())
                .andExpect(jsonPath("$.data.summary.people").value(3))
                .andExpect(jsonPath("$.data.summary.plannedPercent").value(53))
                .andExpect(jsonPath("$.data.summary.billablePercent").value(27))
                .andExpect(jsonPath("$.data.summary.benchCount").value(1))
                .andExpect(jsonPath("$.data.summary.overloadedCount").value(1))
                .andExpect(jsonPath("$.data.summary.needsAgreementCount").value(0))
                // Top dự án theo FTE: CRM (An 0,8) rồi HRM (An 0,5 + Chi 0,3)
                .andExpect(jsonPath("$.data.projects[*].code", contains("DBCRM", "DBHRM")))
                .andExpect(jsonPath("$.data.projects[0].billable").value(true))
                .andExpect(jsonPath("$.data.projects[1].people").value(2));
    }

    @Test
    void photoLinksAreSignedOnlyForPeopleListedOnTheBlock() throws Exception {
        when(avatars.urlsOf(any())).thenAnswer(call -> {
            Collection<UUID> ids = call.getArgument(0);
            return ids.contains(an) ? Map.of(an, "https://files.test/an.jpg") : Map.of();
        });
        String from = monday.toString();
        String to = monday.plusWeeks(PLAN_WEEKS).minusDays(1).toString();
        clearInvocations(avatars); // setUp tạo dự án qua API: response đó có ảnh PM

        // Phòng PTPM: An quá tải, Bình chưa có việc, Chi không nằm trong danh sách nào
        resources(chiToken, "from", from, "to", to, "departmentId", departmentOf(an).toString())
                .andExpect(jsonPath("$.data.overloaded[0].person.avatarUrl").value("https://files.test/an.jpg"))
                .andExpect(jsonPath("$.data.bench[0].person.id").value(binh.toString()))
                .andExpect(jsonPath("$.data.bench[0].person.avatarUrl").value(nullValue()));
        @SuppressWarnings("unchecked")
        ArgumentCaptor<Collection<UUID>> asked = ArgumentCaptor.forClass(Collection.class);
        verify(avatars, atLeastOnce()).urlsOf(asked.capture());
        assertThat(asked.getAllValues().stream().flatMap(Collection::stream).distinct())
                .as("chỉ ký cho người có tên trong danh sách trả về")
                .contains(an, binh).doesNotContain(chi);

        send(get("/api/dashboard/team"), binhToken)
                .andExpect(jsonPath("$.data.members[0].person.avatarUrl").value("https://files.test/an.jpg"));
    }

    @Test
    void yellowNeedsAgreementAndIsNotCountedAsOverloaded() throws Exception {
        // An bớt việc HRM còn 10 giờ/tuần: 42/40 = 105%, vàng (cần thỏa thuận), không tính quá tải
        entityManager.flush();
        jdbc.update("update work_items set estimate_minutes = ?, remaining_minutes = ? where assignee_employee_id = ?"
                + " and project_id <> ?", 10 * PLAN_WEEKS * 60, 10 * PLAN_WEEKS * 60, an, crm);
        entityManager.clear();
        resources(chiToken, "from", monday.toString(), "to", monday.plusWeeks(PLAN_WEEKS).minusDays(1).toString(),
                "departmentId", departmentOf(an).toString())
                .andExpect(jsonPath("$.data.summary.overloadedCount").value(0))
                .andExpect(jsonPath("$.data.summary.needsAgreementCount").value(1))
                .andExpect(jsonPath("$.data.overloaded", hasSize(0)));
    }

    @Test
    void anInvalidRangeIsRejected() throws Exception {
        resources(hrToken, "from", today.toString(), "to", today.minusDays(1).toString())
                .andExpect(status().isBadRequest());
        resources(hrToken, "from", today.toString(), "to", today.plusDays(400).toString())
                .andExpect(status().isBadRequest());
    }

    @Test
    void theExcelFileHasOneRowPerPersonInScope() throws Exception {
        MvcResult started = send(get("/api/dashboard/resources/export"), hrToken)
                .andExpect(request().asyncStarted()).andReturn();
        MvcResult result = mockMvc.perform(asyncDispatch(started))
                .andExpect(status().isOk())
                .andExpect(content().contentType(
                        "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"))
                .andReturn();
        assertThat(result.getResponse().getHeader(HttpHeaders.CONTENT_DISPOSITION)).contains("nguon-luc-");

        try (XSSFWorkbook workbook = new XSSFWorkbook(
                new ByteArrayInputStream(result.getResponse().getContentAsByteArray()))) {
            Sheet sheet = workbook.getSheetAt(0);
            assertThat(sheet.getRow(0).getCell(1).getStringCellValue()).isEqualTo("Họ tên");
            List<String> names = new ArrayList<>();
            for (Row row : sheet) {
                if (row.getRowNum() > 0) {
                    names.add(row.getCell(1).getStringCellValue());
                }
            }
            assertThat(names).hasSize(6).contains("An", "Binh").doesNotContain("Khoa", "Tuan");
        }
    }

    // ===== Đội =====

    @Test
    void aTeamLeadSeesTheirTeam() throws Exception {
        send(get("/api/dashboard/team"), binhToken)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.people").value(1))
                .andExpect(jsonPath("$.data.members[0].person.id").value(an.toString()))
                .andExpect(jsonPath("$.data.members[0].zone").value("RED"))
                .andExpect(jsonPath("$.data.awayThisWeek", hasSize(0)))
                .andExpect(jsonPath("$.data.lateness").value(nullValue()));
        // Trưởng phòng: mọi cấp dưới, kể cả qua trưởng team
        send(get("/api/dashboard/team"), chiToken)
                .andExpect(jsonPath("$.data.members[*].person.fullName", containsInAnyOrder("An", "Binh")));
    }

    @Test
    void actualUtilizationCountsLogsOfTheLastFourFullWeeksOnly() throws Exception {
        LocalDate thisMonday = CapacityCalculator.mondayOf(today);
        // Log tuần này (ngoài kỳ) không tính
        worklog(an, today, 8 * 60);
        send(get("/api/dashboard/team"), binhToken)
                .andExpect(jsonPath("$.data.members[0].actualPercent").value(0));
        resources(chiToken)
                .andExpect(jsonPath("$.data.actualFrom").value(thisMonday.minusWeeks(4).toString()))
                .andExpect(jsonPath("$.data.actualTo").value(thisMonday.minusDays(1).toString()));

        worklog(an, thisMonday.minusDays(3), 8 * 60);
        worklog(an, thisMonday.minusWeeks(4), 8 * 60);
        worklog(an, thisMonday.minusWeeks(4).minusDays(1), 8 * 60);
        // 2 ngày trong kỳ (16 giờ) ÷ 20 ngày làm việc × 8 giờ = 10%; ngày trước kỳ và tuần này không tính
        send(get("/api/dashboard/team"), binhToken)
                .andExpect(jsonPath("$.data.members[0].actualPercent").value(10));
    }

    // ===== HR =====

    @Test
    void theTeamLatenessCountsLateDaysOverDaysPresentSinceTheFirstOfTheMonth() throws Exception {
        // Đội của Chi: An muộn, Bình đúng giờ hôm nay; ngày muộn của tháng trước không tính
        timesheetRow(an, today, "LATE", 10, null);
        timesheetRow(binh, today, "WORK", 0, null);
        timesheetRow(an, today.withDayOfMonth(1).minusDays(1), "LATE", 30, null);

        send(get("/api/dashboard/team"), chiToken)
                .andExpect(jsonPath("$.data.lateness.from").value(today.withDayOfMonth(1).toString()))
                .andExpect(jsonPath("$.data.lateness.ratePercent").value(50))
                .andExpect(jsonPath("$.data.lateness.lateCount").value(1))
                .andExpect(jsonPath("$.data.lateness.latePeople").value(1));
    }

    @Test
    void todaysAttendanceSplitsPeopleWhoMustWork() throws Exception {
        // Hà Nội: An muộn, Bình đúng giờ, Chi WFH; Minh nghỉ dài hạn; Lan, Hà chưa chấm. Khoa (HCM) ngoài phạm vi của Hà
        timesheetRow(an, today, "LATE", 15, null);
        timesheetRow(binh, today, "WORK", 0, null);
        timesheetRow(chi, today, "REMOTE", 0, "FULL_DAY");
        timesheetRow(khoa, today, "WORK", 0, null);
        Employee longLeave = employeeRepository.findById(minh).orElseThrow();
        longLeave.setStatus(EmployeeStatus.ON_LEAVE);
        employeeRepository.saveAndFlush(longLeave);

        ResultActions result = send(get("/api/dashboard/hr"), hrToken);
        if (!workingDay()) {
            result.andExpect(jsonPath("$.data.attendanceToday").value(nullValue()));
            return;
        }
        result.andExpect(jsonPath("$.data.attendanceToday.expected").value(5))
                .andExpect(jsonPath("$.data.attendanceToday.present").value(2))
                .andExpect(jsonPath("$.data.attendanceToday.remote").value(1))
                .andExpect(jsonPath("$.data.attendanceToday.late").value(1))
                .andExpect(jsonPath("$.data.attendanceToday.onLeave").value(1))
                .andExpect(jsonPath("$.data.attendanceToday.notCheckedIn").value(2))
                .andExpect(jsonPath("$.data.attendanceToday.asOf", notNullValue()));
    }

    @Test
    void aScheduledLeaverIsStillCountedAndNotYetALeaver() throws Exception {
        // Vy còn làm, đã có ngày nghỉ việc ngày mai: chưa phải người nghỉ, vẫn tính vào số người
        UUID vy = org.employee("Vy", hn, dev, backend);
        setTerminationDate(vy, today.plusDays(1));

        send(get("/api/dashboard/hr"), hrToken)
                .andExpect(jsonPath("$.data.headcount").value(7))
                .andExpect(jsonPath("$.data.terminations12Months").value(1));
    }

    @Test
    void utilizationCountsOnlyDaysThePersonIsEmployed() throws Exception {
        // Vy nghỉ việc sau 2 tuần, có đủ 80 giờ việc cho 2 tuần đó: kế hoạch 100%, không bị kéo xuống bởi các tuần sau
        // khi nghỉ
        UUID vy = org.employee("Vy", hn, dev, backend);
        LocalDate thisMonday = CapacityCalculator.mondayOf(today);
        setTerminationDate(vy, thisMonday.plusDays(13));
        member(crm, vy);
        task(crm, vy, 80, today, thisMonday.plusDays(11));

        send(get("/api/dashboard/team"), binhToken)
                .andExpect(jsonPath("$.data.members[?(@.person.id == '%s')].plannedPercent".formatted(vy), contains(100)))
                .andExpect(jsonPath("$.data.members[?(@.person.id == '%s')].bench".formatted(vy), contains(false)));
    }

    @Test
    void missingCheckOutsWaitingForHrAreCountedByMonthWithinScope() throws Exception {
        LocalDate thisMonth = today.withDayOfMonth(1);
        LocalDate lastMonth = thisMonth.minusMonths(1);
        missingOutRow(an, thisMonth, null);                    // Hà Nội, tháng này, chờ quyết
        missingOutRow(binh, lastMonth.plusDays(2), null);      // Hà Nội, tháng trước
        missingOutRow(tuan, lastMonth.plusDays(3), null);      // đã nghỉ việc vẫn phải quyết trước khi chốt công
        missingOutRow(minh, thisMonth, new BigDecimal("0.5")); // đã quyết: không tính
        missingOutRow(chi, lastMonth.minusDays(1), null);      // trước tháng trước: ngoài khoảng
        missingOutRow(khoa, thisMonth, null);                  // HCM: ngoài phạm vi của HR Hà Nội

        send(get("/api/dashboard/hr"), hrToken)
                .andExpect(jsonPath("$.data.missingOut.thisMonth").value(1))
                .andExpect(jsonPath("$.data.missingOut.previousMonth").value(2));
        send(get("/api/dashboard/hr"), companyHrToken)
                .andExpect(jsonPath("$.data.missingOut.thisMonth").value(2))
                .andExpect(jsonPath("$.data.missingOut.previousMonth").value(2));
    }

    @Test
    void officeHrCountsTheirOfficeIncludingPeopleWhoLeft() throws Exception {
        // Tuấn nghỉ 3 ngày trước (setUp): 3 ngày đầu tháng thì lượt nghỉ thuộc tháng trước
        int leftMonth = today.minusDays(3).getMonth() == today.getMonth() ? 11 : 10;

        send(get("/api/dashboard/hr"), hrToken)
                .andExpect(status().isOk())
                // Hà Nội: Chi, Bình, An, Minh, Lan, Hà; Tuấn đã nghỉ, Khoa ở HCM
                .andExpect(jsonPath("$.data.headcount").value(6))
                .andExpect(jsonPath("$.data.terminations12Months").value(1))
                .andExpect(jsonPath("$.data.months", hasSize(12)))
                .andExpect(jsonPath("$.data.months[%d].terminations".formatted(leftMonth)).value(1))
                .andExpect(jsonPath("$.data.departments[*].headcount", contains(3, 3)))
                .andExpect(jsonPath("$.data.payroll").value(nullValue()))
                // Chưa ai chấm công: 6 người chưa chấm vào ngày làm việc, không có số vào ngày nghỉ
                .andExpect(jsonPath(workingDay() ? "$.data.attendanceToday.notCheckedIn" : "$.data.attendanceToday")
                        .value(workingDay() ? 6 : null))
                // Cơ cấu: 6 người đều vào làm 06/01/2025, cấp MIDDLE, toàn thời gian, cùng văn phòng Hà Nội
                .andExpect(jsonPath("$.data.byLevel[2].key").value("MIDDLE"))
                .andExpect(jsonPath("$.data.byLevel[2].count").value(6))
                .andExpect(jsonPath("$.data.byEmploymentType[0].count").value(6))
                .andExpect(jsonPath("$.data.byTenure", hasSize(4)))
                .andExpect(jsonPath("$.data.byOffice", hasSize(1)))
                .andExpect(jsonPath("$.data.byOffice[0].label").value("Office DBHN"))
                .andExpect(jsonPath("$.data.byOffice[0].count").value(6));
        send(get("/api/dashboard/hr").param("departmentId", departmentOf(an).toString()), hrToken)
                .andExpect(jsonPath("$.data.headcount").value(3));
    }

    @Test
    void payrollFundAndLatestPayslipComeFromPublishedPeriodsOnly() throws Exception {
        java.time.YearMonth thisMonth = java.time.YearMonth.from(today);
        java.time.YearMonth lastMonth = thisMonth.minusMonths(1);
        UUID published = payrollPeriod(lastMonth, "PUBLISHED");
        UUID calculated = payrollPeriod(thisMonth, "CALCULATED");
        payslip(published, an, hn, 1_000_000, 900_000);
        payslip(published, tuan, hn, 2_000_000, 1_800_000);   // Tuấn đã nghỉ: phiếu tháng trước vẫn vào quỹ
        payslip(published, khoa, null, 5_000_000, 4_500_000); // HCM: ngoài phạm vi của HR Hà Nội
        payslip(calculated, an, hn, 7_000_000, 6_300_000);    // kỳ chưa phát hành: không tính

        send(get("/api/dashboard/hr"), hrToken)
                .andExpect(jsonPath("$.data.payroll", hasSize(1)))
                .andExpect(jsonPath("$.data.payroll[0].month").value(lastMonth.toString()))
                .andExpect(jsonPath("$.data.payroll[0].amount").value(3_000_000));
        send(get("/api/dashboard/hr"), companyHrToken)
                .andExpect(jsonPath("$.data.payroll[0].amount").value(8_000_000));
        send(get("/api/dashboard/me"), anToken)
                .andExpect(jsonPath("$.data.payslip.month").value(lastMonth.toString()))
                .andExpect(jsonPath("$.data.payslip.netAmount").value(900_000));
    }

    private UUID payrollPeriod(java.time.YearMonth month, String status) {
        UUID actor = jdbc.queryForObject("select id from users where email = 'company.hr@dash.test'", UUID.class);
        return jdbc.queryForObject("""
                insert into payroll_periods (period_month, start_date, end_date, status, locked_at, locked_by,
                    calculated_at, calculated_by, approved_at, approved_by, published_at, published_by)
                values (?, ?, ?, ?, now(), ?, now(), ?, now(), ?, now(), ?)
                on conflict (period_month) do update set status = excluded.status returning id
                """, UUID.class, month.atDay(1), month.atDay(1), month.atEndOfMonth(), status, actor, actor, actor, actor);
    }

    private void payslip(UUID periodId, UUID employeeId, UUID officeId, long gross, long net) {
        jdbc.update("""
                insert into payslips (period_id, employee_id, office_id, standard_days, paid_days, gross, net, warnings,
                    calculated_at) values (?, ?, ?, 22, 22, ?, ?, '[]'::jsonb, now())
                """, periodId, employeeId, officeId, gross, net);
    }

    // ===== Của tôi =====

    @Test
    void myBlockListsMyProjectsAndBalance() throws Exception {
        send(get("/api/dashboard/me"), anToken)
                .andExpect(status().isOk())
                // Việc của An bắt đầu từ tuần sau: tuần này 0%, hai dự án đang tham gia vẫn được liệt kê
                .andExpect(jsonPath("$.data.allocatedPercent").value(0))
                .andExpect(jsonPath("$.data.projects[*].code", containsInAnyOrder("DBCRM", "DBHRM")))
                .andExpect(jsonPath("$.data.leave.year").value(today.getYear()))
                .andExpect(jsonPath("$.data.leave.accrued").exists())
                .andExpect(jsonPath("$.data.leave.held").exists())
                // 4 tuần đã qua (thực tế) + 8 tuần từ tuần này (kế hoạch)
                .andExpect(jsonPath("$.data.weeks", hasSize(12)))
                .andExpect(jsonPath("$.data.weeks[0].plannedPercent").value(nullValue()))
                .andExpect(jsonPath("$.data.weeks[4].actualPercent").value(nullValue()))
                .andExpect(jsonPath("$.data.payslip").value(nullValue()));
        // Tài khoản không gắn hồ sơ: không có phần cá nhân
        send(get("/api/dashboard/me"), companyHrToken)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.leave").value(nullValue()))
                .andExpect(jsonPath("$.data.weeks", hasSize(0)))
                .andExpect(jsonPath("$.data.projects", hasSize(0)));
    }

    // ===== Hỗ trợ =====

    private ResultActions blocks(String token) throws Exception {
        return send(get("/api/dashboard/blocks"), token).andExpect(status().isOk());
    }

    private ResultActions resources(String token, String... params) throws Exception {
        MockHttpServletRequestBuilder request = get("/api/dashboard/resources");
        for (int i = 0; i < params.length; i += 2) {
            request.param(params[i], params[i + 1]);
        }
        return send(request, token);
    }

    private UUID departmentOf(UUID employeeId) {
        return employeeRepository.findById(employeeId).orElseThrow().getDepartmentId();
    }

    /** Ngày nghỉ việc đã lên lịch, hồ sơ vẫn ACTIVE. */
    private void setTerminationDate(UUID employeeId, LocalDate day) {
        Employee employee = employeeRepository.findById(employeeId).orElseThrow();
        employee.setTerminationDate(day);
        employeeRepository.saveAndFlush(employee);
    }

    private void worklog(UUID employeeId, LocalDate day, int minutes) {
        jdbc.update("""
                insert into worklogs (work_item_id, project_id, employee_id, work_date, minutes)
                select id, project_id, ?, ?, ? from work_items where assignee_employee_id = ? limit 1
                """, employeeId, day, minutes, employeeId);
    }

    private void terminate(UUID employeeId, LocalDate day) {
        Employee employee = employeeRepository.findById(employeeId).orElseThrow();
        employee.setStatus(EmployeeStatus.TERMINATED);
        employee.setTerminationDate(day);
        employeeRepository.saveAndFlush(employee);
    }

    /** Hôm nay là ngày làm việc của văn phòng Hà Nội (test dùng đồng hồ thật). */
    private boolean workingDay() {
        return calendarService.schedulesOf(hn, today, today).get(today).isWorkingDay();
    }

    /** Một dòng bảng công đã lưu, ngày làm việc 8:00–17:00, chấm vào lúc 8:00 + số phút muộn. */
    private void timesheetRow(UUID employeeId, LocalDate day, String status, int lateMinutes, String remotePart) {
        Instant firstIn = day.atTime(LocalTime.of(8, 0).plusMinutes(lateMinutes))
                .atZone(OrgConstants.BUSINESS_ZONE).toInstant();
        jdbc.update("""
                        insert into timesheet_days (employee_id, work_date, office_id, day_type, status,
                            scheduled_start, scheduled_end, first_in, last_out, late_minutes, early_minutes,
                            worked_minutes, paid_units, leave_part, leave_type_code, remote_part, outside_office,
                            computed_at)
                        values (?, ?, null, 'WORKING_DAY', ?, ?, ?, ?, null, ?, 0, 0, 0, null, null, ?, false, now())
                        """,
                employeeId, day, status, LocalTime.of(8, 0), LocalTime.of(17, 0), Timestamp.from(firstIn),
                lateMinutes, remotePart);
    }

    /** Ngày thiếu giờ ra; paidUnits null = chờ HR quyết. */
    private void missingOutRow(UUID employeeId, LocalDate day, BigDecimal paidUnits) {
        Instant firstIn = day.atTime(LocalTime.of(8, 0)).atZone(OrgConstants.BUSINESS_ZONE).toInstant();
        jdbc.update("""
                        insert into timesheet_days (employee_id, work_date, office_id, day_type, status,
                            scheduled_start, scheduled_end, first_in, last_out, late_minutes, early_minutes,
                            worked_minutes, paid_units, leave_part, leave_type_code, remote_part, outside_office,
                            computed_at)
                        values (?, ?, null, 'WORKING_DAY', 'MISSING_OUT', ?, ?, ?, null, 0, 0, 0, ?, null, null, null,
                            false, now())
                        """,
                employeeId, day, LocalTime.of(8, 0), LocalTime.of(17, 0), Timestamp.from(firstIn), paidUnits);
    }

    private UUID project(String code, UUID departmentId, UUID pm, boolean billable) throws Exception {
        String body = send(post("/api/projects"), adminToken, """
                {"code": "%s", "name": "Project %s", "type": "INTERNAL", "billable": %s,
                 "ownerDepartmentId": "%s", "officeId": "%s", "pmEmployeeId": "%s",
                 "startDate": "%s", "endDate": null}
                """.formatted(code, code, billable, departmentId, hn, pm, today.minusDays(60)))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return UUID.fromString(JsonPath.read(body, "$.data.id"));
    }

    /** Thành viên ghi thẳng (luồng thật là đề xuất có duyệt); không có % (workload bước 3). */
    private void member(UUID projectId, UUID employeeId) {
        ProjectMember row = new ProjectMember();
        row.setProjectId(projectId);
        row.setEmployeeId(employeeId);
        row.setRole(ProjectRole.MEMBER);
        // Bắt đầu từ thứ Hai của tuần hiện tại. Trước đây là today.minusDays(5): vào Chủ nhật đó là thứ Ba nên
        // tuần đầu thiếu một ngày làm việc và kế hoạch lệch (49 thay vì 50, 90 thay vì 100). Sửa vì kết quả test
        // phụ thuộc ngày chạy, không phải lỗi của dashboard.
        row.setFromDate(CapacityCalculator.mondayOf(today));
        memberRepository.saveAndFlush(row);
    }

    /** Việc {@code hours} giờ giao cho {@code assignee}, Admin tạo bằng API. */
    private void task(UUID projectId, UUID assignee, int hours, LocalDate start, LocalDate due) throws Exception {
        send(post("/api/projects/" + projectId + "/tasks"), adminToken, """
                {"title": "Việc", "assigneeId": "%s", "estimateMinutes": %d, "startDate": "%s", "dueDate": "%s"}
                """.formatted(assignee, hours * 60, start, due)).andExpect(status().isCreated());
    }

    private String token(String email, String role, UUID employeeId) {
        var user = users.create(email, UserStatus.ACTIVE, role);
        return tokens.bearer(employeeFactory.link(user, employeeRepository.findById(employeeId).orElseThrow()));
    }

    private ResultActions send(MockHttpServletRequestBuilder request, String token) throws Exception {
        return send(request, token, null);
    }

    private ResultActions send(MockHttpServletRequestBuilder request, String token, String json) throws Exception {
        request.header(HttpHeaders.AUTHORIZATION, token);
        if (json != null) {
            request.contentType(MediaType.APPLICATION_JSON).content(json);
        }
        return mockMvc.perform(request);
    }
}
