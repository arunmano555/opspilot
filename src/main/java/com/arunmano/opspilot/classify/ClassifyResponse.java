package com.arunmano.opspilot.classify;

public record ClassifyResponse(LogClassification result, String mode,
                               int inputTokens, int thinkingTokens, int outputTokens,
                               double estCostUsd, long latencyMs) {}
