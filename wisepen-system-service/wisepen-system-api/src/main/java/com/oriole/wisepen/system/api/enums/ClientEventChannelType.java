package com.oriole.wisepen.system.api.enums;

import com.fasterxml.jackson.annotation.JsonValue;
import lombok.AllArgsConstructor;
import lombok.Getter;

@Getter
@AllArgsConstructor
public enum ClientEventChannelType {
    USER("USER"),
    GROUP("GROUP"),
    RESOURCE("RESOURCE");

    @JsonValue
    private final String value;
}
