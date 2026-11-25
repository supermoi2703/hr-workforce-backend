package com.hrmworkforce.backend.modules.payroll.controller;

import com.hrmworkforce.backend.modules.user.constant.RoleCodes;
import com.hrmworkforce.backend.modules.user.entity.User;
import com.hrmworkforce.backend.modules.user.repository.RoleRepository;
import com.hrmworkforce.backend.modules.user.repository.UserRepository;
import com.hrmworkforce.backend.modules.user.service.RolePermissionService;
import com.hrmworkforce.backend.support.AbstractIntegrationTest;
import com.hrmworkforce.backend.support.TestApprovalPeople;
import com.hrmworkforce.backend.support.TestTokens;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

import java.time.YearMonth;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/*
 Kịch bản rút từ đặc tả M-L8 (thông báo trong app PAYSLIP_PUBLISHED khi phát hành kỳ):
  PN-01 phát hành kỳ (APPROVED -> PUBLISHED): mỗi nhân viên có phiếu nhận đúng một thông báo PAYSLIP_PUBLISHED, link
        /payslips, params có period và complaintDeadline và không có số tiền; người không có phiếu (nhân viên, quản lý,
        HR) không nhận
  PN-02 phát hành bị từ chối (EMPLOYEE gọi, 403): không có thông báo nào
 Test chạy trong giao dịch rollback; thông báo ghi cùng giao dịch với việc phát hành.
 */
@Transactional
class PayslipPublishedNotificationIntegrationTest extends AbstractIntegrationTest {

    private static final YearMonth MONTH = YearMonth.of(2026, 10);
    private static final String BASE = "/api/payroll/periods/2026-10";

    @Autowired
    private TestApprovalPeople people;
    @Autowired
    private TestTokens tokens;
    @Autowired
    private RolePermissionService rolePermissionService;
    @Autowired
    private RoleRepository roleRepository;
    @Autowired
    private UserRepository userRepository;
    @Autowired
    private JdbcTemplate jdbc;
    @PersistenceContext
    private EntityManager entityManager;

    private UUID office;
    private UUID periodId;
    private User emp;
    private User other;
    private User outsider;
    private User mgr;
    private User hrc;

    @BeforeEach
    void setUp() {
        rolePermissionService.evictAll();
        String tag = UUID.randomUUID().toString().substring(0, 8);
        office = UUID.randomUUID();
        emp = people.person("pn.emp." + tag + "@test.com", RoleCodes.EMPLOYEE, office);
        other = people.person("pn.other." + tag + "@test.com", RoleCodes.EMPLOYEE, office);
        outsider = people.person("pn.out." + tag + "@test.com", RoleCodes.EMPLOYEE, office);
        mgr = people.person("pn.mgr." + tag + "@test.com", RoleCodes.MANAGER, office);
        hrc = people.person("pn.hrc." + tag + "@test.com", RoleCodes.HR, office);
        hrc.addRole(roleRepository.findByCode("HR_COMPANY").orElseThrow());
        hrc = userRepository.saveAndFlush(hrc);

        jdbc.update("""
                insert into payroll_periods (period_month, start_date, end_date, status, locked_at, locked_by,
                    calculated_at, calculated_by, approved_at, approved_by)
                values (?, ?, ?, 'APPROVED', now(), ?, now(), ?, now(), ?)
                """, MONTH.atDay(1), MONTH.atDay(1), MONTH.atEndOfMonth(), hrc.getId(), hrc.getId(), hrc.getId());
        periodId = jdbc.queryForObject("select id from payroll_periods where period_month = ?", UUID.class,
                MONTH.atDay(1));
        for (User user : List.of(emp, other)) {
            jdbc.update("""
                    insert into payslips (period_id, employee_id, office_id, standard_days, paid_days, gross, net,
                        calculated_at) values (?, ?, ?, 22, 22, 20000000, 18000000, now())
                    """, periodId, user.getEmployeeId(), office);
        }
        entityManager.clear();
    }

    @AfterEach
    void tearDown() {
        people.logout();
        rolePermissionService.evictAll();
    }

    @Test
    @DisplayName("W10-05 publish notification contains a link and the payslip still checks its owner")
    void pn01_publishNotifiesEveryoneWithAPayslip() throws Exception {
        mockMvc.perform(post(BASE + "/publish").header(HttpHeaders.AUTHORIZATION, tokens.bearer(hrc)))
                .andExpect(status().isOk());
        entityManager.flush();

        List<Map<String, Object>> rows = jdbc.queryForList(
                "select recipient_user_id, link, params::text as params from notifications where type = 'PAYSLIP_PUBLISHED'");
        assertThat(rows).extracting(r -> r.get("recipient_user_id")).containsExactlyInAnyOrder(emp.getId(),
                other.getId());
        String deadline = jdbc.queryForObject("select complaint_deadline::text from payroll_periods where id = ?",
                String.class, periodId);
        assertThat(rows).allSatisfy(r -> {
            assertThat(r.get("link")).isEqualTo("/payslips");
            String params = (String) r.get("params");
            assertThat(params).contains("2026-10").contains(deadline).contains("\"period\"")
                    .contains("\"complaintDeadline\"");
            assertThat(params).doesNotContain("20000000").doesNotContain("18000000").doesNotContain("gross")
                    .doesNotContain("net");
        });
        assertThat(rows).extracting(r -> r.get("recipient_user_id")).doesNotContain(outsider.getId(), mgr.getId(),
                hrc.getId());
        String api = "/api/payroll/me/payslips/2026-10";
        mockMvc.perform(get(api).header(HttpHeaders.AUTHORIZATION, tokens.bearer(emp)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.payslip.employeeId").value(emp.getEmployeeId().toString()));
        mockMvc.perform(get(api).header(HttpHeaders.AUTHORIZATION, tokens.bearer(outsider)))
                .andExpect(status().isNotFound());
    }

    @Test
    void pn02_rejectedPublishNotifiesNobody() throws Exception {
        mockMvc.perform(post(BASE + "/publish").header(HttpHeaders.AUTHORIZATION, tokens.bearer(emp)))
                .andExpect(status().isForbidden());
        entityManager.flush();

        assertThat(jdbc.queryForObject("select count(*) from notifications where type = 'PAYSLIP_PUBLISHED'",
                Integer.class)).isZero();
    }
}
