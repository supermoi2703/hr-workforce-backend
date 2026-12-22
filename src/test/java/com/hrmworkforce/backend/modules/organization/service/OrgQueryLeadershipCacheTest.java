package com.hrmworkforce.backend.modules.organization.service;

import com.hrmworkforce.backend.modules.organization.repository.DepartmentRepository;
import com.hrmworkforce.backend.modules.organization.repository.OfficeRepository;
import com.hrmworkforce.backend.modules.organization.repository.TeamRepository;
import com.hrmworkforce.backend.modules.user.service.UserDirectoryService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/*
 * Trưởng đơn vị chỉ đọc DB một lần trong một request GET; request ghi và code ngoài request vẫn đọc lại mỗi lần.
 */
class OrgQueryLeadershipCacheTest {

    private DepartmentRepository departments;
    private TeamRepository teams;
    private OrgQueryServiceImpl service;

    @BeforeEach
    void setUp() {
        departments = mock(DepartmentRepository.class);
        teams = mock(TeamRepository.class);
        WorkingEmployees employees = mock(WorkingEmployees.class);
        when(departments.findAll()).thenReturn(List.of());
        when(teams.findAll()).thenReturn(List.of());
        when(employees.findAll(org.mockito.ArgumentMatchers.anyCollection())).thenReturn(List.of());
        service = new OrgQueryServiceImpl(departments, teams, mock(OfficeRepository.class), mock(OrgUnitLookup.class),
                employees, mock(UserDirectoryService.class));
    }

    @AfterEach
    void clearRequest() {
        RequestContextHolder.resetRequestAttributes();
    }

    @Test
    void readsOrgOnceInsideOneGetRequest() {
        bindRequest("GET");

        service.directorId();
        service.departmentsHeadedBy(UUID.randomUUID());
        assertThat(service.directorId()).isEmpty();

        verify(departments, times(1)).findAll();
        verify(teams, times(1)).findAll();
    }

    @Test
    void eachGetRequestReadsAgain() {
        bindRequest("GET");
        service.directorId();
        bindRequest("GET");
        service.directorId();

        verify(departments, times(2)).findAll();
    }

    @Test
    void writeRequestsAndCodeOutsideRequestsAlwaysRead() {
        bindRequest("POST");
        service.directorId();
        service.directorId();
        RequestContextHolder.resetRequestAttributes();
        service.directorId();

        verify(departments, times(3)).findAll();
    }

    private static void bindRequest(String method) {
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(new MockHttpServletRequest(method, "/api/x")));
    }
}
