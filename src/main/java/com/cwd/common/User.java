package com.cwd.common;

import java.io.Serializable;

/**
 * 会话中的登录用户
 */
public class User implements Serializable {

    public static final String ROLE_ADMIN = "ADMIN";       // 段管理员
    public static final String ROLE_DISPATCH = "DISPATCH"; // 调度（命令上传员）
    public static final String ROLE_STATION = "STATION";   // 车站账号

    private static final long serialVersionUID = 1L;

    private Long id;
    private String username;
    private String realName;
    private String role;
    private Long stationId;
    private String stationName;
    private boolean mustChange;

    public boolean isAdmin() {
        return ROLE_ADMIN.equals(role);
    }

    public boolean isDispatch() {
        return ROLE_DISPATCH.equals(role);
    }

    public boolean isStation() {
        return ROLE_STATION.equals(role);
    }

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public String getUsername() {
        return username;
    }

    public void setUsername(String username) {
        this.username = username;
    }

    public String getRealName() {
        return realName;
    }

    public void setRealName(String realName) {
        this.realName = realName;
    }

    public String getRole() {
        return role;
    }

    public void setRole(String role) {
        this.role = role;
    }

    public Long getStationId() {
        return stationId;
    }

    public void setStationId(Long stationId) {
        this.stationId = stationId;
    }

    public String getStationName() {
        return stationName;
    }

    public void setStationName(String stationName) {
        this.stationName = stationName;
    }

    public boolean isMustChange() {
        return mustChange;
    }

    public void setMustChange(boolean mustChange) {
        this.mustChange = mustChange;
    }
}
