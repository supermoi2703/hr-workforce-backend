package com.hrmworkforce.backend.modules.approval.service;

import com.hrmworkforce.backend.modules.approval.entity.ApprovalRequest;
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
import java.util.Collection;
import java.util.HashSet;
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
 * Tìm người duyệt cho một bước lúc bước bắt đầu (hoặc lúc giao lại). Quy tắc DIRECT_MANAGER / DEPARTMENT_HEAD /
 * OFFICE_HR và chuỗi đẩy lên tính theo NGƯỜI ĐƯỢC ĐỀ XUẤT (subject; = người tạo nếu module không truyền).
 * KHÔNG BAO GIỜ để người tạo tự duyệt, cũng không để người được đề xuất duyệt đơn về chính mình:
 * <ol>
 *     <li>Người tạo nằm trong danh sách: bước khai báo {@code requesterCountsAsApproval} → giữ người tạo với quyết định
 *     APPROVED sẵn (REQUESTER_PRE_APPROVED); không khai báo → bỏ người tạo, và nếu bước là ALL hoặc không còn ai thì
 *     chỗ của họ được thay bằng cấp trên (ESCALATED_REQUESTER_IS_APPROVER).</li>
 *     <li>Người tạo giữ nhiều ghế SPECIFIC (vd vừa là trưởng phòng của nhân viên vừa là PM): đơn về người khác → một
 *     lần đồng ý sẵn tính cho mọi ghế (cho qua, ghi số ghế); đơn về chính người tạo → đồng ý sẵn chỉ tính một ghế, các
 *     ghế còn lại đẩy lên cấp trên của họ.</li>
 *     <li>Người được đề xuất (khác người tạo) nằm trong danh sách → bỏ ra; bước ALL hoặc không còn ai thì đẩy lên
 *     (ESCALATED_SUBJECT_IS_APPROVER).</li>
 *     <li>Quy tắc không tìm được ai, hoặc bước ALL có ghế chỉ định không có tài khoản đang hoạt động (không bỏ ghế)
 *     → đẩy lên cấp trên (ESCALATED_NO_APPROVER).</li>
 * </ol>
 * Chuỗi đẩy lên: quản lý của người được đề xuất → trưởng phòng của họ → HR văn phòng của họ → HR bất kỳ → ADMIN; luôn
 * bỏ qua người tạo, người được đề xuất và người đã có trong bước, lấy mức ĐẦU TIÊN có người (cả mức đó cùng nhận, một
 * người duyệt là đủ). Mỗi bước có tối đa một nhóm đẩy lên.
 */
@Component
@RequiredArgsConstructor
public class ApproverResolver {

    private final OrgDirectory orgDirectory;
    private final UserDirectoryService userDirectory;
    private final EmployeeQueryService employeeQueryService;

    /**
     * Các bên của một yêu cầu (snapshot lúc gửi). Employee id / officeId null với tài khoản không có hồ sơ.
     *
     * @param subjectEmployeeId người được đề xuất; null = người tạo
     * @param subjectOfficeId   văn phòng của người được đề xuất (approval_requests.office_id)
     */
    public record Parties(UUID requesterUserId, UUID requesterEmployeeId, UUID subjectEmployeeId,
                          UUID subjectOfficeId) {

        static Parties of(ApprovalRequest request) {
            return new Parties(request.getRequesterUserId(), request.getRequesterEmployeeId(),
                    request.getSubjectEmployeeId(), request.getOfficeId());
        }

        /** Người được đề xuất là người tạo (đơn nghỉ, đổi giờ...). */
        boolean subjectIsRequester() {
            return subjectEmployeeId == null || subjectEmployeeId.equals(requesterEmployeeId);
        }

        /** Người tìm cấp trên: người được đề xuất, không có thì người tạo. */
        UUID subject() {
            return subjectEmployeeId != null ? subjectEmployeeId : requesterEmployeeId;
        }
    }

    /** @param seats số ghế SPECIFIC người này giữ (> 1 khi một người giữ nhiều ghế) */
    public record Assigned(UUID userId, UUID employeeId, ApproverAssignment assignment, int seats) {

        Assigned(UUID userId, UUID employeeId, ApproverAssignment assignment) {
            this(userId, employeeId, assignment, 1);
        }
    }

    /** Ứng viên theo quy tắc; missingSeat = có ghế SPECIFIC không tìm được tài khoản đang hoạt động. */
    private record Candidates(List<ActiveAccount> accounts, boolean missingSeat) {
    }

    public List<Assigned> resolve(ApprovalStep step, Parties parties) {
        Candidates candidates = byRule(step, parties);
        List<ActiveAccount> accounts = candidates.accounts();
        boolean requesterIncluded = accounts.stream().anyMatch(a -> a.userId().equals(parties.requesterUserId()));
        boolean subjectIncluded = !parties.subjectIsRequester()
                && accounts.stream().anyMatch(a -> parties.subjectEmployeeId().equals(a.employeeId()));
        List<ActiveAccount> others = accounts.stream()
                .filter(a -> !a.userId().equals(parties.requesterUserId()))
                .filter(a -> parties.subjectIsRequester() || !parties.subjectEmployeeId().equals(a.employeeId()))
                .toList();
        int requesterSeats = requesterSeats(step, parties);
        boolean preApproved = requesterIncluded && step.isRequesterCountsAsApproval();
        boolean allMode = step.getMode() == ApprovalMode.ALL;

        List<Assigned> result = new ArrayList<>();
        if (preApproved) {
            result.add(new Assigned(parties.requesterUserId(), parties.requesterEmployeeId(),
                    ApproverAssignment.REQUESTER_PRE_APPROVED, requesterSeats));
        }
        others.forEach(a -> result.add(new Assigned(a.userId(), a.employeeId(), ApproverAssignment.RULE)));

        Optional<ApproverAssignment> escalation = Optional.empty();
        if (requesterIncluded && !preApproved && (allMode || others.isEmpty())) {
            escalation = Optional.of(ApproverAssignment.ESCALATED_REQUESTER_IS_APPROVER);
        } else if (preApproved && parties.subjectIsRequester() && requesterSeats > 1) {
            // Đơn về chính người tạo: đồng ý sẵn chỉ tính một ghế, ghế còn lại do cấp trên của họ giữ
            escalation = Optional.of(ApproverAssignment.ESCALATED_REQUESTER_IS_APPROVER);
        } else if (subjectIncluded && (allMode || result.isEmpty())) {
            escalation = Optional.of(ApproverAssignment.ESCALATED_SUBJECT_IS_APPROVER);
        } else if (accounts.isEmpty() || (allMode && candidates.missingSeat())) {
            escalation = Optional.of(ApproverAssignment.ESCALATED_NO_APPROVER);
        }
        escalation.ifPresent(reason -> result.addAll(escalate(parties, assignedUserIds(result), reason)));
        return result;
    }

    /**
     * Nhóm cấp trên theo chuỗi đẩy lên, bỏ qua {@code excludedUserIds}, người tạo và người được đề xuất. Dùng khi giao
     * lại mà bước không còn ai phải quyết định.
     */
    public List<Assigned> escalate(Parties parties, Collection<UUID> excludedUserIds, ApproverAssignment assignment) {
        Set<UUID> excluded = new HashSet<>(excludedUserIds);
        excluded.add(parties.requesterUserId());
        UUID subject = parties.subject();
        List<Supplier<List<ActiveAccount>>> levels = List.of(
                () -> accountsOf(managerOf(subject)),
                () -> accountsOf(departmentHeadOf(subject)),
                () -> officeHr(parties.subjectOfficeId()),
                () -> userDirectory.activeAccountsWithRole(RoleCodes.HR),
                () -> userDirectory.activeAccountsWithRole(RoleCodes.ADMIN));
        for (Supplier<List<ActiveAccount>> level : levels) {
            List<ActiveAccount> found = distinct(level.get()).stream()
                    .filter(a -> !excluded.contains(a.userId()))
                    .filter(a -> subject == null || !subject.equals(a.employeeId()))
                    .toList();
            if (!found.isEmpty()) {
                return found.stream().map(a -> new Assigned(a.userId(), a.employeeId(), assignment)).toList();
            }
        }
        // Luôn có ít nhất một ADMIN đang hoạt động; tới đây là lỗi cấu hình
        throw new IllegalStateException("No approver available, not even an active ADMIN");
    }

    private Candidates byRule(ApprovalStep step, Parties parties) {
        UUID subject = parties.subject();
        return switch (step.getRule()) {
            case DIRECT_MANAGER -> new Candidates(distinct(accountsOf(managerOf(subject))), false);
            case DEPARTMENT_HEAD -> new Candidates(distinct(accountsOf(departmentHeadOf(subject))), false);
            case OFFICE_HR -> new Candidates(distinct(officeHr(parties.subjectOfficeId())), false);
            case SPECIFIC -> specific(step);
        };
    }

    /** Mỗi id chỉ định là một ghế; ghế không có tài khoản đang hoạt động được đánh dấu để không bị bỏ lặng lẽ. */
    private Candidates specific(ApprovalStep step) {
        if (step.getSpecificEmployeeIds() == null) {
            return new Candidates(List.of(), false);
        }
        List<UUID> seats = Arrays.stream(step.getSpecificEmployeeIds()).distinct().toList();
        List<ActiveAccount> accounts = distinct(userDirectory.activeAccountsOfEmployees(seats));
        Set<UUID> covered = accounts.stream().map(ActiveAccount::employeeId).collect(Collectors.toSet());
        return new Candidates(accounts, !covered.containsAll(seats));
    }

    /** Số ghế SPECIFIC người tạo giữ (đếm trước khi gộp trùng). */
    private static int requesterSeats(ApprovalStep step, Parties parties) {
        if (step.getSpecificEmployeeIds() == null || parties.requesterEmployeeId() == null) {
            return 1;
        }
        long seats = Arrays.stream(step.getSpecificEmployeeIds())
                .filter(parties.requesterEmployeeId()::equals)
                .count();
        return (int) Math.max(1, seats);
    }

    private static Set<UUID> assignedUserIds(List<Assigned> assigned) {
        return assigned.stream().map(Assigned::userId).collect(Collectors.toSet());
    }

    private Optional<UUID> managerOf(UUID employeeId) {
        return employeeId == null ? Optional.empty() : orgDirectory.managerOf(employeeId);
    }

    private Optional<UUID> departmentHeadOf(UUID employeeId) {
        return employeeId == null ? Optional.empty() : orgDirectory.departmentHeadOf(employeeId);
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
