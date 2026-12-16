package com.campus.desk.platform;

/** 平台角色：学生、人工客服、知识维护工作人员、系统管理员。 */
public enum PlatformRole {
    STUDENT("学生"),
    AGENT("人工客服"),
    STAFF("知识维护"),
    ADMIN("系统管理员");

    private final String label;

    PlatformRole(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }

    /**
     * 可进入知识运营台的角色：仅知识维护工作人员。
     * 系统管理员的技术权限不自动等于业务权限（PM-02）。
     */
    public boolean knowledgeStaff() {
        return this == STAFF;
    }
}
