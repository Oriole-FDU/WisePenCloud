package com.oriole.wisepen.questionnaire.api.domain.dto.res;

import com.oriole.wisepen.questionnaire.api.domain.base.QuestionnaireDefinitionBase;
import lombok.Builder;
import lombok.Data;

@Data
@Builder
public class QuestionnaireSubmitResponse {
    private String submissionId;
    private QuestionnaireDefinitionBase questionnaireDefinition;
}
