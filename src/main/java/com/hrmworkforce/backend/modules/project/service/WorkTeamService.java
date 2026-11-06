package com.hrmworkforce.backend.modules.project.service;

import com.hrmworkforce.backend.common.exception.BusinessException;
import com.hrmworkforce.backend.common.exception.ErrorCode;
import com.hrmworkforce.backend.common.security.CurrentUserProvider;
import com.hrmworkforce.backend.modules.project.dto.ProjectDtos.Person;
import com.hrmworkforce.backend.modules.project.dto.ProjectDtos.WorkTeamDetail;
import com.hrmworkforce.backend.modules.project.dto.ProjectDtos.WorkTeamRequest;
import com.hrmworkforce.backend.modules.project.dto.ProjectDtos.WorkTeamResponse;
import com.hrmworkforce.backend.modules.project.entity.WorkTeam;
import com.hrmworkforce.backend.modules.project.entity.WorkTeamMember;
import com.hrmworkforce.backend.modules.project.repository.WorkTeamMemberRepository;
import com.hrmworkforce.backend.modules.project.repository.WorkTeamRepository;
import com.hrmworkforce.backend.modules.user.constant.PermissionCodes;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

/*
 Đội dự án: nhóm người làm việc cùng nhau, liên phòng ban, một người thuộc nhiều đội. Khác team tổ chức: không ảnh
 hưởng tới sếp trực tiếp hay luồng duyệt.
 */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class WorkTeamService {

    private final WorkTeamRepository teamRepository;
    private final WorkTeamMemberRepository memberRepository;
    private final ProjectPeople people;
    private final CurrentUserProvider currentUser;

    public List<WorkTeamResponse> list(String q) {
        List<WorkTeam> teams = teamRepository.search(pattern(q));
        List<UUID> ids = teams.stream().map(WorkTeam::getId).toList();
        Map<UUID, Long> counts = ids.isEmpty() ? Map.of() : memberRepository.findByWorkTeamIdIn(ids).stream()
                .collect(Collectors.groupingBy(WorkTeamMember::getWorkTeamId, Collectors.counting()));
        Map<UUID, Person> leads = people.of(teams.stream().map(WorkTeam::getLeadEmployeeId).toList());
        return teams.stream().map(t -> response(t, counts.getOrDefault(t.getId(), 0L).intValue(),
                leads.get(t.getLeadEmployeeId()))).toList();
    }

    public WorkTeamDetail get(UUID id) {
        return detail(load(id));
    }

    @Transactional
    public WorkTeamDetail create(WorkTeamRequest request) {
        if (teamRepository.existsByCode(request.code())) {
            throw new BusinessException(ErrorCode.WORK_TEAM_CODE_EXISTS);
        }
        WorkTeam team = new WorkTeam();
        team.setCode(request.code());
        team.setOwnerEmployeeId(currentUser.employeeId().orElse(null));
        apply(team, request);
        teamRepository.saveAndFlush(team);
        addLeadAsMember(team);
        return detail(team);
    }

    @Transactional
    public WorkTeamDetail update(UUID id, WorkTeamRequest request) {
        WorkTeam team = load(id);
        requireManage(team);
        if (!team.getCode().equals(request.code())) {
            if (teamRepository.existsByCode(request.code())) {
                throw new BusinessException(ErrorCode.WORK_TEAM_CODE_EXISTS);
            }
            team.setCode(request.code());
        }
        apply(team, request);
        addLeadAsMember(team);
        return detail(team);
    }

    @Transactional
    public WorkTeamDetail addMember(UUID id, UUID employeeId) {
        WorkTeam team = load(id);
        requireManage(team);
        people.requireWorking(employeeId);
        ensureMember(team.getId(), employeeId);
        return detail(team);
    }

    @Transactional
    public WorkTeamDetail removeMember(UUID id, UUID employeeId) {
        WorkTeam team = load(id);
        requireManage(team);
        memberRepository.findByWorkTeamIdAndEmployeeId(id, employeeId).ifPresent(memberRepository::delete);
        if (employeeId.equals(team.getLeadEmployeeId())) {
            team.setLeadEmployeeId(null);
        }
        return detail(team);
    }

    public WorkTeam load(UUID id) {
        return teamRepository.findById(id).orElseThrow(() -> new BusinessException(ErrorCode.WORK_TEAM_NOT_FOUND));
    }

    public List<UUID> memberIds(UUID id) {
        return memberRepository.findByWorkTeamId(id).stream().map(WorkTeamMember::getEmployeeId).toList();
    }

    private void apply(WorkTeam team, WorkTeamRequest request) {
        if (request.leadEmployeeId() != null) {
            people.requireWorking(request.leadEmployeeId());
        }
        team.setName(request.name().trim());
        team.setDescription(request.description());
        team.setLeadEmployeeId(request.leadEmployeeId());
        if (request.active() != null) {
            team.setActive(request.active());
        }
    }

    private void addLeadAsMember(WorkTeam team) {
        if (team.getLeadEmployeeId() != null) {
            ensureMember(team.getId(), team.getLeadEmployeeId());
        }
    }

    private void ensureMember(UUID teamId, UUID employeeId) {
        if (memberRepository.findByWorkTeamIdAndEmployeeId(teamId, employeeId).isEmpty()) {
            WorkTeamMember member = new WorkTeamMember();
            member.setWorkTeamId(teamId);
            member.setEmployeeId(employeeId);
            memberRepository.saveAndFlush(member);
        }
    }

    private boolean canManage(WorkTeam team) {
        UUID me = currentUser.employeeId().orElse(null);
        return currentUser.hasPermission(PermissionCodes.WORK_TEAM_ADMIN)
                || (me != null && (me.equals(team.getOwnerEmployeeId()) || me.equals(team.getLeadEmployeeId())));
    }

    private void requireManage(WorkTeam team) {
        if (!canManage(team)) {
            throw new BusinessException(ErrorCode.FORBIDDEN);
        }
    }

    private WorkTeamDetail detail(WorkTeam team) {
        List<Person> members = people.of(memberIds(team.getId())).values().stream()
                .sorted(Comparator.comparing(Person::fullName)).toList();
        return new WorkTeamDetail(response(team, members.size(), people.of(team.getLeadEmployeeId())), members);
    }

    private WorkTeamResponse response(WorkTeam t, int memberCount, Person lead) {
        return new WorkTeamResponse(t.getId(), t.getCode(), t.getName(), t.getDescription(), lead, t.isActive(),
                memberCount, canManage(t), t.getVersion());
    }

    private static String pattern(String q) {
        return q == null || q.isBlank() ? "%" : "%" + q.trim().toLowerCase() + "%";
    }
}
