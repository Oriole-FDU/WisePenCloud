package com.oriole.wisepen.questionnaire.api.domain.dto.req;

import com.oriole.wisepen.questionnaire.api.constant.QuestionnaireValidationMsg;
import com.oriole.wisepen.questionnaire.api.domain.model.QuestionnaireSubmissionPolicy;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import lombok.Data;

@Data
public class QuestionnaireDraftSettingsUpdateRequest {
    @NotBlank(message = QuestionnaireValidationMsg.RESOURCE_ID_NOT_BLANK)
    private String resourceId;

    @NotNull(message = QuestionnaireValidationMsg.VERSION_NOT_NULL)
    private Integer version;

    @NotNull(message = QuestionnaireValidationMsg.SUBMISSION_POLICY_NOT_NULL)
    private QuestionnaireSubmissionPolicy submissionPolicy;

    private String description;

    private String completionMessage;
}
