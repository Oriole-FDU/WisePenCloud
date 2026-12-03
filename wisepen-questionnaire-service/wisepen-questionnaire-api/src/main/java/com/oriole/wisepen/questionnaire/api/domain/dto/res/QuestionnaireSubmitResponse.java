package com.oriole.wisepen.questionnaire.api.domain.dto.res;

import com.oriole.wisepen.questionnaire.api.enums.QuestionnaireType;
import lombok.Builder;
import lombok.Data;

import java.util.Map;

@Data
@Builder
public class QuestionnaireSubmitResponse {
    private String submissionId;
    private QuestionnaireType type;
    private Map<String, AnswerDetail> answerDetails;

    @Data
    @Builder
    public static class AnswerDetail {
        private String columnId;
        private Object defaultValue;
        private String answerExplanation;
    }
}
