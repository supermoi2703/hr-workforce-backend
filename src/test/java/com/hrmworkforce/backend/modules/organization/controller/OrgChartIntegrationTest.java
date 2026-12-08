package com.hrmworkforce.backend.modules.organization.controller;

import com.hrmworkforce.backend.modules.employee.enums.EmployeeStatus;
import com.hrmworkforce.backend.modules.employee.service.EmployeeAvatarService;
import com.hrmworkforce.backend.modules.organization.OrgTestData;
import com.hrmworkforce.backend.modules.organization.entity.Department;
import com.hrmworkforce.backend.modules.organization.entity.Office;
import com.hrmworkforce.backend.modules.organization.entity.Position;
import com.hrmworkforce.backend.modules.organization.entity.Team;
import com.hrmworkforce.backend.modules.organization.repository.DepartmentRepository;
import com.hrmworkforce.backend.modules.organization.repository.OfficeRepository;
import com.hrmworkforce.backend.modules.organization.repository.PositionRepository;
import com.hrmworkforce.backend.modules.organization.repository.TeamRepository;
import com.hrmworkforce.backend.modules.user.constant.RoleCodes;
import com.hrmworkforce.backend.modules.user.enums.UserStatus;
import com.hrmworkforce.backend.support.AbstractIntegrationTest;
import com.hrmworkforce.backend.support.TestTokens;
import com.hrmworkforce.backend.support.TestUserFactory;
import com.jayway.jsonpath.DocumentContext;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.mockito.ArgumentCaptor;
import org.springframework.http.HttpHeaders;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * API cây tổ chức ({@code /api/org-chart}) trên một công ty dựng trong DB:
 * <pre>
 * Ban Giám đốc OCBGD (executive, trưởng: Giám Đốc): Phó Giám Đốc
 * Phòng OCPTPM (trưởng: Chi):  team OCBACKEND (trưởng: Bình): An, Ánh (ĐN), Dương (ĐN), Đức, Zung, Cựu (đã nghỉ việc)
 *                              team OCMOBILE (chưa có trưởng): Giang (ĐN)
 *                              team OCQA (trưởng gán là An nhưng An không thuộc team → trống): Dũng
 *                              team OCOLDTEAM (đã ngừng dùng): Khoa  ·  không thuộc team: Chi, Minh
 * Phòng OCNS (trưởng gán là Chi nhưng Chi không thuộc phòng → trống): Hà, Nga (ĐN, nghỉ dài)
 * Phòng OCCLOSED (đã ngừng dùng) · văn phòng OCOLD (đã ngừng dùng)
 * </pre>
 * Văn phòng mặc định OCHN. Chỉ kiểm tra đơn vị mã "OC*" vì DB test dùng chung với test khác.
 */
@Transactional
class OrgChartIntegrationTest extends AbstractIntegrationTest {

    @Autowired
    private OrgTestData org;
    @Autowired
    private TestUserFactory users;
    @Autowired
    private TestTokens tokens;
    @Autowired
    private OfficeRepository officeRepository;
    @Autowired
    private DepartmentRepository departmentRepository;
    @Autowired
    private TeamRepository teamRepository;
    @Autowired
    private PositionRepository positionRepository;
    /** Link ảnh hồ sơ: giả lập (mặc định không ai có ảnh), không cần kho file. */
    @MockitoBean
    private EmployeeAvatarService avatars;

    /** Role ADMIN (phạm vi ALL): thấy hết, để kiểm tra cách dựng cây; phạm vi xem kiểm tra riêng ở cuối file. */
    private String token;
    private UUID hn;
    private UUID dn;
    private UUID oldOffice;
    private UUID ptpm;
    private UUID backend;
    private UUID qa;
    private UUID director;
    private UUID chi;
    private UUID binh;
    private UUID anh;
    private UUID developer;
    private UUID ns;
    private UUID ha;
    private UUID nga;

    @BeforeEach
    void setUp() {
        token = tokens.bearer(users.create("chart.admin@test.com", UserStatus.ACTIVE, RoleCodes.ADMIN));
        hn = org.office("OCHN");
        dn = org.office("OCDN");
        oldOffice = org.office("OCOLD");
        UUID bgd = org.department("OCBGD", true);
        ptpm = org.department("OCPTPM", false);
        ns = org.department("OCNS", false);
        UUID closed = org.department("OCCLOSED", false);
        // Tạo lệch thứ tự mã để kiểm tra sắp xếp
        qa = org.team("OCQA", ptpm);
        backend = org.team("OCBACKEND", ptpm);
        UUID mobile = org.team("OCMOBILE", ptpm);
        UUID oldTeam = org.team("OCOLDTEAM", ptpm);

        director = org.employee("Giám Đốc", hn, bgd, null);
        org.employee("Phó Giám Đốc", hn, bgd, null);
        chi = org.employee("Chi", hn, ptpm, null);
        binh = org.employee("Bình", hn, ptpm, backend);
        org.employee("Zung", hn, ptpm, backend);
        org.employee("Đức", hn, ptpm, backend);
        anh = org.employee("Ánh", dn, ptpm, backend);
        UUID an = org.employee("An", hn, ptpm, backend);
        org.employee("Dương", dn, ptpm, backend);
        org.employee("Cựu", hn, ptpm, backend, EmployeeStatus.TERMINATED);
        org.employee("Giang", dn, ptpm, mobile);
        org.employee("Dũng", hn, ptpm, qa);
        org.employee("Khoa", hn, ptpm, oldTeam);
        org.employee("Minh", hn, ptpm, null);
        ha = org.employee("Hà", hn, ns, null);
        nga = org.employee("Nga", dn, ns, null, EmployeeStatus.ON_LEAVE);

        org.head(bgd, director);
        org.head(ptpm, chi);
        org.head(ns, chi);
        org.lead(backend, binh);
        org.lead(qa, an);

        developer = position("OCDEV", "Developer");
        org.position(anh, developer);
        deactivateOffice(oldOffice);
        deactivateTeam(oldTeam);
        deactivateDepartment(closed);
    }

    // ===== GET /api/org-chart =====

    @Test
    void treeShowsActiveUnitsWithValidHeadsAndHeadcounts() throws Exception {
        DocumentContext chart = getJson("/api/org-chart");

        assertThat(ours(chart.read("$.data.departments[*].code")))
                .as("Ban Giám đốc trước, còn lại theo mã; phòng đã ngừng dùng không hiện")
                .containsExactly("OCBGD", "OCNS", "OCPTPM");

        Map<String, Object> bgd = node(chart, "$.data.departments", "OCBGD");
        assertThat(bgd).containsEntry("executive", true).containsEntry("employeeCount", 2)
                .containsEntry("withoutTeamCount", 2).containsEntry("directStaffCount", 1);
        assertThat(person(bgd, "head")).containsEntry("id", director.toString()).containsEntry("fullName", "Giám Đốc");

        Map<String, Object> ptpmNode = node(chart, "$.data.departments", "OCPTPM");
        assertThat(ptpmNode)
                .as("11 người đang làm việc (người đã nghỉ việc không tính); ngoài team: Chi, Minh, Khoa (team đã ngừng dùng)")
                .containsEntry("executive", false).containsEntry("employeeCount", 11)
                .containsEntry("withoutTeamCount", 3)
                .as("trực thuộc phòng, không tính trưởng phòng Chi: Minh, Khoa").containsEntry("directStaffCount", 2);
        assertThat(person(ptpmNode, "head")).containsEntry("id", chi.toString());
        assertThat(person(ptpmNode, "head")).containsOnlyKeys("id", "employeeCode", "fullName", "avatarUrl");

        List<Map<String, Object>> teams = children(ptpmNode);
        assertThat(teams).extracting(team -> team.get("code"))
                .as("team đang dùng, theo mã").containsExactly("OCBACKEND", "OCMOBILE", "OCQA");
        assertThat(teams).extracting(team -> team.get("employeeCount")).containsExactly(6, 1, 1);
        assertThat(person(teams.get(0), "lead")).containsEntry("id", binh.toString()).containsEntry("fullName", "Bình");
        assertThat(teams.get(1)).as("chưa gán trưởng").containsEntry("lead", null);
        assertThat(teams.get(2)).as("trưởng không thuộc team = chỗ trống").containsEntry("lead", null);

        Map<String, Object> ns = node(chart, "$.data.departments", "OCNS");
        assertThat(ns).as("trưởng không thuộc phòng = chỗ trống; người nghỉ dài vẫn tính")
                .containsEntry("head", null).containsEntry("employeeCount", 2)
                .as("phòng không có trưởng hợp lệ thì không trừ ai").containsEntry("directStaffCount", 2);
    }

    @Test
    void treeOfAnOfficeCountsOnlyItsPeopleAndDropsEmptyUnits() throws Exception {
        DocumentContext chart = getJson("/api/org-chart?officeId=" + dn);

        assertThat(chart.read("$.data.employeeCount", Integer.class)).isEqualTo(4);
        assertThat(ours(chart.read("$.data.departments[*].code")))
                .as("Ban Giám đốc không có ai ở ĐN").containsExactly("OCNS", "OCPTPM");

        Map<String, Object> ptpmNode = node(chart, "$.data.departments", "OCPTPM");
        assertThat(ptpmNode).containsEntry("employeeCount", 3).containsEntry("withoutTeamCount", 0);
        assertThat(person(ptpmNode, "head")).as("trưởng phòng làm ở HN vẫn hiện").containsEntry("id", chi.toString());
        List<Map<String, Object>> teams = children(ptpmNode);
        assertThat(teams).extracting(team -> team.get("code")).containsExactly("OCBACKEND", "OCMOBILE");
        assertThat(teams).extracting(team -> team.get("employeeCount")).containsExactly(2, 1);
        assertThat(person(teams.get(0), "lead")).containsEntry("id", binh.toString());

        assertThat(node(chart, "$.data.departments", "OCNS"))
                .containsEntry("employeeCount", 1).containsEntry("withoutTeamCount", 1);
    }

    @Test
    void treeOfAnInactiveOfficeIsEmptyAndAnUnknownOfficeIsNotFound() throws Exception {
        DocumentContext chart = getJson("/api/org-chart?officeId=" + oldOffice);
        assertThat(chart.read("$.data.employeeCount", Integer.class)).isZero();
        assertThat(chart.read("$.data.departments", List.class)).isEmpty();

        mockMvc.perform(get("/api/org-chart").param("officeId", UUID.randomUUID().toString())
                        .header(HttpHeaders.AUTHORIZATION, token))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("RESOURCE_NOT_FOUND"));
    }

    // ===== GET /api/org-chart/offices =====

    @Test
    void officesInUseWithHeadcounts() throws Exception {
        DocumentContext offices = getJson("/api/org-chart/offices");

        assertThat(ours(offices.read("$.data[*].code"))).as("theo mã, bỏ văn phòng đã ngừng dùng")
                .containsExactly("OCDN", "OCHN");
        assertThat(node(offices, "$.data", "OCDN")).containsEntry("employeeCount", 4)
                .containsEntry("name", "Office OCDN");
        assertThat(node(offices, "$.data", "OCHN")).as("người đã nghỉ việc không tính")
                .containsEntry("employeeCount", 11);
    }

    // ===== GET /api/org-chart/members =====

    @Test
    void teamMembersListTheLeadFirstThenNamesInVietnameseOrder() throws Exception {
        DocumentContext page = getJson("/api/org-chart/members?sort=fullName,desc&teamId=" + backend);

        assertThat(page.read("$.data.content[*].fullName", List.class))
                .as("trưởng team trước; Ă/Â sau A, Đ sau D; tham số sort bị bỏ qua")
                .containsExactly("Bình", "An", "Ánh", "Dương", "Đức", "Zung");
        assertThat(page.read("$.data.totalElements", Integer.class)).isEqualTo(6);
        assertThat(page.read("$.data.content[0].teamLead", Boolean.class)).isTrue();
        assertThat(page.read("$.data.content[0].departmentHead", Boolean.class)).isFalse();

        Map<String, Object> anhRow = page.read("$.data.content[2]");
        assertThat(anhRow).containsEntry("id", anh.toString()).containsEntry("teamLead", false)
                .containsEntry("workEmail", "ánh@org.test");
        assertThat(person(anhRow, "position")).containsEntry("id", developer.toString())
                .containsEntry("code", "OCDEV").containsEntry("name", "Developer");
        assertThat(person(anhRow, "office")).containsEntry("id", dn.toString()).containsEntry("code", "OCDN");
        assertThat(person(anhRow, "department")).containsEntry("id", ptpm.toString()).containsEntry("code", "OCPTPM");
        assertThat(person(anhRow, "team")).containsEntry("id", backend.toString()).containsEntry("code", "OCBACKEND");
        assertThat(anhRow).as("chỉ cột danh bạ").doesNotContainKeys("level", "status", "hireDate", "employmentType");
        assertThat(page.read("$.data.content[1].position", Object.class))
                .as("chức vụ không có trong bảng").isNull();
    }

    @Test
    void departmentMembersArePagedHeadFirstThenLeadsThenNames() throws Exception {
        DocumentContext first = getJson("/api/org-chart/members?size=4&departmentId=" + ptpm);
        assertThat(first.read("$.data.content[*].fullName", List.class)).containsExactly("Chi", "Bình", "An", "Ánh");
        assertThat(first.read("$.data.content[0].departmentHead", Boolean.class)).isTrue();
        assertThat(first.read("$.data.totalElements", Integer.class)).isEqualTo(11);
        assertThat(first.read("$.data.totalPages", Integer.class)).isEqualTo(3);

        DocumentContext second = getJson("/api/org-chart/members?size=4&page=1&departmentId=" + ptpm);
        assertThat(second.read("$.data.content[*].fullName", List.class))
                .containsExactly("Dũng", "Dương", "Đức", "Giang");

        DocumentContext last = getJson("/api/org-chart/members?size=4&page=2&departmentId=" + ptpm);
        assertThat(last.read("$.data.content[*].fullName", List.class)).containsExactly("Khoa", "Minh", "Zung");
    }

    @Test
    void withoutTeamListsDepartmentMembersOutsideItsActiveTeams() throws Exception {
        DocumentContext page = getJson("/api/org-chart/members?withoutTeam=true&departmentId=" + ptpm);

        assertThat(page.read("$.data.content[*].fullName", List.class))
                .as("trưởng phòng trước; Khoa thuộc team đã ngừng dùng").containsExactly("Chi", "Khoa", "Minh");
        assertThat(page.read("$.data.content[0].team", Object.class)).isNull();
        assertThat(page.read("$.data.content[1].team.code", String.class)).isEqualTo("OCOLDTEAM");
    }

    @Test
    void membersCanBeFilteredByOfficeAndKeyword() throws Exception {
        assertThat(getJson("/api/org-chart/members?officeId=" + dn).read("$.data.content[*].fullName", List.class))
                .containsExactly("Ánh", "Dương", "Giang", "Nga");
        assertThat(getJson("/api/org-chart/members?keyword=MIN&officeId=" + hn)
                .read("$.data.content[*].fullName", List.class)).containsExactly("Minh");
        assertThat(getJson("/api/org-chart/members?officeId=" + oldOffice).read("$.data.totalElements", Integer.class))
                .isZero();
    }

    @Test
    void withoutTeamNeedsADepartmentAndNoTeam() throws Exception {
        mockMvc.perform(get("/api/org-chart/members").param("withoutTeam", "true")
                        .header(HttpHeaders.AUTHORIZATION, token))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
        mockMvc.perform(get("/api/org-chart/members").param("withoutTeam", "true")
                        .param("departmentId", ptpm.toString()).param("teamId", qa.toString())
                        .header(HttpHeaders.AUTHORIZATION, token))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
    }

    // ===== Ảnh đại diện

    @Test
    void headsLeadsAndMembersCarryTheirProfilePhotoLink() throws Exception {
        when(avatars.urlsOf(any())).thenAnswer(call -> {
            Collection<UUID> ids = call.getArgument(0);
            return ids.contains(chi) ? Map.of(chi, "https://files.test/chi.jpg") : Map.of();
        });

        DocumentContext chart = getJson("/api/org-chart");
        Map<String, Object> ptpmNode = node(chart, "$.data.departments", "OCPTPM");
        assertThat(person(ptpmNode, "head")).containsEntry("avatarUrl", "https://files.test/chi.jpg");
        Map<String, Object> backendNode = children(ptpmNode).stream()
                .filter(team -> "OCBACKEND".equals(team.get("code"))).findFirst().orElseThrow();
        assertThat(person(backendNode, "lead"))
                .as("chưa có ảnh").containsEntry("id", binh.toString()).containsEntry("avatarUrl", null);

        DocumentContext members = getJson("/api/org-chart/members?departmentId=" + ptpm + "&keyword=Chi");
        assertThat(members.read("$.data.content[0].avatarUrl", String.class)).isEqualTo("https://files.test/chi.jpg");
    }

    @Test
    void photoLinksAreRequestedOnlyForPeopleTheViewerMaySee() throws Exception {
        String employee = tokens.bearer(org.account("chart.ha.photo@test.com", RoleCodes.EMPLOYEE, ha));

        getJson("/api/org-chart", employee);
        getJson("/api/org-chart/members?departmentId=" + ptpm, employee);

        @SuppressWarnings("unchecked")
        ArgumentCaptor<Collection<UUID>> asked = ArgumentCaptor.forClass(Collection.class);
        verify(avatars, atLeastOnce()).urlsOf(asked.capture());
        assertThat(asked.getAllValues().stream().flatMap(Collection::stream).distinct())
                .as("trưởng team phòng khác (Bình) bị ẩn nên không xin link ảnh")
                .contains(chi, director).doesNotContain(binh);
    }

    @Test
    void everyEndpointNeedsAuthentication() throws Exception {
        for (String url : List.of("/api/org-chart", "/api/org-chart/offices", "/api/org-chart/members")) {
            mockMvc.perform(get(url)).andExpect(status().isUnauthorized());
        }
    }

    // ===== Phạm vi xem =====

    @Test
    void employeeSeesOwnDepartmentFullyAndOnlyHeadsElsewhere() throws Exception {
        String employee = tokens.bearer(org.account("chart.ha@test.com", RoleCodes.EMPLOYEE, ha));

        DocumentContext chart = getJson("/api/org-chart", employee);
        assertThat(chart.read("$.data.employeeCount", Object.class)).as("không thấy hết công ty").isNull();
        assertThat(node(chart, "$.data.departments", "OCNS")).as("phòng mình: thấy đủ")
                .containsEntry("restricted", false).containsEntry("employeeCount", 2);
        Map<String, Object> ptpmNode = node(chart, "$.data.departments", "OCPTPM");
        assertThat(ptpmNode).containsEntry("restricted", true).containsEntry("employeeCount", null)
                .containsEntry("withoutTeamCount", null).containsEntry("directStaffCount", null);
        assertThat(person(ptpmNode, "head")).as("trưởng phòng khác vẫn hiện").containsEntry("id", chi.toString());
        assertThat(children(ptpmNode)).as("team phòng khác: không có trưởng team, không có số người")
                .allSatisfy(team -> assertThat(team).containsEntry("restricted", true)
                        .containsEntry("lead", null).containsEntry("employeeCount", null));
        assertThat(person(node(chart, "$.data.departments", "OCBGD"), "head"))
                .containsEntry("id", director.toString());

        assertThat(getJson("/api/org-chart/members?departmentId=" + ns, employee)
                .read("$.data.content[*].fullName", List.class)).containsExactly("Hà", "Nga");
        assertThat(getJson("/api/org-chart/members?departmentId=" + ptpm, employee)
                .read("$.data.content[*].fullName", List.class)).as("phòng khác: chỉ trưởng phòng").containsExactly("Chi");
        assertThat(getJson("/api/org-chart/members?teamId=" + backend, employee)
                .read("$.data.totalElements", Integer.class)).as("trưởng team phòng khác cũng không hiện").isZero();
        assertThat(getJson("/api/org-chart/members?keyword=Minh", employee).read("$.data.totalElements", Integer.class))
                .as("tìm theo tên không vượt phạm vi").isZero();

        DocumentContext offices = getJson("/api/org-chart/offices", employee);
        assertThat(node(offices, "$.data", "OCHN")).containsEntry("employeeCount", null);
    }

    @Test
    void accountWithoutProfileSeesOnlyDepartmentHeads() throws Exception {
        String noProfile = tokens.bearer(users.create("chart.noprofile@test.com", UserStatus.ACTIVE, RoleCodes.EMPLOYEE));

        assertThat(getJson("/api/org-chart/members?departmentId=" + ptpm, noProfile)
                .read("$.data.content[*].fullName", List.class)).containsExactly("Chi");
        assertThat(node(getJson("/api/org-chart", noProfile), "$.data.departments", "OCNS"))
                .containsEntry("restricted", true);
    }

    @Test
    void officeHrSeesTheirOfficeAndOwnDepartment() throws Exception {
        String hr = tokens.bearer(org.hrAccount("chart.hr@test.com", nga));

        assertThat(getJson("/api/org-chart/members?officeId=" + dn, hr).read("$.data.content[*].fullName", List.class))
                .as("văn phòng ĐN: thấy hết").containsExactly("Ánh", "Dương", "Giang", "Nga");
        assertThat(getJson("/api/org-chart/members?departmentId=" + ptpm, hr)
                .read("$.data.content[*].fullName", List.class))
                .as("PTPM: trưởng phòng, trưởng team của người mình thấy (Bình), người ở ĐN")
                .containsExactly("Chi", "Bình", "Ánh", "Dương", "Giang");
        assertThat(getJson("/api/org-chart/members?teamId=" + backend, hr)
                .read("$.data.content[*].fullName", List.class)).as("trưởng team ở HN vẫn hiện")
                .containsExactly("Bình", "Ánh", "Dương");
        assertThat(getJson("/api/org-chart/members?departmentId=" + ns, hr)
                .read("$.data.content[*].fullName", List.class)).as("phòng mình").containsExactly("Hà", "Nga");

        DocumentContext offices = getJson("/api/org-chart/offices", hr);
        assertThat(node(offices, "$.data", "OCDN")).containsEntry("employeeCount", 4);
        assertThat(node(offices, "$.data", "OCHN")).containsEntry("employeeCount", null);

        Map<String, Object> ptpmInDn = node(getJson("/api/org-chart?officeId=" + dn, hr), "$.data.departments", "OCPTPM");
        assertThat(ptpmInDn).containsEntry("restricted", false).containsEntry("employeeCount", 3);
        assertThat(person(children(ptpmInDn).get(0), "lead")).containsEntry("id", binh.toString());

        Map<String, Object> backendInCompany = children(
                node(getJson("/api/org-chart", hr), "$.data.departments", "OCPTPM")).get(0);
        assertThat(backendInCompany).as("cả công ty: không thấy hết team nhưng vẫn thấy trưởng team")
                .containsEntry("restricted", true).containsEntry("employeeCount", null);
        assertThat(person(backendInCompany, "lead")).containsEntry("id", binh.toString());
    }

    @Test
    void adminSeesEverything() throws Exception {
        DocumentContext chart = getJson("/api/org-chart");
        assertThat(chart.read("$.data.employeeCount", Object.class)).isNotNull();
        assertThat(node(chart, "$.data.departments", "OCPTPM")).containsEntry("restricted", false);
        assertThat(getJson("/api/org-chart/members?keyword=Minh").read("$.data.content[*].fullName", List.class))
                .contains("Minh");
    }

    // ===== helpers =====

    private DocumentContext getJson(String url) throws Exception {
        return getJson(url, token);
    }

    private DocumentContext getJson(String url, String bearer) throws Exception {
        String body = mockMvc.perform(get(url).header(HttpHeaders.AUTHORIZATION, bearer))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        return JsonPath.parse(body);
    }

    /** Chỉ giữ mã của dữ liệu test này (DB test dùng chung với test khác). */
    private static List<String> ours(List<String> codes) {
        return codes.stream().filter(code -> code.startsWith("OC")).toList();
    }

    private static Map<String, Object> node(DocumentContext json, String arrayPath, String code) {
        List<Map<String, Object>> found = json.read(arrayPath + "[?(@.code == '" + code + "')]");
        assertThat(found).as(code).hasSize(1);
        return found.get(0);
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> person(Map<String, Object> node, String field) {
        assertThat(node.get(field)).as(field).isNotNull();
        return (Map<String, Object>) node.get(field);
    }

    @SuppressWarnings("unchecked")
    private static List<Map<String, Object>> children(Map<String, Object> department) {
        return (List<Map<String, Object>>) department.get("teams");
    }

    private UUID position(String code, String name) {
        Position position = new Position();
        position.setCode(code);
        position.setName(name);
        return positionRepository.saveAndFlush(position).getId();
    }

    private void deactivateOffice(UUID id) {
        Office office = officeRepository.findById(id).orElseThrow();
        office.setActive(false);
        officeRepository.saveAndFlush(office);
    }

    private void deactivateDepartment(UUID id) {
        Department department = departmentRepository.findById(id).orElseThrow();
        department.setActive(false);
        departmentRepository.saveAndFlush(department);
    }

    private void deactivateTeam(UUID id) {
        Team team = teamRepository.findById(id).orElseThrow();
        team.setActive(false);
        teamRepository.saveAndFlush(team);
    }
}
