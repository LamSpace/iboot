package com.iboot.system.infrastructure.filter;

import com.iboot.system.common.util.MonitorUtils;
import jakarta.servlet.*;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

import java.io.IOException;

/**
 * 监控过滤器。
 *
 * <p>按业务维度记录请求计数，作为拦截器之外的补充埋点。HTTP 耗时与状态指标由 Spring Boot
 * 的标准 WebMvc 观测统一提供，本过滤器不再重复注册同名 Timer，避免标签集合冲突导致标准指标注册失败。
 *
 * @author iBoot Team
 * @since 1.0.0
 */
@Component
@Order(1)
public class MonitorFilter implements Filter {

    @Autowired
    private MonitorUtils monitorUtils;

    @Override
    /**
     * 记录请求计数并继续过滤器链。
     *
     * @param request Servlet 请求
     * @param response Servlet 响应
     * @param chain 过滤器链
     * @throws IOException 读取请求或写入响应失败时抛出
     * @throws ServletException 过滤器处理失败时抛出
     */
    public void doFilter(ServletRequest request, ServletResponse response, FilterChain chain)
            throws IOException, ServletException {

        HttpServletRequest httpRequest = (HttpServletRequest) request;
        HttpServletResponse httpResponse = (HttpServletResponse) response;

        String method = httpRequest.getMethod();
        String uri = httpRequest.getRequestURI();

        try {
            // 执行请求
            chain.doFilter(request, response);
        } finally {
            // 记录请求指标
            String outcome = String.valueOf(httpResponse.getStatus()).startsWith("2") ? "SUCCESS" : "FAILURE";

            // 增加请求计数
            monitorUtils.incrementRequest(uri, method, outcome);
        }
    }

}