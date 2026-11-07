package com.hrmworkforce.backend.modules.contract;

import com.hrmworkforce.backend.common.time.BusinessTime;
import com.hrmworkforce.backend.modules.user.constant.RoleCodes;
import com.hrmworkforce.backend.modules.user.entity.User;
import com.hrmworkforce.backend.modules.user.service.RolePermissionService;
import com.hrmworkforce.backend.support.AbstractIntegrationTest;
import com.hrmworkforce.backend.support.TestApprovalPeople;
import com.hrmworkforce.backend.support.TestTokens;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import tools.jackson.databind.json.JsonMapper;

import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/**
 * Hai HR cùng tạo hợp đồng trùng khoảng ngày cho một người: khóa theo nhân viên làm hai request chạy lần lượt, chỉ một
 * request thành công. KHÔNG @Transactional: hai request phải là hai transaction thật; dữ liệu "cc.*" dọn sau test.
 */
class ContractConcurrencyIntegrationTest extends AbstractIntegrationTest {

    @Autowired
    private TestApprovalPeople people;
    @Autowired
    private TestTokens tokens;
    @Autowired
    private RolePermissionService rolePermissionService;
    @Autowired
    private JdbcTemplate jdbcTemplate;
    @Autowired
    private JsonMapper jsonMapper;

    private UUID office;

    @AfterEach
    void cleanUp() {
        jdbcTemplate.update("""
                delete from contract_salaries where employee_id in
                (select id from employees where work_email like 'cc.%@test.com')
                """);
        jdbcTemplate.update("""
                delete from employment_contracts where employee_id in
                (select id from employees where work_email like 'cc.%@test.com')
                """);
        List<UUID> departmentIds = jdbcTemplate.queryForList(
                "select department_id from employees where work_email like 'cc.%@test.com'", UUID.class);
        List<UUID> positionIds = jdbcTemplate.queryForList(
                "select position_id from employees where work_email like 'cc.%@test.com'", UUID.class);
        jdbcTemplate.update("delete from users where email like 'cc.%@test.com'");
        jdbcTemplate.update("delete from employees where work_email like 'cc.%@test.com'");
        jdbcTemplate.update("delete from offices where id = ?", office);
        departmentIds.forEach(id -> jdbcTemplate.update("delete from departments where id = ?", id));
        positionIds.forEach(id -> jdbcTemplate.update("delete from positions where id = ?", id));
        rolePermissionService.evictAll();
    }

    @Test
    void onlyOneOfTwoOverlappingContractsIsCreated() throws Exception {
        office = UUID.randomUUID();
        User hr = people.person("cc.hr@test.com", RoleCodes.HR, office);
        User an = people.person("cc.an@test.com", RoleCodes.EMPLOYEE, office);
        LocalDate today = LocalDate.now(BusinessTime.ZONE);
        String bearer = tokens.bearer(hr);

        CountDownLatch start = new CountDownLatch(1);
        try (ExecutorService pool = Executors.newFixedThreadPool(2)) {
            List<Future<Integer>> results = List.of("CC-1", "CC-2").stream()
                    .map(number -> pool.submit(() -> {
                        start.await();
                        return mockMvc.perform(post("/api/contracts").header(HttpHeaders.AUTHORIZATION, bearer)
                                        .contentType(MediaType.APPLICATION_JSON)
                                        .content(jsonMapper.writeValueAsString(body(an, number, today))))
                                .andReturn().getResponse().getStatus();
                    }))
                    .toList();
            start.countDown();

            assertThat(List.of(results.get(0).get(), results.get(1).get())).containsExactlyInAnyOrder(201, 409);
        }
        assertThat(jdbcTemplate.queryForObject("select count(*) from employment_contracts where employee_id = ?",
                Integer.class, an.getEmployeeId())).isEqualTo(1);
    }

    private static Map<String, Object> body(User employee, String number, LocalDate start) {
        Map<String, Object> body = new HashMap<>();
        body.put("employeeId", employee.getEmployeeId());
        body.put("contractNumber", number);
        body.put("type", "INDEFINITE");
        body.put("startDate", start.toString());
        body.put("salary", Map.of("baseSalary", 20000000));
        return body;
    }
}
