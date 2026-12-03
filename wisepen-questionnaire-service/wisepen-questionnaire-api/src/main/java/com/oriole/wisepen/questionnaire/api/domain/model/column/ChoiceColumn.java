package com.oriole.wisepen.questionnaire.api.domain.model.column;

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
import java.util.UUID;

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
                throw new IllegalArgumentException("选项不能为空");
            }
            String optionId = option.getOptionId();
            if (creating || optionId == null || optionId.isBlank()) {
                option.setOptionId(UUID.randomUUID().toString());
            } else if (!previousOptionIds.contains(optionId)) {
                throw new IllegalArgumentException("当前草稿的原选项列表中找不到选项 ID「" + optionId + "」");
            } else if (!submittedOptionIds.add(optionId)) {
                throw new IllegalArgumentException("选项 ID「" + optionId + "」在本次提交中重复");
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
            throw new IllegalArgumentException("至少需要配置 " + minOptions + " 个选项");
        }
        if (optionCount > MAX_OPTIONS) {
            throw new IllegalArgumentException("最多只能配置 " + MAX_OPTIONS + " 个选项");
        }

        if (minSelections != null && minSelections < 2) {
            throw new IllegalArgumentException("多选题的最少选择数不能小于 2");
        }
        if (maxSelections != null && maxSelections < 1) {
            throw new IllegalArgumentException("多选题的最多选择数不能小于 1");
        }
        if (minSelections != null && maxSelections != null && minSelections > maxSelections) {
            throw new IllegalArgumentException("最少选择数不能大于最多选择数");
        }
        if (minSelections != null && minSelections > optionCount) {
            throw new IllegalArgumentException("最少选择数不能超过选项总数");
        }
        if (maxSelections != null && maxSelections > optionCount) {
            throw new IllegalArgumentException("最多选择数不能超过选项总数");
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
            throw new IllegalArgumentException("单选题答案必须是一个选项 ID 字符串");
        }
        if (!validOptionIds().contains(optionId.toString())) {
            throw new IllegalArgumentException("单选题答案必须是本题已有的选项 ID");
        }
    }

    /** 多选答案至少包含两个不同的本题选项，并遵守已配置的作答数量范围。 */
    private void validateMultipleValue(Object value) {
        if (!(value instanceof Collection<?> selectedOptionIds)) {
            throw new IllegalArgumentException("多选题答案必须是选项 ID 数组");
        }
        int selectedCount = selectedOptionIds.size();
        if (selectedCount < 2) {
            throw new IllegalArgumentException("多选题至少要选择 2 个选项");
        }
        if (minSelections != null && selectedCount < minSelections) {
            throw new IllegalArgumentException("至少要选择 " + minSelections + " 个选项");
        }
        if (maxSelections != null && selectedCount > maxSelections) {
            throw new IllegalArgumentException("最多只能选择 " + maxSelections + " 个选项");
        }

        Set<String> validOptionIds = validOptionIds();
        Set<String> selected = new HashSet<>();
        for (Object selectedOptionId : selectedOptionIds) {
            if (!(selectedOptionId instanceof CharSequence optionId)) {
                throw new IllegalArgumentException("多选题答案中的选项 ID 必须是字符串");
            }
            String optionIdText = optionId.toString();
            if (!validOptionIds.contains(optionIdText)) {
                throw new IllegalArgumentException("多选题答案只能包含本题已有的选项 ID");
            }
            if (!selected.add(optionIdText)) {
                throw new IllegalArgumentException("同一个选项不能重复选择");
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
