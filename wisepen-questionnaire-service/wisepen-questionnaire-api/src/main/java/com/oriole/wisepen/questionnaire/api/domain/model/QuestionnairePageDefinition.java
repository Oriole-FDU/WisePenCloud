package com.oriole.wisepen.questionnaire.api.domain.model;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class QuestionnairePageDefinition {
    private Integer index;
    private String title;
    private String description;

    /** 每页题号是否从 1 重新开始。为 false 或 null 时接续上一页。 */
    private Boolean restartQuestionNumbering;

    private List<QuestionnaireColumnItem> items;

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class QuestionnaireColumnItem {
        private Integer index;
        private String columnId;
        private Boolean hidden;
    }
}
