package com.cwd.common;

/**
 * 统一接口返回结构 { ok, msg, code, data }
 */
public class R {

    private boolean ok;
    private String msg;
    private String code; // 业务码，如 MUST_CHANGE
    private Object data;

    public static R ok() {
        return ok(null);
    }

    public static R ok(Object data) {
        R r = new R();
        r.ok = true;
        r.msg = "success";
        r.data = data;
        return r;
    }

    public static R fail(String msg) {
        R r = new R();
        r.ok = false;
        r.msg = msg;
        return r;
    }

    public static R fail(String code, String msg) {
        R r = fail(msg);
        r.code = code;
        return r;
    }

    public boolean isOk() {
        return ok;
    }

    public void setOk(boolean ok) {
        this.ok = ok;
    }

    public String getMsg() {
        return msg;
    }

    public void setMsg(String msg) {
        this.msg = msg;
    }

    public String getCode() {
        return code;
    }

    public void setCode(String code) {
        this.code = code;
    }

    public Object getData() {
        return data;
    }

    public void setData(Object data) {
        this.data = data;
    }
}
