package com.hrmworkforce.backend.modules.approval;

import com.hrmworkforce.backend.modules.approval.dto.ApprovalDtos.ApprovalSummary;
import com.hrmworkforce.backend.modules.approval.dto.StepSpec;
import com.hrmworkforce.backend.modules.approval.dto.SubmitApproval;
import com.hrmworkforce.backend.modules.approval.enums.ApprovalMode;
import com.hrmworkforce.backend.modules.approval.enums.ApproverRule;
import com.hrmworkforce.backend.modules.approval.service.ApprovalService;
import com.hrmworkforce.backend.modules.user.constant.RoleCodes;
import com.hrmworkforce.backend.modules.user.entity.User;
import com.hrmworkforce.backend.modules.user.repository.RoleRepository;
import com.hrmworkforce.backend.modules.user.repository.UserRepository;
import com.hrmworkforce.backend.modules.user.service.RolePermissionService;
import com.hrmworkforce.backend.support.AbstractIntegrationTest;
import com.hrmworkforce.backend.support.RecordingApprovalHandler;
import com.hrmworkforce.backend.support.TestApprovalPeople;
import com.hrmworkforce.backend.support.TestTokens;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.UUID;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** API /api/approvals. Yêu cầu được tạo bằng ApprovalService.submit (như module gốc làm). */
@Transactional
class ApprovalControllerIntegrationTest extends AbstractIntegrationTest {

    @Autowired
    private ApprovalService approvalService;
    @Autowired
    private TestApprovalPeople people;
    @Autowired
    private TestTokens tokens;
    @Autowired
    private RecordingApprovalHandler handler;
    @Autowired
    private RolePermissionService rolePermissionService;
    @Autowired
    private RoleRepository roleRepository;
    @Autowired
    private UserRepository userRepository;

    private User requester;
    private User lead;
    private User hr;
    private User outsider;
    private ApprovalSummary request;

    @BeforeEach
    void setUp() {
        handler.reset();
        rolePermissionService.evictAll();
        UUID office = UUID.randomUUID();
        requester = people.person("apa.requester@test.com", RoleCodes.EMPLOYEE, office);
        lead = people.person("apa.lead@test.com", RoleCodes.MANAGER, office);
        hr = people.person("apa.hr@test.com", RoleCodes.HR, office);
        outsider = people.person("apa.outsider@test.com", RoleCodes.EMPLOYEE, UUID.randomUUID());

        people.login(requester);
        request = approvalService.submit(new SubmitApproval(RecordingApprovalHandler.TYPE, UUID.randomUUID(),
                "Nghỉ phép 2 ngày", "Việc gia đình",
                List.of(StepSpec.specific("Lead", ApprovalMode.ANY, List.of(lead.getEmployeeId())),
                        StepSpec.of("Office HR", ApproverRule.OFFICE_HR)),
                List.of()));
        people.logout();
    }

    @AfterEach
    void tearDown() {
        people.logout();
        handler.reset();
        rolePermissionService.evictAll();
    }

    @Test
    void approverSeesRequestInInbox() throws Exception {
        mockMvc.perform(get("/api/approvals/inbox").header(HttpHeaders.AUTHORIZATION, tokens.bearer(lead)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.totalElements").value(1))
                .andExpect(jsonPath("$.data.content[0].id").value(request.id().toString()))
                .andExpect(jsonPath("$.data.content[0].title").value("Nghỉ phép 2 ngày"))
                .andExpect(jsonPath("$.data.content[0].currentStepName").value("Lead"))
                .andExpect(jsonPath("$.data.content[0].requesterName").value(requester.getDisplayName()));
        // HR chỉ tới lượt ở bước 2
        mockMvc.perform(get("/api/approvals/inbox").header(HttpHeaders.AUTHORIZATION, tokens.bearer(hr)))
                .andExpect(jsonPath("$.data.totalElements").value(0));
    }

    @Test
    void requesterSeesOwnRequestsAndTimeline() throws Exception {
        mockMvc.perform(get("/api/approvals/mine").header(HttpHeaders.AUTHORIZATION, tokens.bearer(requester)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.content[0].id").value(request.id().toString()));
        mockMvc.perform(get("/api/approvals/" + request.id())
                        .header(HttpHeaders.AUTHORIZATION, tokens.bearer(requester)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.steps.length()").value(2))
                .andExpect(jsonPath("$.data.request.requesterName").value(requester.getDisplayName()))
                .andExpect(jsonPath("$.data.steps[0].approvers[0].userId").value(lead.getId().toString()))
                .andExpect(jsonPath("$.data.steps[0].approvers[0].displayName").value(lead.getDisplayName()))
                .andExpect(jsonPath("$.data.steps[1].status").value("WAITING"))
                .andExpect(jsonPath("$.data.timeline[0].action").value("SUBMITTED"))
                .andExpect(jsonPath("$.data.timeline[0].actorName").value(requester.getDisplayName()))
                // Bước bắt đầu là việc của hệ thống: không có người thực hiện, không có tên
                .andExpect(jsonPath("$.data.timeline[1].action").value("STEP_STARTED"))
                .andExpect(jsonPath("$.data.timeline[1].actorName").doesNotExist());
    }

    @Test
    void decisionResultCarriesRequesterName() throws Exception {
        mockMvc.perform(post("/api/approvals/" + request.id() + "/approve")
                        .header(HttpHeaders.AUTHORIZATION, tokens.bearer(lead))
                        .contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.requesterName").value(requester.getDisplayName()));
    }

    @Test
    void outsiderGets404AndHrWithReadAllCanView() throws Exception {
        mockMvc.perform(get("/api/approvals/" + request.id())
                        .header(HttpHeaders.AUTHORIZATION, tokens.bearer(outsider)))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("APPROVAL_NOT_FOUND"));
        mockMvc.perform(get("/api/approvals/" + request.id()).header(HttpHeaders.AUTHORIZATION, tokens.bearer(hr)))
                .andExpect(status().isOk());
    }

    @Test
    void listingAllRequiresReadAll() throws Exception {
        mockMvc.perform(get("/api/approvals").header(HttpHeaders.AUTHORIZATION, tokens.bearer(requester)))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/approvals").param("status", "PENDING")
                        .header(HttpHeaders.AUTHORIZATION, tokens.bearer(hr)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.content[0].id").value(request.id().toString()));
    }

    @Test
    void readAllIsLimitedToTheHrDataScope() throws Exception {
        User otherOfficeHr = people.person("apa.hr.other@test.com", RoleCodes.HR, UUID.randomUUID());
        User companyHr = people.person("apa.hr.company@test.com", RoleCodes.HR, UUID.randomUUID());
        companyHr.addRole(roleRepository.findByCode("HR_COMPANY").orElseThrow());
        userRepository.saveAndFlush(companyHr);

        // HR văn phòng khác: không thấy trong danh sách, xem chi tiết như không tồn tại
        mockMvc.perform(get("/api/approvals").header(HttpHeaders.AUTHORIZATION, tokens.bearer(otherOfficeHr)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.totalElements").value(0));
        mockMvc.perform(get("/api/approvals/" + request.id())
                        .header(HttpHeaders.AUTHORIZATION, tokens.bearer(otherOfficeHr)))
                .andExpect(status().isNotFound());

        // HR toàn công ty (HR + HR_COMPANY): thấy đơn của mọi văn phòng
        mockMvc.perform(get("/api/approvals").header(HttpHeaders.AUTHORIZATION, tokens.bearer(companyHr)))
                .andExpect(jsonPath("$.data.content[0].id").value(request.id().toString()));
        mockMvc.perform(get("/api/approvals/" + request.id())
                        .header(HttpHeaders.AUTHORIZATION, tokens.bearer(companyHr)))
                .andExpect(status().isOk());
    }

    @Test
    void approveMovesToNextStep() throws Exception {
        mockMvc.perform(post("/api/approvals/" + request.id() + "/approve")
                        .header(HttpHeaders.AUTHORIZATION, tokens.bearer(lead))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"comment\":\"OK\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("PENDING"))
                .andExpect(jsonPath("$.data.currentStepNo").value(2));
        // không có body vẫn duyệt được
        mockMvc.perform(post("/api/approvals/" + request.id() + "/approve")
                        .header(HttpHeaders.AUTHORIZATION, tokens.bearer(hr)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("APPROVED"));
    }

    @Test
    void rejectRequiresAReason() throws Exception {
        mockMvc.perform(post("/api/approvals/" + request.id() + "/reject")
                        .header(HttpHeaders.AUTHORIZATION, tokens.bearer(lead))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"comment\":\"  \"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
        mockMvc.perform(post("/api/approvals/" + request.id() + "/reject")
                        .header(HttpHeaders.AUTHORIZATION, tokens.bearer(lead))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"comment\":\"Dự án đang gấp\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("REJECTED"));
    }

    @Test
    void onlyRequesterCanWithdraw() throws Exception {
        mockMvc.perform(post("/api/approvals/" + request.id() + "/withdraw")
                        .header(HttpHeaders.AUTHORIZATION, tokens.bearer(lead)))
                .andExpect(status().isForbidden());
        mockMvc.perform(post("/api/approvals/" + request.id() + "/withdraw")
                        .header(HttpHeaders.AUTHORIZATION, tokens.bearer(requester))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reason\":\"Đổi kế hoạch\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("WITHDRAWN"));
    }

    @Test
    void notCurrentApproverGets403() throws Exception {
        mockMvc.perform(post("/api/approvals/" + request.id() + "/approve")
                        .header(HttpHeaders.AUTHORIZATION, tokens.bearer(hr)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("NOT_CURRENT_APPROVER"));
    }
}
