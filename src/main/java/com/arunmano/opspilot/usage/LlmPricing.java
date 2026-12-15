package com.arunmano.opspilot.usage;

import org.springframework.boot.context.properties.ConfigurationProperties;

/** INR per 1M tokens, bound from opspilot.pricing.* in application.properties. */
@ConfigurationProperties("opspilot.pricing")
public record LlmPricing(double inputPerMillionInr, double outputPerMillionInr) {}
