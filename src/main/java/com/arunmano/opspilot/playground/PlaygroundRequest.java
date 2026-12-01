package com.arunmano.opspilot.playground;

import java.util.List;

// PlaygroundRequest.java
public record PlaygroundRequest(String system,
                                List<Example> examples,
                                List<Turn> history,
                                String user,
                                Double temperature) {
    public record Turn(String role, String text) {}   // role: "user" | "assistant"
    public record Example(String input, String output) {}
}