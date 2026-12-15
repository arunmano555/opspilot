package com.arunmano.opspilot.tools;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.UUID;

@Component
public class OpsTools {

    private static final Logger log = LoggerFactory.getLogger(OpsTools.class);

    public record ServiceHealth(String service, String status, Double errorRate,
                                Long p95LatencyMs, String note) {}

    /** status: OK | NOT_FOUND | UNAVAILABLE. lines is null unless OK. message is safe, model-facing text. */
    public record LogsResult(String service, String status, List<String> lines,
                             String message, String errorId) {}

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
            service is affected. Result status is OK, NOT_FOUND or UNAVAILABLE.""")
    public LogsResult readRecentLogs(
            @ToolParam(description = "Service name, e.g. payments") String service,
            @ToolParam(description = "Max number of lines to return, 1-50") int limit) {

        long t0 = System.nanoTime();
        LogsResult result;
        try {
            result = doReadRecentLogs(service, limit);
        } catch (RuntimeException e) {
            // Full exception (hostnames, users) stays in OUR log only; the model gets a safe message + correlation id.
            String errorId = UUID.randomUUID().toString().substring(0, 8);
            log.error("TOOL readRecentLogs(service={}) FAILED errorId={}", service, errorId, e);
            result = new LogsResult(service, "UNAVAILABLE", null,
                    "Log store is temporarily unavailable. Do not retry in this turn; "
                            + "tell the user logs could not be checked (errorId " + errorId + ").", errorId);
        }
        // Logged at the boundary, so failures are visible too (S09 Run A/B: the throw skipped the old log line).
        log.info("TOOL readRecentLogs(service={}, limit={}) -> status={}, {} lines, {} ms",
                service, limit, result.status(),
                result.lines() == null ? 0 : result.lines().size(),
                (System.nanoTime() - t0) / 1_000_000);
        return result;
    }

    /** The "real" log lookup. Planted failure: inventory's log store is down. */
    private LogsResult doReadRecentLogs(String service, int limit) {
        if ("inventory".equalsIgnoreCase(service)) {
            throw new IllegalStateException(
                    "Connection refused: logs-db.internal.corp:5432 user=opspilot_ro pool=exhausted");
        }
        List<String> all = switch (service.toLowerCase()) {
            case "payments" -> List.of(
                    "10:41:02 INFO  POST /charge 200 410ms",
                    "10:41:05 WARN  HikariPool-1 - Connection is not available, request timed out after 2000ms",
                    "10:41:05 ERROR POST /charge 500 2004ms SQLTransientConnectionException",
                    "10:41:07 WARN  HikariPool-1 - Connection is not available, request timed out after 2000ms",
                    "10:41:07 ERROR POST /charge 500 2001ms SQLTransientConnectionException",
                    "10:41:09 INFO  HikariPool-1 stats (total=10, active=10, idle=0, waiting=23)");
            case "orders" -> List.of("10:41:00 INFO  no errors in last 5 minutes");
            default -> null;
        };
        if (all == null) {
            return new LogsResult(service, "NOT_FOUND", null,
                    "No service named '" + service + "'. Known services: orders, payments, inventory", null);
        }
        int n = Math.max(1, Math.min(limit, 50));
        return new LogsResult(service, "OK", all.subList(Math.max(0, all.size() - n), all.size()), null, null);
    }
}