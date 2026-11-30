package com.oriole.wisepen.system.api.domain.dto.res;

import lombok.AllArgsConstructor;
import lombok.Data;

import java.time.Instant;

@Data
@AllArgsConstructor
public class ClientEventConnectedResponse {
    private String connectionId;
    private Instant connectedAt;
}
