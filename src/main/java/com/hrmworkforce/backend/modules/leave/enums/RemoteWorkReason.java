package com.hrmworkforce.backend.modules.leave.enums;

// Lý do xin WFH (remote-work.md mục 3). Nhóm chủ động có giới hạn số ngày, nhóm khách quan thì không.
public enum RemoteWorkReason {
    HEALTH(true, "Sức khỏe nhẹ"),
    FAMILY(true, "Chăm sóc người nhà"),
    PERSONAL_TRAVEL(true, "Sự cố đi lại của cá nhân"),
    DISASTER(false, "Thiên tai, mưa ngập, dịch bệnh"),
    OFFICE_INCIDENT(false, "Sự cố văn phòng"),
    WORK_REQUIRED(false, "Yêu cầu công việc");

    private final boolean personal;
    private final String label;

    RemoteWorkReason(boolean personal, String label) {
        this.personal = personal;
        this.label = label;
    }

    public boolean personal() {
        return personal;
    }

    // Tiếng Việt, ghi vào nội dung yêu cầu duyệt (snapshot như tiêu đề đơn nghỉ).
    public String label() {
        return label;
    }
}
