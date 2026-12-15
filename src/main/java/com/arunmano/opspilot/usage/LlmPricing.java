package com.arunmano.opspilot.usage;

import org.springframework.boot.context.properties.ConfigurationProperties;

/** INR per 1M tokens, bound from opspilot.pricing.* in application.properties. */
@ConfigurationProperties("opspilot.pricing")
public record LlmPricing(double inputPerMillionInr, double outputPerMillionInr) {

    public LlmPricing {
        if (inputPerMillionInr <= 0 || outputPerMillionInr <= 0) {
            throw new IllegalStateException(
                    "opspilot.pricing.input-per-million-inr and output-per-million-inr must be set and > 0");
        }
    }
}