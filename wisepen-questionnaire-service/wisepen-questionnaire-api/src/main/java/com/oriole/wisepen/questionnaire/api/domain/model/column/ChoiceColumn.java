package com.oriole.wisepen.questionnaire.api.domain.model.column;

import cn.hutool.core.util.IdUtil;
import com.oriole.wisepen.questionnaire.api.constant.QuestionnaireValidationMsg;
import com.oriole.wisepen.questionnaire.api.enums.TableColumnType;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.NoArgsConstructor;
import lombok.experimental.SuperBuilder;

import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

@Data
@NoArgsConstructor
@SuperBuilder
@EqualsAndHashCode(callSuper = true)
public class ChoiceColumn extends TableColumn {
    private static final int MAX_OPTIONS = 26;

    private List<OptionDefinition> options;
    private Boolean multiple;
    private Integer minSelections;
    private Integer maxSelections;

    /** 单选和多选共用 CHOICE 类型，由 multiple 区分。 */
    @Override
    public TableColumnType getType() {
        return TableColumnType.CHOICE;
    }

    /** 创建时给所有选项分配 ID。更新时给新选项分配 ID，原题已有的 ID 各可使用一次。 */
    public void assignOptionIds(TableColumn previousColumn) {
        boolean creating = previousColumn == null;
        if (options == null) {
            if (creating) {
                options = List.of();
            }
            return;
        }

        Set<String> previousOptionIds = previousColumn instanceof ChoiceColumn previousChoice
                && previousChoice.options != null ? previousChoice.validOptionIds() : Set.of();
        Set<String> submittedOptionIds = new HashSet<>();
        for (OptionDefinition option : options) {
            if (option == null) {
                throw new IllegalArgumentException("option must not be null");
            }
            String optionId = option.getOptionId();
            if (creating || optionId == null || optionId.isBlank()) {
                option.setOptionId(IdUtil.fastSimpleUUID());
            } else if (!previousOptionIds.contains(optionId)) {
                throw new IllegalArgumentException("option ID not found in the current draft question: " + optionId);
            } else if (!submittedOptionIds.add(optionId)) {
                throw new IllegalArgumentException("duplicate option ID in this request: " + optionId);
            }
        }
    }

    /** 校验选择题的选项数量和作答数量范围。 */
    @Override
    public void validateDefinition() {
        if (multiple == null) {
            throw new IllegalArgumentException(QuestionnaireValidationMsg.MULTIPLE_NOT_NULL);
        }
        int optionCount = options == null ? 0 : options.size();
        int minOptions = multiple ? 2 : 1;
        if (optionCount < minOptions) {
            throw new IllegalArgumentException("option count must be at least " + minOptions);
        }
        if (optionCount > MAX_OPTIONS) {
            throw new IllegalArgumentException("option count must be at most " + MAX_OPTIONS);
        }

        if (minSelections != null && minSelections < 2) {
            throw new IllegalArgumentException("minSelections must be at least 2");
        }
        if (maxSelections != null && maxSelections < 1) {
            throw new IllegalArgumentException("maxSelections must be at least 1");
        }
        if (minSelections != null && maxSelections != null && minSelections > maxSelections) {
            throw new IllegalArgumentException("minSelections must not exceed maxSelections");
        }
        if (minSelections != null && minSelections > optionCount) {
            throw new IllegalArgumentException("minSelections must not exceed the option count");
        }
        if (maxSelections != null && maxSelections > optionCount) {
            throw new IllegalArgumentException("maxSelections must not exceed the option count");
        }
    }

    /** 多选的空集合视为未作答，是否允许留空由父类按 required 判断。 */
    @Override
    protected boolean isEmptyValue(Object value) {
        return super.isEmptyValue(value)
                || (Boolean.TRUE.equals(multiple) && value instanceof Collection<?> values && values.isEmpty());
    }

    /** 对非空的作答或已配置的默认值，按单选或多选格式校验。 */
    @Override
    protected void validateNonEmptyValue(Object value) {
        if (multiple) {
            validateMultipleValue(value);
            return;
        }
        validateSingleValue(value);
    }

    /** 单选答案是一个属于本题的选项 ID。 */
    private void validateSingleValue(Object value) {
        if (!(value instanceof CharSequence optionId)) {
            throw new IllegalArgumentException("single-select answer must be an option ID string");
        }
        if (!validOptionIds().contains(optionId.toString())) {
            throw new IllegalArgumentException("single-select answer must reference an option ID from this question");
        }
    }

    /** 多选答案至少包含两个不同的本题选项，并遵守已配置的作答数量范围。 */
    private void validateMultipleValue(Object value) {
        if (!(value instanceof Collection<?> selectedOptionIds)) {
            throw new IllegalArgumentException("multiple-select answer must be an array of option IDs");
        }
        int selectedCount = selectedOptionIds.size();
        if (selectedCount < 2) {
            throw new IllegalArgumentException("multiple-select answer must contain at least 2 options");
        }
        if (minSelections != null && selectedCount < minSelections) {
            throw new IllegalArgumentException("selected option count must be at least " + minSelections);
        }
        if (maxSelections != null && selectedCount > maxSelections) {
            throw new IllegalArgumentException("selected option count must be at most " + maxSelections);
        }

        Set<String> validOptionIds = validOptionIds();
        Set<String> selected = new HashSet<>();
        for (Object selectedOptionId : selectedOptionIds) {
            if (!(selectedOptionId instanceof CharSequence optionId)) {
                throw new IllegalArgumentException("option IDs in a multiple-select answer must be strings");
            }
            String optionIdText = optionId.toString();
            if (!validOptionIds.contains(optionIdText)) {
                throw new IllegalArgumentException("multiple-select answer must only contain option IDs from this question");
            }
            if (!selected.add(optionIdText)) {
                throw new IllegalArgumentException("an option must not be selected more than once");
            }
        }
    }

    /** 收集本题定义的选项 ID，供单选和多选共用。 */
    private Set<String> validOptionIds() {
        Set<String> optionIds = new HashSet<>();
        for (OptionDefinition option : options) {
            optionIds.add(option.getOptionId());
        }
        return optionIds;
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class OptionDefinition {
        private Integer index;
        private String optionId;
        private Boolean isImage;
        private String content;
        private Boolean other;
    }
}
