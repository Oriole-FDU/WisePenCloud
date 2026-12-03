package com.oriole.wisepen.questionnaire.api.domain.dto.req;

import com.oriole.wisepen.questionnaire.api.constant.QuestionnaireValidationMsg;
import com.oriole.wisepen.questionnaire.api.domain.model.QuestionnairePageDefinition;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import lombok.Data;

import java.util.List;

@Data
public class QuestionnairePagesUpdateRequest {
    @NotBlank(message = QuestionnaireValidationMsg.RESOURCE_ID_NOT_BLANK)
    private String resourceId;

    @NotNull(message = QuestionnaireValidationMsg.VERSION_NOT_NULL)
    private Integer version;

    @NotNull(message = QuestionnaireValidationMsg.PAGES_NOT_NULL)
    private List<QuestionnairePageDefinition> pages;
}
