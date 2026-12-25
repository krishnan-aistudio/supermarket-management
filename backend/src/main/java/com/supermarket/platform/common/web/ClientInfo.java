package com.supermarket.platform.common.web;

import jakarta.servlet.http.HttpServletRequest;
import org.slf4j.MDC;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

/** Where the current request came from. All fields are null outside a request, such as in a scheduled job. */
public record ClientInfo(String ipAddress, String userAgent, String requestId) {

    public static ClientInfo current() {
        if (RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes attributes) {
            HttpServletRequest request = attributes.getRequest();
            String agent = request.getHeader("User-Agent");
            return new ClientInfo(
                    request.getRemoteAddr(),
                    agent == null || agent.length() <= 255 ? agent : agent.substring(0, 255),
                    MDC.get(RequestIdFilter.MDC_KEY));
        }
        return new ClientInfo(null, null, null);
    }
}
