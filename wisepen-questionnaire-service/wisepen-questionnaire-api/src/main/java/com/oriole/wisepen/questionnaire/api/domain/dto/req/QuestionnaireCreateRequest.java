package com.oriole.wisepen.questionnaire.api.domain.dto.req;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.oriole.wisepen.questionnaire.api.constant.QuestionnaireValidationMsg;
import com.oriole.wisepen.resource.constant.ResourceValidationMsg;
import com.oriole.wisepen.resource.enums.ResourceType;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class QuestionnaireCreateRequest {
    @NotBlank(message = QuestionnaireValidationMsg.TITLE_NOT_BLANK)
    private String title;

    private String description;

    private String mountTargetTagId;

    @NotNull(message = ResourceValidationMsg.RESOURCE_TYPE_NOT_NULL)
    private ResourceType resourceType;

    @AssertTrue(message = QuestionnaireValidationMsg.RESOURCE_TYPE_NOT_SUPPORTED)
    @JsonIgnore
    public boolean isResourceTypeSupported() {
        return resourceType == null || resourceType == ResourceType.QUESTIONNAIRE || resourceType == ResourceType.EXAM;
    }
}
