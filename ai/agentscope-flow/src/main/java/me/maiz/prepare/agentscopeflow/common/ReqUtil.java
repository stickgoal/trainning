package me.maiz.prepare.agentscopeflow.common;

import cn.hutool.core.util.IdUtil;
import cn.hutool.core.util.StrUtil;
import io.agentscope.harness.agent.gateway.SessionIdUtils;
import me.maiz.prepare.agentscopeflow.exception.AuthException;
import me.maiz.prepare.agentscopeflow.interceptor.JwtInterceptor;
import org.springframework.web.context.request.RequestAttributes;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

public class ReqUtil {

    public static String getUserId() {
        // 静态获取request
        RequestAttributes requestAttributes = RequestContextHolder.getRequestAttributes();
        if (!(requestAttributes instanceof ServletRequestAttributes attributes)) {
            throw new AuthException("请先登录");
        }

        // 从request中获取userId
        Object userId = attributes.getRequest().getAttribute(JwtInterceptor.CURRENT_USER_ID);
        if (userId == null) {
            throw new AuthException("请先登录");
        }
        return String.valueOf(userId);
    }

    public static String getSessionId(String sessionId) {
        if(StrUtil.isBlank(sessionId)){
            return IdUtil.nanoId();
        }
        return sessionId;
    }
}
