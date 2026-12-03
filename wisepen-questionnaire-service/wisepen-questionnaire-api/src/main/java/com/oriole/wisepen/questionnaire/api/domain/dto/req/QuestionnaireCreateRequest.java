package com.oriole.wisepen.questionnaire.api.domain.dto.req;

import com.oriole.wisepen.questionnaire.api.constant.QuestionnaireValidationMsg;
import com.oriole.wisepen.questionnaire.api.enums.QuestionnaireType;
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

    @NotNull(message = QuestionnaireValidationMsg.QUESTIONNAIRE_TYPE_NOT_NULL)
    private QuestionnaireType type;
}
