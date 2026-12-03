package com.oriole.wisepen.questionnaire.api.domain.dto.req;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.oriole.wisepen.questionnaire.api.constant.QuestionnaireValidationMsg;
import com.oriole.wisepen.resource.constant.ResourceValidationMsg;
import com.oriole.wisepen.resource.enums.ResourceType;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import lombok.Data;

@Data
public class QuestionnaireForkRequest {
    @NotBlank(message = QuestionnaireValidationMsg.RESOURCE_ID_NOT_BLANK)
    private String resourceId;

    @NotNull(message = ResourceValidationMsg.RESOURCE_TYPE_NOT_NULL)
    private ResourceType resourceType;

    private Integer forkedResourceVersion;

    private String forkedResourceName;

    @AssertTrue(message = QuestionnaireValidationMsg.RESOURCE_TYPE_NOT_SUPPORTED)
    @JsonIgnore
    public boolean isResourceTypeSupported() {
        return resourceType == null || resourceType == ResourceType.QUESTIONNAIRE || resourceType == ResourceType.EXAM;
    }
}
