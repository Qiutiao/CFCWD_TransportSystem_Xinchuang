package com.cwd.security;

import com.cwd.common.R;
import com.cwd.common.User;
import com.cwd.util.JsonUtil;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;

import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;
import javax.servlet.http.HttpSession;

/**
 * 登录与基础安全拦截
 */
@Component
public class AuthInterceptor implements HandlerInterceptor {

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) throws Exception {
        String uri = request.getRequestURI();
        if (!uri.startsWith("/api/")) {
            return true; // 静态资源放行
        }
        if (uri.equals("/api/auth/login")) {
            return true;
        }
        String method = request.getMethod();
        // 简易 CSRF 防护：非 GET 请求必须携带自定义头（前端 api.js 统一添加）
        if (!"GET".equalsIgnoreCase(method) && !"OPTIONS".equalsIgnoreCase(method)
                && !"XMLHttpRequest".equals(request.getHeader("X-Requested-With"))) {
            writeJson(response, 400, R.fail("非法请求"));
            return false;
        }
        HttpSession session = request.getSession(false);
        User user = session == null ? null : (User) session.getAttribute("user");
        if (user == null) {
            writeJson(response, 401, R.fail("NOT_LOGIN", "未登录或会话已过期，请重新登录"));
            return false;
        }
        // 首次登录（或被重置密码后）必须先修改密码；仅放行改密所需的少量接口
        boolean allowed = uri.equals("/api/auth/change-password")
                || uri.equals("/api/auth/logout")
                || uri.equals("/api/auth/me")
                || uri.equals("/api/meta/app")
                || uri.equals("/api/meta/pending");
        if (user.isMustChange() && !allowed) {
            writeJson(response, 403, R.fail("MUST_CHANGE", "请先修改初始密码后再使用系统"));
            return false;
        }
        return true;
    }

    private void writeJson(HttpServletResponse response, int status, R r) throws Exception {
        response.setStatus(status);
        response.setContentType("application/json;charset=UTF-8");
        response.getWriter().write(JsonUtil.toJson(r));
    }
}
