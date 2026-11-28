package com.novio.fd.controller;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;

import java.util.concurrent.TimeUnit;

@Component
public class DepositRequestLoggingInterceptor implements HandlerInterceptor {

    public static final String ATTR_START_NANOS = "fd.startNanos";
    public static final String ATTR_TRANSACTION_REF = "fd.transactionRef";
    public static final String ATTR_OUTCOME = "fd.outcome";
    public static final String ATTR_MASKED_ACCOUNT = "fd.maskedAccount";

    private static final Logger log = LoggerFactory.getLogger(DepositRequestLoggingInterceptor.class);

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        request.setAttribute(ATTR_START_NANOS, System.nanoTime());
        return true;
    }

    @Override
    public void afterCompletion(
            HttpServletRequest request,
            HttpServletResponse response,
            Object handler,
            Exception ex
    ) {
        Object startObj = request.getAttribute(ATTR_START_NANOS);
        long durationMs = startObj instanceof Long startNanos
                ? TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startNanos)
                : 0L;

        String transactionRef = stringAttr(request, ATTR_TRANSACTION_REF, "N/A");
        String outcome = stringAttr(request, ATTR_OUTCOME, "HTTP_" + response.getStatus());
        String maskedAccount = stringAttr(request, ATTR_MASKED_ACCOUNT, "N/A");

        log.info(
                "transactionRef={} outcome={} durationMs={} maskedAccount={}",
                transactionRef,
                outcome,
                durationMs,
                maskedAccount
        );
    }

    private String stringAttr(HttpServletRequest request, String name, String fallback) {
        Object value = request.getAttribute(name);
        return value != null ? value.toString() : fallback;
    }
}
