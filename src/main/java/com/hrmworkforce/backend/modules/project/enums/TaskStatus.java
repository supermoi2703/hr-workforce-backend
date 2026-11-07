package com.hrmworkforce.backend.modules.project.enums;

public enum TaskStatus {
    TODO, IN_PROGRESS, IN_REVIEW, DONE, CANCELLED;

    public boolean isOpen() {
        return this != DONE && this != CANCELLED;
    }
}
