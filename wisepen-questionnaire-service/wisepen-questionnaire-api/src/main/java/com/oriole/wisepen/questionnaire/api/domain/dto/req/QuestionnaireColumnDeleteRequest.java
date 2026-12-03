package com.oriole.wisepen.questionnaire.api.domain.dto.req;

import com.oriole.wisepen.questionnaire.api.constant.QuestionnaireValidationMsg;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import lombok.Data;

@Data
public class QuestionnaireColumnDeleteRequest {
    @NotBlank(message = QuestionnaireValidationMsg.RESOURCE_ID_NOT_BLANK)
    private String resourceId;

    @NotNull(message = QuestionnaireValidationMsg.VERSION_NOT_NULL)
    private Integer version;

    @NotBlank(message = QuestionnaireValidationMsg.COLUMN_ID_NOT_BLANK)
    private String columnId;
}
