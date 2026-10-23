package com.hrmworkforce.backend.modules.organization.service;

import java.util.List;
import java.util.UUID;

/**
 * Công ty mẫu của {@link MockOrgQueryService}, dùng trong giai đoạn giả lập (trước việc 1.3). Sơ đồ và kết quả
 * mong đợi: {@code modules/organization/README.md} mục 5.
 * <p>
 * Id cố định để thử bằng tay (ví dụ gắn tài khoản mẫu với một nhân viên). Test tự động của module khác
 * <b>không</b> nên dùng các hằng số này mà tự giả lập {@link OrgQueryService}: lớp này bị bỏ khỏi
 * {@code src/main} khi có bản thật.
 */
public final class OrgMockData {

    public static final UUID OFFICE_HN = id(1, 1);
    public static final UUID OFFICE_DN = id(1, 2);

    /** Phòng Phát triển phần mềm (PTPM), trưởng phòng: Chi. */
    public static final UUID DEPARTMENT_SOFTWARE = id(2, 1);
    /** Phòng Hành chính – Nhân sự (HCNS), trưởng phòng: Hà. */
    public static final UUID DEPARTMENT_ADMIN_HR = id(2, 2);

    /** Team Backend (PTPM), trưởng team: Bình. */
    public static final UUID TEAM_BACKEND = id(3, 1);
    /** Team Kiểm thử (PTPM), trưởng team: Dũng. */
    public static final UUID TEAM_QA = id(3, 2);
    /** Team Mobile (PTPM), chưa có trưởng team. */
    public static final UUID TEAM_MOBILE = id(3, 3);

    public static final UUID POSITION_DEVELOPER = id(4, 1);
    public static final UUID POSITION_TESTER = id(4, 2);
    public static final UUID POSITION_BUSINESS_ANALYST = id(4, 3);
    public static final UUID POSITION_HR_SPECIALIST = id(4, 4);
    public static final UUID POSITION_MANAGER = id(4, 5);

    /** HN, team Backend. */
    public static final UUID AN = id(5, 1);
    /** HN, trưởng team Backend. */
    public static final UUID BINH = id(5, 2);
    /** HN, trưởng phòng PTPM, không thuộc team. */
    public static final UUID CHI = id(5, 3);
    /** HN, role HR, trưởng phòng HCNS. */
    public static final UUID HA = id(5, 4);
    /** ĐN, team Backend (cùng team nhưng khác văn phòng với trưởng team). */
    public static final UUID LAN = id(5, 5);
    /** HN, PTPM, không thuộc team. */
    public static final UUID MINH = id(5, 6);
    /** ĐN, trưởng team Kiểm thử. */
    public static final UUID DUNG = id(5, 7);
    /** ĐN, team Kiểm thử. */
    public static final UUID EM = id(5, 8);
    /** HN, team Mobile (team chưa có trưởng). */
    public static final UUID GIANG = id(5, 9);
    /** HN, team Backend, đã nghỉ việc. */
    public static final UUID KHOA = id(5, 10);
    /** ĐN, role HR, phòng HCNS, không thuộc team. */
    public static final UUID NGA = id(5, 11);

    static final List<UUID> OFFICES = List.of(OFFICE_HN, OFFICE_DN);

    static final List<UUID> POSITIONS = List.of(
            POSITION_DEVELOPER, POSITION_TESTER, POSITION_BUSINESS_ANALYST, POSITION_HR_SPECIALIST, POSITION_MANAGER);

    static final List<Department> DEPARTMENTS = List.of(
            new Department(DEPARTMENT_SOFTWARE, CHI),
            new Department(DEPARTMENT_ADMIN_HR, HA));

    static final List<Team> TEAMS = List.of(
            new Team(TEAM_BACKEND, DEPARTMENT_SOFTWARE, BINH),
            new Team(TEAM_QA, DEPARTMENT_SOFTWARE, DUNG),
            new Team(TEAM_MOBILE, DEPARTMENT_SOFTWARE, null));

    static final List<Employee> EMPLOYEES = List.of(
            new Employee(AN, OFFICE_HN, DEPARTMENT_SOFTWARE, TEAM_BACKEND, true, false),
            new Employee(BINH, OFFICE_HN, DEPARTMENT_SOFTWARE, TEAM_BACKEND, true, false),
            new Employee(CHI, OFFICE_HN, DEPARTMENT_SOFTWARE, null, true, false),
            new Employee(HA, OFFICE_HN, DEPARTMENT_ADMIN_HR, null, true, true),
            new Employee(LAN, OFFICE_DN, DEPARTMENT_SOFTWARE, TEAM_BACKEND, true, false),
            new Employee(MINH, OFFICE_HN, DEPARTMENT_SOFTWARE, null, true, false),
            new Employee(DUNG, OFFICE_DN, DEPARTMENT_SOFTWARE, TEAM_QA, true, false),
            new Employee(EM, OFFICE_DN, DEPARTMENT_SOFTWARE, TEAM_QA, true, false),
            new Employee(GIANG, OFFICE_HN, DEPARTMENT_SOFTWARE, TEAM_MOBILE, true, false),
            new Employee(KHOA, OFFICE_HN, DEPARTMENT_SOFTWARE, TEAM_BACKEND, false, false),
            new Employee(NGA, OFFICE_DN, DEPARTMENT_ADMIN_HR, null, true, true));

    private OrgMockData() {
    }

    /** {@code 00000000-0000-0000-<nhóm>-<số thứ tự>}: nhóm 1 văn phòng, 2 phòng ban, 3 team, 4 chức vụ, 5 nhân viên. */
    private static UUID id(int group, int sequence) {
        return UUID.fromString("00000000-0000-0000-%04d-%012d".formatted(group, sequence));
    }

    /** @param headId trưởng phòng; {@code null} nếu chưa có */
    record Department(UUID id, UUID headId) {
    }

    /** @param leadId trưởng team; {@code null} nếu chưa có */
    record Team(UUID id, UUID departmentId, UUID leadId) {
    }

    /**
     * @param teamId {@code null} nếu không thuộc team
     * @param active {@code false} nếu đã nghỉ việc
     * @param hr     có role HR
     */
    record Employee(UUID id, UUID officeId, UUID departmentId, UUID teamId, boolean active, boolean hr) {
    }
}
