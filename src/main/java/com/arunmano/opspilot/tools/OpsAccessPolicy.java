package com.arunmano.opspilot.tools;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/** Which user may read which service's logs. Stand-in for a real RBAC source. */
@ConfigurationProperties(prefix = "opspilot.access")
public record OpsAccessPolicy(Map<String, List<String>> logReaders) {

    public OpsAccessPolicy {
        logReaders = logReaders == null ? Map.of() : logReaders;
    }

    public boolean isKnownUser(String user) {
        return user != null && logReaders.containsKey(user);
    }

    public Set<String> logServicesFor(String user) {
        return logReaders.getOrDefault(user, List.of()).stream()
                .map(String::toLowerCase).collect(Collectors.toSet());
    }
}