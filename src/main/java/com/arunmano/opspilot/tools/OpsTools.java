package com.arunmano.opspilot.tools;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.stereotype.Component;

import java.util.List;

@Component
public class OpsTools {

    private static final Logger log = LoggerFactory.getLogger(OpsTools.class);

    public record ServiceHealth(String service, String status, Double errorRate,
                                Long p95LatencyMs, String note) {}

    @Tool(description = """
            Get the current health of one service: status (UP, DEGRADED, DOWN or NOT_FOUND),
            error rate (0..1) and p95 latency in ms. Use for questions about whether a
            service is healthy, failing or slow.""")
    public ServiceHealth getServiceHealth(
            @ToolParam(description = "Service name, e.g. orders, payments, inventory") String service) {

        ServiceHealth result = switch (service.toLowerCase()) {
            case "orders"    -> new ServiceHealth("orders", "UP", 0.002, 180L, null);
            case "payments"  -> new ServiceHealth("payments", "DEGRADED", 0.12, 2300L, null);
            case "inventory" -> new ServiceHealth("inventory", "UP", 0.0, 95L, null);
            default -> new ServiceHealth(service, "NOT_FOUND", null, null,
                    "No service named '" + service + "'. Known services: orders, payments, inventory");
        };
        log.info("TOOL getServiceHealth(service={}) -> {} chars", service, result.toString().length());
        return result;
    }

    @Tool(description = """
            Read the most recent log lines of one service, oldest first. Use to find the
            errors behind a health problem. Call getServiceHealth first if unsure which
            service is affected.""")
    public List<String> readRecentLogs(
            @ToolParam(description = "Service name, e.g. payments") String service,
            @ToolParam(description = "Max number of lines to return, 1-50") int limit) {

        List<String> all = switch (service.toLowerCase()) {
            case "payments" -> List.of(
                    "10:41:02 INFO  POST /charge 200 410ms",
                    "10:41:05 WARN  HikariPool-1 - Connection is not available, request timed out after 2000ms",
                    "10:41:05 ERROR POST /charge 500 2004ms SQLTransientConnectionException",
                    "10:41:07 WARN  HikariPool-1 - Connection is not available, request timed out after 2000ms",
                    "10:41:07 ERROR POST /charge 500 2001ms SQLTransientConnectionException",
                    "10:41:09 INFO  HikariPool-1 stats (total=10, active=10, idle=0, waiting=23)");
            case "orders", "inventory" -> List.of("10:41:00 INFO  no errors in last 5 minutes");
            default -> List.of("NOT_FOUND: no service named '" + service + "'. Known services: orders, payments, inventory");
        };
        int n = Math.max(1, Math.min(limit, 50));
        List<String> result = all.subList(Math.max(0, all.size() - n), all.size());
        log.info("TOOL readRecentLogs(service={}, limit={}) -> {} lines, {} chars",
                service, limit, result.size(), String.join("\n", result).length());
        return result;
    }
}