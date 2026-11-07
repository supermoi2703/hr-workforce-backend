package com.hrmworkforce.backend.common.exception;

import lombok.Getter;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;

/**
 * Danh mục mã lỗi dùng chung cho toàn hệ thống.
 * Mỗi phase/module bổ sung mã lỗi mới vào đây, gom theo nhóm.
 */
@Getter
@RequiredArgsConstructor
public enum ErrorCode {

    // ===== Common =====
    VALIDATION_ERROR("VALIDATION_ERROR", HttpStatus.BAD_REQUEST, "Invalid request data"),
    MALFORMED_REQUEST("MALFORMED_REQUEST", HttpStatus.BAD_REQUEST, "Malformed request body"),
    UNAUTHORIZED("UNAUTHORIZED", HttpStatus.UNAUTHORIZED, "Authentication required or session has expired"),
    FORBIDDEN("FORBIDDEN", HttpStatus.FORBIDDEN, "You do not have permission to perform this action"),
    RESOURCE_NOT_FOUND("RESOURCE_NOT_FOUND", HttpStatus.NOT_FOUND, "Resource not found"),
    METHOD_NOT_ALLOWED("METHOD_NOT_ALLOWED", HttpStatus.METHOD_NOT_ALLOWED, "HTTP method not supported"),
    CONFLICT("CONFLICT", HttpStatus.CONFLICT, "Data conflict"),
    INTERNAL_ERROR("INTERNAL_ERROR", HttpStatus.INTERNAL_SERVER_ERROR, "An unexpected error occurred, please try again later"),
    INVALID_SORT_PROPERTY("INVALID_SORT_PROPERTY", HttpStatus.BAD_REQUEST, "Invalid sort property"),
    TOO_MANY_REQUESTS("TOO_MANY_REQUESTS", HttpStatus.TOO_MANY_REQUESTS, "Too many requests, please try again later"),

    // ===== Auth =====
    TOKEN_EXPIRED("TOKEN_EXPIRED", HttpStatus.UNAUTHORIZED, "Access token has expired"),
    INVALID_TOKEN("INVALID_TOKEN", HttpStatus.UNAUTHORIZED, "Access token is invalid"),
    INVALID_CREDENTIALS("INVALID_CREDENTIALS", HttpStatus.UNAUTHORIZED, "Invalid email or password"),
    ACCOUNT_NOT_ACTIVATED("ACCOUNT_NOT_ACTIVATED", HttpStatus.FORBIDDEN, "Account has not been activated"),
    ACCOUNT_LOCKED("ACCOUNT_LOCKED", HttpStatus.FORBIDDEN, "Account is locked"),
    ACCOUNT_DISABLED("ACCOUNT_DISABLED", HttpStatus.FORBIDDEN, "Account is disabled"),
    INVALID_REFRESH_TOKEN("INVALID_REFRESH_TOKEN", HttpStatus.UNAUTHORIZED, "Refresh token is invalid or expired"),
    REFRESH_TOKEN_ROTATED("REFRESH_TOKEN_ROTATED", HttpStatus.UNAUTHORIZED,
            "Refresh token was just rotated, retry with the latest cookie"),
    INVALID_ORIGIN("INVALID_ORIGIN", HttpStatus.FORBIDDEN, "Request origin is not allowed"),
    EMPLOYEE_PROFILE_REQUIRED("EMPLOYEE_PROFILE_REQUIRED", HttpStatus.FORBIDDEN,
            "This action requires an employee profile linked to your account"),

    // ===== Google login (dùng làm ?error= khi redirect về frontend) =====
    ACCOUNT_NOT_FOUND("ACCOUNT_NOT_FOUND", HttpStatus.FORBIDDEN, "No account is registered with this email"),
    GOOGLE_EMAIL_NOT_VERIFIED("GOOGLE_EMAIL_NOT_VERIFIED", HttpStatus.FORBIDDEN,
            "The Google account email has not been verified"),
    GOOGLE_ACCOUNT_CONFLICT("GOOGLE_ACCOUNT_CONFLICT", HttpStatus.CONFLICT,
            "This account is already linked to a different Google account"),
    GOOGLE_LOGIN_CANCELLED("GOOGLE_LOGIN_CANCELLED", HttpStatus.BAD_REQUEST, "Google login was cancelled"),
    GOOGLE_LOGIN_FAILED("GOOGLE_LOGIN_FAILED", HttpStatus.UNAUTHORIZED, "Google login failed"),

    // ===== User =====
    WEAK_PASSWORD("WEAK_PASSWORD", HttpStatus.BAD_REQUEST,
            "Password must be 8-72 characters and contain at least one letter and one digit"),
    PASSWORD_REUSED("PASSWORD_REUSED", HttpStatus.BAD_REQUEST,
            "The new password must be different from the current password"),
    CURRENT_PASSWORD_INCORRECT("CURRENT_PASSWORD_INCORRECT", HttpStatus.BAD_REQUEST, "Current password is incorrect"),
    NO_PASSWORD_SET("NO_PASSWORD_SET", HttpStatus.BAD_REQUEST,
            "This account has no password yet, use forgot password to set one"),
    CANNOT_MODIFY_SELF("CANNOT_MODIFY_SELF", HttpStatus.CONFLICT,
            "You cannot perform this action on your own account"),
    ADMIN_ACCOUNT_PROTECTED("ADMIN_ACCOUNT_PROTECTED", HttpStatus.FORBIDDEN,
            "Only administrators can manage administrator accounts or the ADMIN role"),
    INVALID_STATUS_TRANSITION("INVALID_STATUS_TRANSITION", HttpStatus.CONFLICT,
            "This action is not allowed for the account's current status"),
    EMAIL_ALREADY_EXISTS("EMAIL_ALREADY_EXISTS", HttpStatus.CONFLICT, "Email is already in use"),

    // ===== Activation =====
    INVALID_OTP("INVALID_OTP", HttpStatus.BAD_REQUEST, "Invalid or expired verification code"),
    ACTIVATION_RESEND_TOO_SOON("ACTIVATION_RESEND_TOO_SOON", HttpStatus.TOO_MANY_REQUESTS,
            "Please wait before requesting another activation code"),

    // ===== Policy =====
    POLICY_NOT_FOUND("POLICY_NOT_FOUND", HttpStatus.NOT_FOUND, "Policy does not exist"),
    INVALID_POLICY_VALUE("INVALID_POLICY_VALUE", HttpStatus.BAD_REQUEST, "Invalid policy value"),
    POLICY_VALUE_IN_EFFECT("POLICY_VALUE_IN_EFFECT", HttpStatus.CONFLICT,
            "Policy values already in effect cannot be changed, add a new value with a future date"),

    // ===== Approval =====
    APPROVAL_NOT_FOUND("APPROVAL_NOT_FOUND", HttpStatus.NOT_FOUND, "Approval request not found"),
    APPROVAL_NOT_PENDING("APPROVAL_NOT_PENDING", HttpStatus.CONFLICT,
            "This approval request has already been completed or withdrawn"),
    APPROVAL_ALREADY_DECIDED("APPROVAL_ALREADY_DECIDED", HttpStatus.CONFLICT,
            "You have already made a decision on this request"),
    APPROVAL_ALREADY_ACTIVE("APPROVAL_ALREADY_ACTIVE", HttpStatus.CONFLICT,
            "This record already has an approval request in progress"),
    NOT_CURRENT_APPROVER("NOT_CURRENT_APPROVER", HttpStatus.FORBIDDEN,
            "You are not an approver of the current step"),

    // ===== Role =====
    ROLE_NOT_FOUND("ROLE_NOT_FOUND", HttpStatus.BAD_REQUEST, "Role does not exist"),
    PERMISSION_NOT_FOUND("PERMISSION_NOT_FOUND", HttpStatus.BAD_REQUEST, "Permission does not exist"),
    ROLE_CODE_EXISTS("ROLE_CODE_EXISTS", HttpStatus.CONFLICT, "Role code already exists"),
    ROLE_IN_USE("ROLE_IN_USE", HttpStatus.CONFLICT, "Role is still assigned to users"),
    SYSTEM_ROLE_PROTECTED("SYSTEM_ROLE_PROTECTED", HttpStatus.CONFLICT, "This system role cannot be modified"),

    // ===== File storage =====
    STORAGE_UNAVAILABLE("STORAGE_UNAVAILABLE", HttpStatus.SERVICE_UNAVAILABLE,
            "File storage is not available, please try again later"),
    FILE_TYPE_NOT_ALLOWED("FILE_TYPE_NOT_ALLOWED", HttpStatus.BAD_REQUEST,
            "This file type is not allowed for this purpose"),
    FILE_TOO_LARGE("FILE_TOO_LARGE", HttpStatus.BAD_REQUEST, "File exceeds the maximum size for this purpose"),
    FILE_UPLOAD_NOT_ALLOWED("FILE_UPLOAD_NOT_ALLOWED", HttpStatus.BAD_REQUEST,
            "Files of this purpose cannot be uploaded directly"),
    FILE_UPLOAD_INCOMPLETE("FILE_UPLOAD_INCOMPLETE", HttpStatus.CONFLICT,
            "The file has not been uploaded or does not match the declared size and type"),

    // ===== Face recognition (face-service) =====
    FEATURE_DISABLED("FEATURE_DISABLED", HttpStatus.SERVICE_UNAVAILABLE, "This feature is turned off"),
    FACE_SERVICE_UNAVAILABLE("FACE_SERVICE_UNAVAILABLE", HttpStatus.SERVICE_UNAVAILABLE,
            "Face recognition is not available, please try again later"),
    FACE_IMAGE_INVALID("FACE_IMAGE_INVALID", HttpStatus.BAD_REQUEST, "The image cannot be read"),
    FACE_NOT_DETECTED("FACE_NOT_DETECTED", HttpStatus.UNPROCESSABLE_CONTENT, "No face found in the image"),
    FACE_MULTIPLE("FACE_MULTIPLE", HttpStatus.UNPROCESSABLE_CONTENT, "Only one person at a time"),
    FACE_TOO_SMALL("FACE_TOO_SMALL", HttpStatus.UNPROCESSABLE_CONTENT, "The face is too small, move closer"),
    FACE_CONSENT_REQUIRED("FACE_CONSENT_REQUIRED", HttpStatus.BAD_REQUEST,
            "The employee's consent is required to register a face"),
    FACE_ENROLL_PHOTO_COUNT("FACE_ENROLL_PHOTO_COUNT", HttpStatus.BAD_REQUEST, "Wrong number of enrollment photos"),
    FACE_ENROLL_INCONSISTENT("FACE_ENROLL_INCONSISTENT", HttpStatus.UNPROCESSABLE_CONTENT,
            "Enrollment photos do not look like the same person"),
    FACE_NOT_ENROLLED("FACE_NOT_ENROLLED", HttpStatus.CONFLICT, "No face is registered for this employee"),
    FACE_NOT_MATCHED("FACE_NOT_MATCHED", HttpStatus.UNPROCESSABLE_CONTENT, "The face does not match"),

    // ===== Attendance =====
    PUNCH_CONFIRMATION_NOT_FOUND("PUNCH_CONFIRMATION_NOT_FOUND", HttpStatus.NOT_FOUND,
            "The confirmation has expired, please scan again"),

    // ===== Calendar, work schedule =====
    CALENDAR_DAY_EXISTS("CALENDAR_DAY_EXISTS", HttpStatus.CONFLICT,
            "This day is already set for the same office"),
    SHIFT_START_OUT_OF_RANGE("SHIFT_START_OUT_OF_RANGE", HttpStatus.BAD_REQUEST,
            "The start time is outside the allowed range"),
    SHIFT_UNCHANGED("SHIFT_UNCHANGED", HttpStatus.BAD_REQUEST, "This is already your working schedule"),
    SHIFT_REQUEST_PENDING("SHIFT_REQUEST_PENDING", HttpStatus.CONFLICT,
            "You already have a schedule request waiting for approval"),
    SHIFT_CHANGE_LIMIT_REACHED("SHIFT_CHANGE_LIMIT_REACHED", HttpStatus.CONFLICT,
            "You have reached the number of schedule changes allowed this month"),

    // ===== Leave =====
    LEAVE_TYPE_NOT_FOUND("LEAVE_TYPE_NOT_FOUND", HttpStatus.BAD_REQUEST, "Unknown leave type"),
    LEAVE_INVALID_RANGE("LEAVE_INVALID_RANGE", HttpStatus.BAD_REQUEST,
            "Invalid dates: half a day is only for a single day, and a request cannot be longer than allowed"),
    LEAVE_IN_PAST("LEAVE_IN_PAST", HttpStatus.BAD_REQUEST, "This leave type cannot be requested for past days"),
    LEAVE_NO_WORKING_DAY("LEAVE_NO_WORKING_DAY", HttpStatus.BAD_REQUEST, "There is no working day in these dates"),
    LEAVE_TYPE_MAX_DAYS("LEAVE_TYPE_MAX_DAYS", HttpStatus.BAD_REQUEST,
            "This leave type allows fewer days in one request"),
    LEAVE_OVERLAP("LEAVE_OVERLAP", HttpStatus.CONFLICT, "Another leave request already covers some of these days"),
    LEAVE_INSUFFICIENT_BALANCE("LEAVE_INSUFFICIENT_BALANCE", HttpStatus.CONFLICT, "Not enough annual leave left"),
    LEAVE_NOT_CANCELLABLE("LEAVE_NOT_CANCELLABLE", HttpStatus.CONFLICT,
            "Only an approved request without a pending cancellation can be cancelled"),

    // ===== Remote work =====
    REMOTE_NOT_ELIGIBLE("REMOTE_NOT_ELIGIBLE", HttpStatus.FORBIDDEN, "Only full-time employees can request remote work"),
    REMOTE_IN_PAST("REMOTE_IN_PAST", HttpStatus.BAD_REQUEST, "Remote work cannot be requested for past days"),
    REMOTE_NO_WORKING_DAY("REMOTE_NO_WORKING_DAY", HttpStatus.BAD_REQUEST, "This day is not a working day"),
    REMOTE_TOO_LATE("REMOTE_TOO_LATE", HttpStatus.BAD_REQUEST, "It is too late to request remote work for today"),
    REMOTE_OVERLAP("REMOTE_OVERLAP", HttpStatus.CONFLICT, "A leave or remote work request already covers this time"),
    REMOTE_WEEK_LIMIT("REMOTE_WEEK_LIMIT", HttpStatus.CONFLICT, "Personal remote work limit for this week is reached"),
    REMOTE_MONTH_LIMIT("REMOTE_MONTH_LIMIT", HttpStatus.CONFLICT, "Personal remote work limit for this month is reached"),
    REMOTE_NOT_CANCELLABLE("REMOTE_NOT_CANCELLABLE", HttpStatus.CONFLICT,
            "Only an approved request for a future day without a pending cancellation can be cancelled"),

    // ===== Organization =====
    ORG_CODE_EXISTS("ORG_CODE_EXISTS", HttpStatus.CONFLICT, "Code is already in use"),
    INVALID_TIMEZONE("INVALID_TIMEZONE", HttpStatus.BAD_REQUEST,
            "Unknown timezone, use an IANA id such as Asia/Ho_Chi_Minh"),
    DEPARTMENT_NOT_FOUND("DEPARTMENT_NOT_FOUND", HttpStatus.BAD_REQUEST, "Department does not exist"),
    DEPARTMENT_INACTIVE("DEPARTMENT_INACTIVE", HttpStatus.CONFLICT, "The department is no longer in use"),
    DEPARTMENT_HAS_ACTIVE_TEAMS("DEPARTMENT_HAS_ACTIVE_TEAMS", HttpStatus.CONFLICT,
            "Deactivate the department's active teams first"),
    TEAM_DEPARTMENT_IMMUTABLE("TEAM_DEPARTMENT_IMMUTABLE", HttpStatus.CONFLICT,
            "A team cannot be moved to another department"),
    TEAM_INACTIVE("TEAM_INACTIVE", HttpStatus.CONFLICT, "The team is no longer in use"),
    ORG_UNIT_HAS_EMPLOYEES("ORG_UNIT_HAS_EMPLOYEES", HttpStatus.CONFLICT,
            "The unit still has working employees; transfer them first"),
    EXECUTIVE_DEPARTMENT_EXISTS("EXECUTIVE_DEPARTMENT_EXISTS", HttpStatus.CONFLICT,
            "Another department is already the executive board"),
    EXECUTIVE_DEPARTMENT_IN_USE("EXECUTIVE_DEPARTMENT_IN_USE", HttpStatus.CONFLICT,
            "Unmark the executive board before deactivating it"),
    ORG_HEAD_NOT_FOUND("ORG_HEAD_NOT_FOUND", HttpStatus.BAD_REQUEST, "The employee to assign does not exist"),
    ORG_HEAD_NOT_ACTIVE("ORG_HEAD_NOT_ACTIVE", HttpStatus.CONFLICT, "Only an active employee can head a unit"),
    ORG_HEAD_NOT_MEMBER("ORG_HEAD_NOT_MEMBER", HttpStatus.CONFLICT,
            "The employee must belong to the department or team they head"),

    // ===== Employee =====
    EMPLOYEE_NOT_FOUND("EMPLOYEE_NOT_FOUND", HttpStatus.NOT_FOUND, "Employee does not exist"),
    EMPLOYEE_ORG_UNIT_INVALID("EMPLOYEE_ORG_UNIT_INVALID", HttpStatus.BAD_REQUEST,
            "Office, department, team or position does not exist, is no longer in use, or the team is not in the department"),
    EMPLOYEE_OUTSIDE_OFFICE("EMPLOYEE_OUTSIDE_OFFICE", HttpStatus.FORBIDDEN,
            "You can only manage employees of your own office"),
    EMPLOYEE_VERSION_CONFLICT("EMPLOYEE_VERSION_CONFLICT", HttpStatus.CONFLICT,
            "The profile was changed by someone else, reload and try again"),
    INVALID_EMPLOYEE_STATUS_TRANSITION("INVALID_EMPLOYEE_STATUS_TRANSITION", HttpStatus.CONFLICT,
            "This employment status change is not allowed"),
    TERMINATION_DATE_REQUIRED("TERMINATION_DATE_REQUIRED", HttpStatus.BAD_REQUEST,
            "A termination date on or after the hire date is required"),
    EMPLOYEE_SENSITIVE_DUPLICATE("EMPLOYEE_SENSITIVE_DUPLICATE", HttpStatus.CONFLICT,
            "National id or tax code is already used by another employee"),
    EMPLOYEE_ALREADY_HAS_ACCOUNT("EMPLOYEE_ALREADY_HAS_ACCOUNT", HttpStatus.CONFLICT,
            "This employee already has an account"),
    EMPLOYEE_TERMINATED("EMPLOYEE_TERMINATED", HttpStatus.CONFLICT, "The employee has left the company"),

    // ===== Contract =====
    CONTRACT_NOT_FOUND("CONTRACT_NOT_FOUND", HttpStatus.NOT_FOUND, "Contract does not exist"),
    CONTRACT_NUMBER_EXISTS("CONTRACT_NUMBER_EXISTS", HttpStatus.CONFLICT, "Contract number is already in use"),
    CONTRACT_OVERLAP("CONTRACT_OVERLAP", HttpStatus.CONFLICT,
            "The employee already has a contract in this period"),
    CONTRACT_INVALID_DATES("CONTRACT_INVALID_DATES", HttpStatus.BAD_REQUEST,
            "Invalid contract dates: an indefinite contract has no end date, other types need one, and a contract "
                    + "cannot start before the hire date"),
    CONTRACT_NOT_EDITABLE("CONTRACT_NOT_EDITABLE", HttpStatus.CONFLICT,
            "Only a contract that has not started can be changed or deleted"),
    CONTRACT_VERSION_CONFLICT("CONTRACT_VERSION_CONFLICT", HttpStatus.CONFLICT,
            "The contract was changed by someone else, reload and try again"),
    CONTRACT_SALARY_NOT_FOUND("CONTRACT_SALARY_NOT_FOUND", HttpStatus.NOT_FOUND, "Salary record does not exist"),
    CONTRACT_SALARY_LOCKED("CONTRACT_SALARY_LOCKED", HttpStatus.CONFLICT,
            "Only a future salary change can be edited or deleted, except the first one of the contract"),
    CONTRACT_SALARY_OUT_OF_RANGE("CONTRACT_SALARY_OUT_OF_RANGE", HttpStatus.BAD_REQUEST,
            "The effective date must be inside the contract period"),

    // ===== Skill =====
    SKILL_NOT_FOUND("SKILL_NOT_FOUND", HttpStatus.NOT_FOUND, "Skill does not exist"),
    SKILL_CODE_EXISTS("SKILL_CODE_EXISTS", HttpStatus.CONFLICT, "Skill code is already in use"),
    SKILL_NAME_EXISTS("SKILL_NAME_EXISTS", HttpStatus.CONFLICT, "Skill name is already in use"),
    SKILL_INACTIVE("SKILL_INACTIVE", HttpStatus.CONFLICT, "The skill is no longer in use and cannot be declared"),
    EMPLOYEE_SKILL_NOT_FOUND("EMPLOYEE_SKILL_NOT_FOUND", HttpStatus.NOT_FOUND,
            "The employee has not declared this skill"),
    SKILL_NOT_SELF_DECLARED("SKILL_NOT_SELF_DECLARED", HttpStatus.CONFLICT,
            "The employee has not declared a level to confirm; set the level instead"),
    SKILL_VERIFY_SELF("SKILL_VERIFY_SELF", HttpStatus.FORBIDDEN, "You cannot verify your own skills"),
    SKILL_VERIFY_OUT_OF_SCOPE("SKILL_VERIFY_OUT_OF_SCOPE", HttpStatus.FORBIDDEN,
            "You can only verify skills of employees you manage"),
    SKILL_CONFIRM_NOTE_REQUIRED("SKILL_CONFIRM_NOTE_REQUIRED", HttpStatus.BAD_REQUEST,
            "A note is required when the confirmed level differs from the level the employee declared"),
    EMPLOYEE_NOT_WORKING("EMPLOYEE_NOT_WORKING", HttpStatus.CONFLICT, "The employee has left the company"),

    // ===== Project =====
    PROJECT_NOT_FOUND("PROJECT_NOT_FOUND", HttpStatus.NOT_FOUND, "Project does not exist"),
    PROJECT_CODE_EXISTS("PROJECT_CODE_EXISTS", HttpStatus.CONFLICT, "Project code is already in use"),
    PROJECT_CLOSED("PROJECT_CLOSED", HttpStatus.CONFLICT, "The project is closed"),
    PROJECT_CREATE_FORBIDDEN("PROJECT_CREATE_FORBIDDEN", HttpStatus.FORBIDDEN,
            "Only the department head or the director can create a project for this department"),
    PROJECT_ACTION_FORBIDDEN("PROJECT_ACTION_FORBIDDEN", HttpStatus.FORBIDDEN,
            "You are not allowed to do this on the project"),
    PROJECT_DEPARTMENT_INVALID("PROJECT_DEPARTMENT_INVALID", HttpStatus.BAD_REQUEST,
            "The department does not exist or is no longer in use"),
    PROJECT_OFFICE_INVALID("PROJECT_OFFICE_INVALID", HttpStatus.BAD_REQUEST,
            "The office does not exist or is no longer in use"),
    PROJECT_DATE_RANGE_INVALID("PROJECT_DATE_RANGE_INVALID", HttpStatus.BAD_REQUEST,
            "The end date must not be before the start date"),
    PROJECT_ALLOCATION_PERCENT_INVALID("PROJECT_ALLOCATION_PERCENT_INVALID", HttpStatus.BAD_REQUEST,
            "The allocation percent must be a multiple of 5, from 5 to 100"),
    PROJECT_EMPLOYEE_INVALID("PROJECT_EMPLOYEE_INVALID", HttpStatus.BAD_REQUEST, "The employee does not exist"),
    PROJECT_EMPLOYEE_NOT_ACTIVE("PROJECT_EMPLOYEE_NOT_ACTIVE", HttpStatus.CONFLICT,
            "The employee is not available for this role"),
    PROJECT_EMPLOYEE_ALREADY_IN_PROJECT("PROJECT_EMPLOYEE_ALREADY_IN_PROJECT", HttpStatus.CONFLICT,
            "The employee is already in the project"),
    PROJECT_OBSERVER_NOT_FOUND("PROJECT_OBSERVER_NOT_FOUND", HttpStatus.NOT_FOUND,
            "The employee is not an observer of the project"),
    PROJECT_MEMBER_OUTSIDE_DATES("PROJECT_MEMBER_OUTSIDE_DATES", HttpStatus.CONFLICT,
            "Some participants fall outside the new project dates"),
    STALE_VERSION("STALE_VERSION", HttpStatus.CONFLICT, "Someone else changed this record; reload and try again"),

    // ===== Việc, sprint, giờ =====
    PROJECT_MEMBER_INVALID("PROJECT_MEMBER_INVALID", HttpStatus.BAD_REQUEST,
            "This person cannot take part in the project"),
    PROJECT_HAS_OPEN_TASKS("PROJECT_HAS_OPEN_TASKS", HttpStatus.CONFLICT,
            "Finish or cancel the open tasks before closing the project"),
    TASK_NOT_FOUND("TASK_NOT_FOUND", HttpStatus.NOT_FOUND,
            "Task does not exist"),
    TASK_INVALID_PARENT("TASK_INVALID_PARENT", HttpStatus.BAD_REQUEST,
            "A task can only have a parent in the same project, one level deep"),
    TASK_LINK_INVALID("TASK_LINK_INVALID", HttpStatus.BAD_REQUEST,
            "Tasks can only be linked inside one project"),
    TASK_LINK_CYCLE("TASK_LINK_CYCLE", HttpStatus.BAD_REQUEST,
            "This link would make tasks block each other"),
    TASK_HAS_WORKLOG("TASK_HAS_WORKLOG", HttpStatus.CONFLICT,
            "A task with logged time cannot be deleted"),
    SPRINT_NOT_FOUND("SPRINT_NOT_FOUND", HttpStatus.NOT_FOUND,
            "Sprint does not exist"),
    SPRINT_DISABLED("SPRINT_DISABLED", HttpStatus.CONFLICT,
            "Sprints are turned off for this project"),
    SPRINT_ALREADY_ACTIVE("SPRINT_ALREADY_ACTIVE", HttpStatus.CONFLICT,
            "The project already has a running sprint"),
    SPRINT_INVALID_STATE("SPRINT_INVALID_STATE", HttpStatus.CONFLICT,
            "This action is not allowed in the current sprint state"),
    WORKLOG_NOT_FOUND("WORKLOG_NOT_FOUND", HttpStatus.NOT_FOUND,
            "Worklog does not exist"),
    WORKLOG_DAY_NOT_ALLOWED("WORKLOG_DAY_NOT_ALLOWED", HttpStatus.BAD_REQUEST,
            "Time cannot be logged on this day"),
    WORKLOG_STEP("WORKLOG_STEP", HttpStatus.BAD_REQUEST,
            "Logged time must be a multiple of 15 minutes"),
    WORKLOG_DAY_LIMIT("WORKLOG_DAY_LIMIT", HttpStatus.BAD_REQUEST,
            "This exceeds the hours you can log for the day"),
    WORKLOG_NOT_MEMBER_ON_DAY("WORKLOG_NOT_MEMBER_ON_DAY", HttpStatus.FORBIDDEN,
            "You were not working on this project on that day"),
    WORKLOG_TASK_CLOSED("WORKLOG_TASK_CLOSED", HttpStatus.CONFLICT,
            "Time cannot be logged on a cancelled task or one finished more than 7 days ago"),
    TASK_NOT_DELETABLE("TASK_NOT_DELETABLE", HttpStatus.CONFLICT,
            "Only a new task without subtasks or comments can be deleted; cancel it instead");

    private final String code;
    private final HttpStatus httpStatus;
    private final String defaultMessage;
}
