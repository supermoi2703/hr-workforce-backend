package com.hrmworkforce.backend.modules.calendar;

import com.hrmworkforce.backend.modules.organization.OrgTestData;
import com.hrmworkforce.backend.modules.user.constant.RoleCodes;
import com.hrmworkforce.backend.modules.user.entity.User;
import com.hrmworkforce.backend.modules.user.repository.RoleRepository;
import com.hrmworkforce.backend.modules.user.repository.UserRepository;
import com.hrmworkforce.backend.modules.user.service.RolePermissionService;
import com.hrmworkforce.backend.support.AbstractIntegrationTest;
import com.hrmworkforce.backend.support.TestApprovalPeople;
import com.hrmworkforce.backend.support.TestTokens;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.UUID;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/*
 O1: sửa lịch văn phòng theo phạm vi. Hoa (HR Hà Nội) chỉ sửa ngày của Hà Nội; Minh (HR + HR_COMPANY) và Admin sửa
 được ngày chung; An (nhân viên Hà Nội) chỉ xem.
 */
@Transactional
class CalendarSpecialDayScopeIntegrationTest extends AbstractIntegrationTest {

    private static final String API = "/api/calendar/special-days";
    private static final LocalDate DAY = LocalDate.of(2027, 1, 1);

    @Autowired
    private TestApprovalPeople people;
    @Autowired
    private TestTokens tokens;
    @Autowired
    private OrgTestData org;
    @Autowired
    private RoleRepository roleRepository;
    @Autowired
    private UserRepository userRepository;
    @Autowired
    private RolePermissionService rolePermissionService;
    @Autowired
    private JdbcTemplate jdbcTemplate;

    private UUID hanoi;
    private UUID danang;
    private String hoa;
    private String minh;
    private String admin;
    private String an;

    @BeforeEach
    void setUp() {
        rolePermissionService.evictAll();
        hanoi = org.office("O1-HN");
        danang = org.office("O1-DN");
        hoa = tokens.bearer(people.person("o1.hoa@test.com", RoleCodes.HR, hanoi));
        User minhUser = people.person("o1.minh@test.com", RoleCodes.HR, hanoi);
        minhUser.addRole(roleRepository.findByCode("HR_COMPANY").orElseThrow());
        userRepository.saveAndFlush(minhUser);
        minh = tokens.bearer(minhUser);
        admin = tokens.bearer(people.person("o1.admin@test.com", RoleCodes.ADMIN, null));
        an = tokens.bearer(people.person("o1.an@test.com", RoleCodes.EMPLOYEE, hanoi));
    }

    @AfterEach
    void tearDown() {
        rolePermissionService.evictAll();
    }

    // O-1, O-2
    @Test
    void officeHrAddsOnlyDaysOfTheirOwnOffice() throws Exception {
        add(hoa, hanoi, DAY, "HOLIDAY").andExpect(status().isOk());
        add(hoa, null, DAY.plusDays(1), "HOLIDAY").andExpect(status().isForbidden());
        add(hoa, danang, DAY.plusDays(1), "HOLIDAY").andExpect(status().isForbidden());
    }

    // O-3
    @Test
    void officeHrCannotRemoveCompanyOrOtherOfficeDays() throws Exception {
        UUID company = row(null, DAY);
        UUID other = row(danang, DAY);
        UUID own = row(hanoi, DAY.plusDays(1));

        mockMvc.perform(delete(API + "/" + company).header("Authorization", hoa)).andExpect(status().isForbidden());
        mockMvc.perform(delete(API + "/" + other).header("Authorization", hoa)).andExpect(status().isForbidden());
        mockMvc.perform(delete(API + "/" + own).header("Authorization", hoa)).andExpect(status().isOk());
    }

    // O-4
    @Test
    void companyHrAndAdminManageCompanyDays() throws Exception {
        String created = add(minh, null, DAY, "HOLIDAY").andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        String id = JsonPath.read(created, "$.data.id");
        mockMvc.perform(delete(API + "/" + id).header("Authorization", minh)).andExpect(status().isOk());

        add(admin, null, DAY, "HOLIDAY").andExpect(status().isOk());
        add(admin, danang, DAY, "EVENT").andExpect(status().isOk());
    }

    // O-5
    @Test
    void employeesReadButCannotWrite() throws Exception {
        row(null, DAY);
        row(hanoi, DAY.plusDays(1));

        mockMvc.perform(get(API).param("from", DAY.toString()).param("to", DAY.plusDays(7).toString())
                        .param("officeId", hanoi.toString()).header("Authorization", an))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(2));
        add(an, hanoi, DAY.plusDays(2), "EVENT").andExpect(status().isForbidden());
    }

    private ResultActions add(String token, UUID officeId, LocalDate day, String kind) throws Exception {
        String office = officeId == null ? "null" : "\"" + officeId + "\"";
        return mockMvc.perform(post(API).header("Authorization", token).contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"officeId":%s,"day":"%s","kind":"%s","name":"Thử O1"}""".formatted(office, day, kind)));
    }

    private UUID row(UUID officeId, LocalDate day) {
        return jdbcTemplate.queryForObject("""
                insert into calendar_special_days (office_id, day, kind, name) values (?, ?, 'HOLIDAY', 'Thử')
                returning id""", UUID.class, officeId, day);
    }
}
