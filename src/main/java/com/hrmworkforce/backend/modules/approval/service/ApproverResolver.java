package com.hrmworkforce.backend.modules.approval.service;

import com.hrmworkforce.backend.modules.approval.entity.ApprovalStep;
import com.hrmworkforce.backend.modules.approval.enums.ApprovalMode;
import com.hrmworkforce.backend.modules.approval.enums.ApproverAssignment;
import com.hrmworkforce.backend.modules.approval.spi.OrgDirectory;
import com.hrmworkforce.backend.modules.employee.dto.EmployeeSummary;
import com.hrmworkforce.backend.modules.employee.service.EmployeeQueryService;
import com.hrmworkforce.backend.modules.user.constant.RoleCodes;
import com.hrmworkforce.backend.modules.user.dto.ActiveAccount;
import com.hrmworkforce.backend.modules.user.service.UserDirectoryService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Supplier;
import java.util.stream.Collectors;

/**
 * Tìm người duyệt cho một bước lúc bước bắt đầu. KHÔNG BAO GIỜ để người tạo tự duyệt:
 * <ol>
 *     <li>Người tạo nằm trong danh sách: bước khai báo {@code requesterCountsAsApproval} → giữ người tạo với quyết định
 *     APPROVED sẵn (REQUESTER_PRE_APPROVED); không khai báo → bỏ người tạo, và nếu bước là ALL hoặc không còn ai thì
 *     chỗ của họ được thay bằng cấp trên (ESCALATED_REQUESTER_IS_APPROVER).</li>
 *     <li>Quy tắc không tìm được ai → đẩy lên cấp trên (ESCALATED_NO_APPROVER).</li>
 * </ol>
 * Chuỗi đẩy lên: quản lý của người tạo → trưởng phòng → HR cùng văn phòng → HR toàn công ty → ADMIN; luôn bỏ qua
 * người tạo và người đã có trong bước, lấy mức ĐẦU TIÊN có người (cả mức đó cùng nhận, một người duyệt là đủ).
 */
@Component
@RequiredArgsConstructor
public class ApproverResolver {

    private final OrgDirectory orgDirectory;
    private final UserDirectoryService userDirectory;
    private final EmployeeQueryService employeeQueryService;

    /** Người tạo yêu cầu (snapshot lúc gửi). employeeId / officeId null với tài khoản không có hồ sơ. */
    public record Requester(UUID userId, UUID employeeId, UUID officeId) {
    }

    public record Assigned(UUID userId, UUID employeeId, ApproverAssignment assignment) {
    }

    public List<Assigned> resolve(ApprovalStep step, Requester requester) {
        List<ActiveAccount> candidates = byRule(step, requester);
        boolean requesterIncluded = candidates.stream().anyMatch(a -> a.userId().equals(requester.userId()));
        List<ActiveAccount> others = candidates.stream()
                .filter(a -> !a.userId().equals(requester.userId()))
                .toList();

        List<Assigned> result = new ArrayList<>();
        if (requesterIncluded && step.isRequesterCountsAsApproval()) {
            result.add(new Assigned(requester.userId(), requester.employeeId(),
                    ApproverAssignment.REQUESTER_PRE_APPROVED));
        }
        others.forEach(a -> result.add(new Assigned(a.userId(), a.employeeId(), ApproverAssignment.RULE)));

        if (requesterIncluded && !step.isRequesterCountsAsApproval()
                && (step.getMode() == ApprovalMode.ALL || others.isEmpty())) {
            result.addAll(escalate(requester, result, ApproverAssignment.ESCALATED_REQUESTER_IS_APPROVER));
        } else if (candidates.isEmpty()) {
            result.addAll(escalate(requester, result, ApproverAssignment.ESCALATED_NO_APPROVER));
        }
        return result;
    }

    private List<ActiveAccount> byRule(ApprovalStep step, Requester requester) {
        List<ActiveAccount> accounts = switch (step.getRule()) {
            case DIRECT_MANAGER -> accountsOf(managerOf(requester));
            case DEPARTMENT_HEAD -> accountsOf(departmentHeadOf(requester));
            case OFFICE_HR -> officeHr(requester.officeId());
            case SPECIFIC -> step.getSpecificEmployeeIds() == null ? List.of()
                    : userDirectory.activeAccountsOfEmployees(Arrays.asList(step.getSpecificEmployeeIds()));
        };
        return distinct(accounts);
    }

    private List<Assigned> escalate(Requester requester, List<Assigned> alreadyAssigned,
                                    ApproverAssignment assignment) {
        Set<UUID> excluded = alreadyAssigned.stream().map(Assigned::userId).collect(Collectors.toSet());
        excluded.add(requester.userId());
        List<Supplier<List<ActiveAccount>>> levels = List.of(
                () -> accountsOf(managerOf(requester)),
                () -> accountsOf(departmentHeadOf(requester)),
                () -> officeHr(requester.officeId()),
                () -> userDirectory.activeAccountsWithRole(RoleCodes.HR),
                () -> userDirectory.activeAccountsWithRole(RoleCodes.ADMIN));
        for (Supplier<List<ActiveAccount>> level : levels) {
            List<ActiveAccount> found = distinct(level.get()).stream()
                    .filter(a -> !excluded.contains(a.userId()))
                    .toList();
            if (!found.isEmpty()) {
                return found.stream().map(a -> new Assigned(a.userId(), a.employeeId(), assignment)).toList();
            }
        }
        // Luôn có ít nhất một ADMIN đang hoạt động; tới đây là lỗi cấu hình
        throw new IllegalStateException("No approver available, not even an active ADMIN");
    }

    private Optional<UUID> managerOf(Requester requester) {
        return requester.employeeId() == null ? Optional.empty() : orgDirectory.managerOf(requester.employeeId());
    }

    private Optional<UUID> departmentHeadOf(Requester requester) {
        return requester.employeeId() == null ? Optional.empty()
                : orgDirectory.departmentHeadOf(requester.employeeId());
    }

    private List<ActiveAccount> accountsOf(Optional<UUID> employeeId) {
        return employeeId.map(id -> userDirectory.activeAccountsOfEmployees(List.of(id))).orElse(List.of());
    }

    /** HR đang hoạt động có hồ sơ thuộc văn phòng này. */
    private List<ActiveAccount> officeHr(UUID officeId) {
        if (officeId == null) {
            return List.of();
        }
        List<ActiveAccount> hr = userDirectory.activeAccountsWithRole(RoleCodes.HR).stream()
                .filter(a -> a.employeeId() != null)
                .toList();
        Set<UUID> inOffice = employeeQueryService.findByIds(hr.stream().map(ActiveAccount::employeeId).toList())
                .stream()
                .filter(e -> officeId.equals(e.officeId()))
                .map(EmployeeSummary::id)
                .collect(Collectors.toSet());
        return hr.stream().filter(a -> inOffice.contains(a.employeeId())).toList();
    }

    private static List<ActiveAccount> distinct(List<ActiveAccount> accounts) {
        Map<UUID, ActiveAccount> byUser = new LinkedHashMap<>();
        accounts.stream().filter(Objects::nonNull).forEach(a -> byUser.putIfAbsent(a.userId(), a));
        return List.copyOf(byUser.values());
    }
}
