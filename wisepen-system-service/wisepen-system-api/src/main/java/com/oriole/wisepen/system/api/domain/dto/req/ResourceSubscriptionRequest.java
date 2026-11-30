package com.oriole.wisepen.system.api.domain.dto.req;

import jakarta.validation.constraints.NotBlank;
import lombok.Data;

@Data
public class ResourceSubscriptionRequest {

    @NotBlank
    private String connectionId;

    @NotBlank
    private String resourceId;
}
