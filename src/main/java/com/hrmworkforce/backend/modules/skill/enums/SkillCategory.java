package com.hrmworkforce.backend.modules.skill.enums;

/**
 * Nhóm kỹ năng: danh sách cố định (chốt 31/10). Thêm nhóm = thêm giá trị ở đây + migration sửa CHECK
 * {@code ck_skills_category}.
 */
public enum SkillCategory {
    PROGRAMMING_LANGUAGE,
    FRAMEWORK,
    DATABASE,
    CLOUD_DEVOPS,
    TESTING,
    FOREIGN_LANGUAGE,
    SOFT_SKILL,
    DOMAIN,
    OTHER
}
