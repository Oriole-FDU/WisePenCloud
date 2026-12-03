package com.oriole.wisepen.resource.domain.dto.req;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Pattern;

import java.util.List;

public record CourseOutlineBindingRequest(
        @NotBlank @Pattern(regexp = "[0-9]{1,19}") String groupId,
        @NotEmpty List<@NotBlank String> resourceIds
) {
}
