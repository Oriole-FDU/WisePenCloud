package com.oriole.wisepen.resource.domain.dto.req;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;

import java.util.List;

public record CourseOutlineEditRequest(
        @NotBlank @Pattern(regexp = "[0-9]{1,19}") String groupId,
        @NotBlank @Pattern(regexp = "[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}") String requestId,
        @NotEmpty List<@NotNull @Valid Placement> placements,
        @NotEmpty List<@NotNull @Valid Order> orders
) {
    public record Placement(
            @NotBlank String resourceId, String sourceTagId, String targetTagId,
            @NotNull List<@NotBlank String> expectedTagIds
    ) {
    }

    public record Order(
            @NotBlank String tagId,
            @NotNull List<@NotBlank String> expectedResourceIds,
            @NotNull List<@NotBlank String> orderedResourceIds
    ) {
    }
}
