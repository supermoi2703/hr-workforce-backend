package com.hrmworkforce.backend.modules.skill.service;

import com.hrmworkforce.backend.common.exception.BusinessException;
import com.hrmworkforce.backend.common.exception.ErrorCode;
import com.hrmworkforce.backend.common.response.PageResponse;
import com.hrmworkforce.backend.common.security.CurrentUserProvider;
import com.hrmworkforce.backend.modules.audit.dto.AuditEvent;
import com.hrmworkforce.backend.modules.audit.enums.AuditAction;
import com.hrmworkforce.backend.modules.audit.enums.AuditTargetType;
import com.hrmworkforce.backend.modules.audit.service.AuditService;
import com.hrmworkforce.backend.modules.employee.dto.EmployeeSummary;
import com.hrmworkforce.backend.modules.employee.enums.EmployeeStatus;
import com.hrmworkforce.backend.modules.employee.service.EmployeeAvatarService;
import com.hrmworkforce.backend.modules.employee.service.EmployeeQueryService;
import com.hrmworkforce.backend.modules.skill.dto.request.ConfirmSkillRequest;
import com.hrmworkforce.backend.modules.skill.dto.request.DeclareSkillRequest;
import com.hrmworkforce.backend.modules.skill.dto.request.VerifySkillRequest;
import com.hrmworkforce.backend.modules.skill.dto.response.EmployeeSkillResponse;
import com.hrmworkforce.backend.modules.skill.dto.response.PendingSkillResponse;
import com.hrmworkforce.backend.modules.skill.dto.response.SkillVerifierStatusResponse;
import com.hrmworkforce.backend.modules.skill.entity.EmployeeSkill;
import com.hrmworkforce.backend.modules.skill.entity.Skill;
import com.hrmworkforce.backend.modules.skill.event.EmployeeSkillConfirmedEvent;
import com.hrmworkforce.backend.modules.skill.event.EmployeeSkillDeclaredEvent;
import com.hrmworkforce.backend.modules.skill.mapper.SkillMapper;
import com.hrmworkforce.backend.modules.skill.repository.EmployeeSkillRepository;
import com.hrmworkforce.backend.modules.skill.repository.SkillRepository;
import com.hrmworkforce.backend.modules.user.constant.PermissionCodes;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Clock;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Kỹ năng của nhân viên: tự khai (của mình), quản lý xác nhận / sửa (của cấp dưới), hàng chờ xác nhận.
 * Luật (chốt 31/10, README module mục 3):
 * <ul>
 *   <li>Tự khai kỹ năng mới chỉ với kỹ năng đang dùng; sửa / xóa kỹ năng đã khai thì được cả khi kỹ năng đã ngừng
 *       dùng.</li>
 *   <li>Nhân viên đổi mức tự khai → xóa xác nhận cũ (trừ khi mức mới đúng bằng mức đã chốt). Sửa số năm hoặc ghi chú
 *       → giữ xác nhận.</li>
 *   <li>Xác nhận / sửa của người khác: trong phạm vi {@link SkillVerifierScope} (cấp dưới trên sơ đồ, cộng phạm vi
 *       của {@code skill:verify}), không bao giờ cho chính mình.</li>
 *   <li>Chốt mức khác mức tự khai phải kèm ghi chú cho nhân viên (bổ sung 04/11).</li>
 * </ul>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class EmployeeSkillService {

    private final EmployeeSkillRepository employeeSkillRepository;
    private final SkillRepository skillRepository;
    private final EmployeeQueryService employeeQueryService;
    private final EmployeeAvatarService avatars;
    private final CurrentUserProvider currentUserProvider;
    private final SkillVerifierScope verifierScope;
    private final SkillMapper skillMapper;
    private final AuditService auditService;
    private final ApplicationEventPublisher eventPublisher;
    private final Clock clock;

    // ===== Của mình =====

    @Transactional(readOnly = true)
    public List<EmployeeSkillResponse> mine() {
        return list(currentUserProvider.requireEmployeeId());
    }

    /** Thêm hoặc sửa một kỹ năng của mình. Gửi lại đúng giá trị đang có thì không làm gì. */
    @Transactional
    public EmployeeSkillResponse declare(UUID skillId, DeclareSkillRequest request) {
        UUID employeeId = currentUserProvider.requireEmployeeId();
        Optional<EmployeeSkill> existing = employeeSkillRepository.findByEmployeeIdAndSkillId(employeeId, skillId);
        EmployeeSkill employeeSkill = existing.orElseGet(() -> newEmployeeSkill(employeeId, loadActiveSkill(skillId)));
        boolean isNew = existing.isEmpty();
        int level = request.level();
        Integer before = employeeSkill.getSelfLevel();
        boolean levelChanged = !Objects.equals(before, level);
        String note = blankToNull(request.note());
        if (!isNew && !levelChanged && sameNumber(employeeSkill.getYearsExperience(), request.yearsExperience())
                && Objects.equals(employeeSkill.getNote(), note)) {
            return withConfirmerName(employeeSkill);
        }

        employeeSkill.setSelfLevel(level);
        employeeSkill.setYearsExperience(request.yearsExperience());
        employeeSkill.setNote(note);
        if (employeeSkill.isConfirmed() && levelChanged && employeeSkill.getConfirmedLevel() != level) {
            employeeSkill.clearConfirmation();
        }
        EmployeeSkill saved = employeeSkillRepository.saveAndFlush(employeeSkill);
        log.info("Employee {} declared skill {} at level {}", employeeId, saved.getSkill().getCode(), level);
        auditService.record(event(AuditAction.EMPLOYEE_SKILL_DECLARED, saved)
                .meta("before", before).meta("after", level).meta("confirmed", saved.isConfirmed()));
        if (!saved.isConfirmed() && (isNew || levelChanged)) {
            eventPublisher.publishEvent(new EmployeeSkillDeclaredEvent(
                    employeeId, saved.getSkill().getId(), saved.getSkill().getCode(), level));
        }
        return withConfirmerName(saved);
    }

    @Transactional
    public void remove(UUID skillId) {
        UUID employeeId = currentUserProvider.requireEmployeeId();
        EmployeeSkill employeeSkill = loadEmployeeSkill(employeeId, skillId);
        employeeSkillRepository.delete(employeeSkill);
        log.info("Employee {} removed skill {}", employeeId, employeeSkill.getSkill().getCode());
        auditService.record(event(AuditAction.EMPLOYEE_SKILL_REMOVED, employeeSkill)
                .meta("before", employeeSkill.effectiveLevel()));
    }

    // ===== Của người khác =====

    /** Chính mình, người có {@code skill:read}, hoặc người được xác nhận cho nhân viên này. */
    @Transactional(readOnly = true)
    public List<EmployeeSkillResponse> listOf(UUID employeeId) {
        boolean self = currentUserProvider.employeeId().filter(employeeId::equals).isPresent();
        if (!self && !currentUserProvider.hasPermission(PermissionCodes.SKILL_READ)
                && !verifierScope.canVerify(employeeId)) {
            throw new BusinessException(ErrorCode.FORBIDDEN);
        }
        if (!employeeQueryService.exists(employeeId)) {
            throw new BusinessException(ErrorCode.RESOURCE_NOT_FOUND, "Employee not found");
        }
        return list(employeeId);
    }

    /**
     * Chốt đúng mức nhân viên tự khai, ghi chú không bắt buộc. Đã chốt đúng mức đó với cùng ghi chú thì không làm gì.
     *
     * @param request có thể null (gọi không có body)
     */
    @Transactional
    public EmployeeSkillResponse confirm(UUID employeeId, UUID skillId, ConfirmSkillRequest request) {
        requireVerifiableWorkingEmployee(employeeId);
        EmployeeSkill employeeSkill = loadEmployeeSkill(employeeId, skillId);
        if (employeeSkill.getSelfLevel() == null) {
            throw new BusinessException(ErrorCode.SKILL_NOT_SELF_DECLARED);
        }
        String note = blankToNull(request == null ? null : request.note());
        return verify(employeeSkill, employeeSkill.getSelfLevel(), note);
    }

    /**
     * Chốt một mức khác mức tự khai, hoặc thêm kỹ năng nhân viên chưa khai (chỉ kỹ năng đang dùng). Không đổi mức tự
     * khai, số năm, ghi chú của nhân viên. Mức chốt khác mức tự khai thì phải có ghi chú
     * ({@code SKILL_CONFIRM_NOTE_REQUIRED}): nhân viên cần biết vì sao.
     */
    @Transactional
    public EmployeeSkillResponse setLevel(UUID employeeId, UUID skillId, VerifySkillRequest request) {
        requireVerifiableWorkingEmployee(employeeId);
        EmployeeSkill employeeSkill = employeeSkillRepository.findByEmployeeIdAndSkillId(employeeId, skillId)
                .orElseGet(() -> newEmployeeSkill(employeeId, loadActiveSkill(skillId)));
        String note = blankToNull(request.note());
        Integer selfLevel = employeeSkill.getSelfLevel();
        if (selfLevel != null && selfLevel != request.level().intValue() && note == null) {
            throw new BusinessException(ErrorCode.SKILL_CONFIRM_NOTE_REQUIRED);
        }
        return verify(employeeSkill, request.level(), note);
    }

    /** Người đang đăng nhập có xác nhận được cho ai không (để hiện hàng chờ). */
    @Transactional(readOnly = true)
    public SkillVerifierStatusResponse verifierStatus() {
        return SkillVerifierStatusResponse.of(verifierScope.reach());
    }

    /** Kỹ năng chờ xác nhận của những người mình được xác nhận (đang làm việc), cũ nhất trước. */
    @Transactional(readOnly = true)
    public PageResponse<PendingSkillResponse> pending(Pageable pageable) {
        Set<UUID> candidates = new HashSet<>(verifierScope.verifiableEmployees()
                .orElseGet(employeeSkillRepository::employeeIdsWithPending));
        currentUserProvider.employeeId().ifPresent(candidates::remove);
        Map<UUID, EmployeeSummary> working = employeeQueryService.findByIds(candidates).stream()
                .filter(employee -> employee.status() != EmployeeStatus.TERMINATED)
                .collect(Collectors.toMap(EmployeeSummary::id, Function.identity()));
        if (working.isEmpty()) {
            return PageResponse.from(new PageImpl<>(List.of(), pageable, 0));
        }
        // Thứ tự cố định trong truy vấn (cũ nhất trước); bỏ sort của client
        Page<EmployeeSkill> page = employeeSkillRepository.findPending(working.keySet(),
                PageRequest.of(pageable.getPageNumber(), pageable.getPageSize()));
        // Một lần ký link ảnh cho người có tên trong trang này
        Map<UUID, String> avatarUrls = avatars.urlsOf(page.getContent().stream()
                .map(EmployeeSkill::getEmployeeId).distinct().toList());
        return PageResponse.from(page, employeeSkill -> {
            EmployeeSummary employee = working.get(employeeSkill.getEmployeeId());
            return new PendingSkillResponse(employee.id(), employee.employeeCode(), employee.fullName(),
                    skillMapper.toResponse(employeeSkill), avatarUrls.get(employee.id()));
        });
    }

    // ===== Nội bộ =====

    private List<EmployeeSkillResponse> list(UUID employeeId) {
        return withConfirmerNames(employeeSkillRepository.findAllOf(employeeId));
    }

    private EmployeeSkillResponse verify(EmployeeSkill employeeSkill, int level, String note) {
        if (Objects.equals(employeeSkill.getConfirmedLevel(), level)
                && Objects.equals(employeeSkill.getConfirmedNote(), note)) {
            return withConfirmerName(employeeSkill);
        }
        Integer before = employeeSkill.getConfirmedLevel();
        UUID confirmer = currentUserProvider.employeeId().orElse(null);
        employeeSkill.confirm(level, confirmer, clock.instant(), note);
        EmployeeSkill saved = employeeSkillRepository.saveAndFlush(employeeSkill);
        log.info("Skill {} of employee {} confirmed at level {}", saved.getSkill().getCode(),
                saved.getEmployeeId(), level);
        auditService.record(event(AuditAction.EMPLOYEE_SKILL_CONFIRMED, saved)
                .meta("selfLevel", saved.getSelfLevel()).meta("before", before).meta("after", level)
                .meta("note", note));
        eventPublisher.publishEvent(new EmployeeSkillConfirmedEvent(saved.getEmployeeId(), saved.getSkill().getId(),
                saved.getSkill().getCode(), saved.getSelfLevel(), level, confirmer, note));
        return withConfirmerName(saved);
    }

    private EmployeeSkillResponse withConfirmerName(EmployeeSkill employeeSkill) {
        return withConfirmerNames(List.of(employeeSkill)).getFirst();
    }

    /** Điền họ tên người xác nhận (một lần tra hồ sơ cho cả danh sách). */
    private List<EmployeeSkillResponse> withConfirmerNames(List<EmployeeSkill> employeeSkills) {
        Set<UUID> confirmerIds = employeeSkills.stream().map(EmployeeSkill::getConfirmedByEmployeeId)
                .filter(Objects::nonNull).collect(Collectors.toSet());
        Map<UUID, String> names = confirmerIds.isEmpty() ? Map.of()
                : employeeQueryService.findByIds(confirmerIds).stream()
                .collect(Collectors.toMap(EmployeeSummary::id, EmployeeSummary::fullName));
        return employeeSkills.stream()
                .map(employeeSkill -> {
                    UUID confirmer = employeeSkill.getConfirmedByEmployeeId();
                    // Map bất biến không nhận khóa null: chưa xác nhận thì không tra
                    return skillMapper.toResponse(employeeSkill)
                            .withConfirmedByName(confirmer == null ? null : names.get(confirmer));
                })
                .toList();
    }

    private void requireVerifiableWorkingEmployee(UUID employeeId) {
        verifierScope.requireCanVerify(employeeId);
        EmployeeSummary employee = employeeQueryService.findById(employeeId)
                .orElseThrow(() -> new BusinessException(ErrorCode.RESOURCE_NOT_FOUND, "Employee not found"));
        if (employee.status() == EmployeeStatus.TERMINATED) {
            throw new BusinessException(ErrorCode.EMPLOYEE_NOT_WORKING);
        }
    }

    private Skill loadActiveSkill(UUID skillId) {
        Skill skill = skillRepository.findById(skillId)
                .orElseThrow(() -> new BusinessException(ErrorCode.SKILL_NOT_FOUND));
        if (!skill.isActive()) {
            throw new BusinessException(ErrorCode.SKILL_INACTIVE);
        }
        return skill;
    }

    private EmployeeSkill loadEmployeeSkill(UUID employeeId, UUID skillId) {
        return employeeSkillRepository.findByEmployeeIdAndSkillId(employeeId, skillId)
                .orElseThrow(() -> new BusinessException(ErrorCode.EMPLOYEE_SKILL_NOT_FOUND));
    }

    private static EmployeeSkill newEmployeeSkill(UUID employeeId, Skill skill) {
        EmployeeSkill employeeSkill = new EmployeeSkill();
        employeeSkill.setEmployeeId(employeeId);
        employeeSkill.setSkill(skill);
        return employeeSkill;
    }

    /** 3 và 3.0 là một giá trị (BigDecimal.equals so cả scale). */
    private static boolean sameNumber(BigDecimal a, BigDecimal b) {
        return a == null ? b == null : b != null && a.compareTo(b) == 0;
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    private static AuditEvent event(AuditAction action, EmployeeSkill employeeSkill) {
        return AuditEvent.of(action)
                .target(AuditTargetType.EMPLOYEE, employeeSkill.getEmployeeId().toString(), null)
                .meta("skill", employeeSkill.getSkill().getCode());
    }
}
