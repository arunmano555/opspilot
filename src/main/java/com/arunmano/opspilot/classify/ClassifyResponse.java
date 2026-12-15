package com.arunmano.opspilot.classify;

public record ClassifyResponse(LogClassification result, String mode,
                               Integer inputTokens, Integer thinkingTokens, Integer outputTokens,
                               Double costInr, long latencyMs) {}
