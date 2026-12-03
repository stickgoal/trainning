package me.maiz.prepare.agentscopedemo.common;

import cn.hutool.core.util.IdUtil;
import cn.hutool.core.util.StrUtil;
import io.agentscope.core.agent.RuntimeContext;
import io.agentscope.harness.agent.gateway.SessionIdUtils;
import me.maiz.prepare.agentscopedemo.exception.AuthException;
import me.maiz.prepare.agentscopedemo.interceptor.JwtInterceptor;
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

   public static RuntimeContext getRuntimeCxt(String sessionId) {
        return RuntimeContext.builder()
                .userId(getUserId())
                .sessionId(sessionId)
                .build();
   }
}
