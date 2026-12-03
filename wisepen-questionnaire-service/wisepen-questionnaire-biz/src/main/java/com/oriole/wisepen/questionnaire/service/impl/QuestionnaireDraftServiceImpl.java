package com.oriole.wisepen.questionnaire.service.impl;

import cn.hutool.core.bean.BeanUtil;
import cn.hutool.core.util.IdUtil;
import com.oriole.wisepen.common.core.exception.ServiceException;
import com.oriole.wisepen.questionnaire.api.domain.dto.req.QuestionnaireColumnDeleteRequest;
import com.oriole.wisepen.questionnaire.api.domain.dto.req.QuestionnaireColumnSaveRequest;
import com.oriole.wisepen.questionnaire.api.domain.dto.req.QuestionnaireDraftSettingsUpdateRequest;
import com.oriole.wisepen.questionnaire.api.domain.dto.req.QuestionnairePagesUpdateRequest;
import com.oriole.wisepen.questionnaire.api.domain.dto.res.QuestionnaireVersionInfoResponse;
import com.oriole.wisepen.questionnaire.api.domain.model.QuestionnairePageDefinition;
import com.oriole.wisepen.questionnaire.api.domain.model.QuestionnairePageDefinition.QuestionnaireColumnItem;
import com.oriole.wisepen.questionnaire.api.domain.model.QuestionnaireSubmissionPolicy;
import com.oriole.wisepen.questionnaire.api.domain.model.column.ChoiceColumn;
import com.oriole.wisepen.questionnaire.api.domain.model.column.ResourceColumn;
import com.oriole.wisepen.questionnaire.api.domain.model.column.TableColumn;
import com.oriole.wisepen.questionnaire.api.enums.TableVersionStatus;
import com.oriole.wisepen.questionnaire.domain.entity.TableEntity;
import com.oriole.wisepen.questionnaire.domain.entity.TableVersionEntity;
import com.oriole.wisepen.questionnaire.exception.QuestionnaireError;
import com.oriole.wisepen.questionnaire.repository.CustomTableVersionRepository;
import com.oriole.wisepen.questionnaire.repository.TableRepository;
import com.oriole.wisepen.questionnaire.repository.TableVersionRepository;
import com.oriole.wisepen.questionnaire.service.IQuestionnaireDraftService;
import lombok.RequiredArgsConstructor;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

@Service
@RequiredArgsConstructor
public class QuestionnaireDraftServiceImpl implements IQuestionnaireDraftService {

    private final TableRepository tableRepository;
    private final TableVersionRepository tableVersionRepository;
    private final CustomTableVersionRepository customTableVersionRepository;

    @Override
    public QuestionnaireVersionInfoResponse getQuestionnaireDraft(String resourceId, Integer draftVersion) {
        TableVersionEntity draft = tableVersionRepository.findByResourceIdAndVersion(resourceId, draftVersion)
                .orElseThrow(() -> new ServiceException(QuestionnaireError.TABLE_VERSION_NOT_FOUND));
        return BeanUtil.copyProperties(draft, QuestionnaireVersionInfoResponse.class);
    }

    @Override
    public TableColumn createQuestionnaireColumn(QuestionnaireColumnSaveRequest request) {
        TableVersionEntity draft = requireEditableDraft(request.getResourceId(), request.getVersion());
        TableColumn column = request.getColumn();
        column.setColumnId(IdUtil.fastSimpleUUID());
        if (column.getRequired() == null) {column.setRequired(true);}
        if (column instanceof ResourceColumn resource && resource.getMaxResources() == null) {resource.setMaxResources(1);}

        try {
            if (column instanceof ChoiceColumn choice) {
                choice.assignOptionIds(null);
            }
            column.validateDefinition();
            Object defaultValue = column.getDefaultValue();
            if (defaultValue != null) {
                column.validateValue(defaultValue);
            }
        } catch (IllegalArgumentException e) {
            throw new ServiceException(QuestionnaireError.TABLE_COLUMN_INVALID, e.getMessage());
        }

        List<TableColumn> columns = new ArrayList<>(draft.getColumns());
        columns.add(column);
        if (!customTableVersionRepository.updateDraft(draft, Update.update("columns", columns))) {
            throw new ServiceException(QuestionnaireError.TABLE_VERSION_CONFLICT, "草稿已变更，请刷新后重试");
        }
        return column;
    }

    @Override
    public TableColumn updateQuestionnaireColumn(QuestionnaireColumnSaveRequest request) {
        TableVersionEntity draft = requireEditableDraft(request.getResourceId(), request.getVersion());
        TableColumn column = request.getColumn();
        String columnId = column.getColumnId();
        if (columnId == null || columnId.isBlank()) {
            throw new ServiceException(QuestionnaireError.TABLE_COLUMN_INVALID, "列ID不能为空");
        }
        List<TableColumn> columns = new ArrayList<>(draft.getColumns());
        int columnIndex = requireColumnIndex(columns, columnId);

        try {
            if (column instanceof ChoiceColumn choice) {
                choice.assignOptionIds(columns.get(columnIndex));
            }
            column.validateDefinition();
            Object defaultValue = column.getDefaultValue();
            if (defaultValue != null) {
                column.validateValue(defaultValue);
            }
        } catch (IllegalArgumentException e) {
            throw new ServiceException(QuestionnaireError.TABLE_COLUMN_INVALID, e.getMessage());
        }

        columns.set(columnIndex, column);
        if (!customTableVersionRepository.updateDraft(draft, Update.update("columns", columns))) {
            throw new ServiceException(QuestionnaireError.TABLE_VERSION_CONFLICT, "草稿已变更，请刷新后重试");
        }
        return column;
    }

    @Override
    public void deleteQuestionnaireColumn(QuestionnaireColumnDeleteRequest request) {
        TableVersionEntity draft = requireEditableDraft(request.getResourceId(), request.getVersion());
        String columnId = request.getColumnId();
        List<TableColumn> columns = new ArrayList<>(draft.getColumns());
        int columnIndex = requireColumnIndex(columns, columnId);

        columns.remove(columnIndex);

        // 同一次草稿更新中删除题目及其页面引用，避免页面指向已删除的题目。
        Update update = Update.update("columns", columns);
        if (draft.getPages() != null) {
            for (QuestionnairePageDefinition page : draft.getPages()) {
                page.getItems().removeIf(item -> columnId.equals(item.getColumnId()));
            }
            update.set("pages", draft.getPages());
        }
        if (!customTableVersionRepository.updateDraft(draft, update)) {
            throw new ServiceException(QuestionnaireError.TABLE_VERSION_CONFLICT, "草稿已变更，请刷新后重试");
        }
    }

    @Override
    public List<QuestionnairePageDefinition> updateQuestionnairePages(QuestionnairePagesUpdateRequest request) {
        TableVersionEntity draft = requireEditableDraft(request.getResourceId(), request.getVersion());
        Set<String> columnIds = new HashSet<>();
        for (TableColumn column : draft.getColumns()) {
            columnIds.add(column.getColumnId());
        }

        // pages 仅负责题目布局：每个 columnId 必须存在于 columns，且在所有页面中只能被引用一次。
        Set<String> pageColumnIds = new HashSet<>();
        for (QuestionnairePageDefinition page : request.getPages()) {
            if (page == null || page.getItems() == null) {
                throw new ServiceException(QuestionnaireError.TABLE_COLUMN_INVALID, "页面及其题目列表不能为空");
            }
            for (QuestionnaireColumnItem item : page.getItems()) {
                if (item == null || !columnIds.contains(item.getColumnId())) {
                    throw new ServiceException(QuestionnaireError.TABLE_COLUMN_INVALID,
                            "页面引用的列不存在" + (item == null ? "" : ": " + item.getColumnId()));
                }
                if (!pageColumnIds.add(item.getColumnId())) {
                    throw new ServiceException(QuestionnaireError.TABLE_COLUMN_DUPLICATED);
                }
            }
        }
        List<QuestionnairePageDefinition> pages = new ArrayList<>(request.getPages());
        Comparator<Integer> indexOrder = Comparator.nullsLast(Comparator.naturalOrder());
        pages.sort(Comparator.comparing(QuestionnairePageDefinition::getIndex, indexOrder));

        // 先按前端传入的 index 排序，再将页码和题号规范为连续整数。
        int pageIndex = 1;
        int questionIndex = 1;
        for (QuestionnairePageDefinition page : pages) {
            page.setIndex(pageIndex++);
            if (Boolean.TRUE.equals(page.getRestartQuestionNumbering())) {
                questionIndex = 1;
            }

            List<QuestionnaireColumnItem> items = new ArrayList<>(page.getItems());
            items.sort(Comparator.comparing(QuestionnaireColumnItem::getIndex, indexOrder));
            for (QuestionnaireColumnItem item : items) {
                item.setIndex(questionIndex++);
            }
            page.setItems(items);
        }
        if (!customTableVersionRepository.updateDraft(draft, Update.update("pages", pages))) {
            throw new ServiceException(QuestionnaireError.TABLE_VERSION_CONFLICT, "草稿已变更，请刷新后重试");
        }
        return pages;
    }

    @Override
    public void updateQuestionnaireSubmissionPolicy(QuestionnaireDraftSettingsUpdateRequest request) {
        TableVersionEntity draft = requireEditableDraft(request.getResourceId(), request.getVersion());
        // 起止时间均可缺省；同时设置时，开始时间不得晚于结束时间
        QuestionnaireSubmissionPolicy policy = request.getSubmissionPolicy();
        if (policy.getStartTime() != null && policy.getEndTime() != null && policy.getStartTime().isAfter(policy.getEndTime())) {
            throw new ServiceException(QuestionnaireError.SUBMISSION_POLICY_INVALID, "submission time range invalid");
        }
        Integer maxSubmissionsPerUser = policy.getMaxSubmissionsPerUser();
        if (Boolean.TRUE.equals(policy.getShowAnswersAfterSubmit()) && (maxSubmissionsPerUser == null || maxSubmissionsPerUser <= 0)) {
            throw new ServiceException(QuestionnaireError.SUBMISSION_POLICY_INVALID,
                    "开启提交后查看答案时，每人最大提交次数必须设置且为正整数");
        }
        Update update = Update.update("submissionPolicy", policy);
        if (request.getDescription() != null) {
            update.set("description", request.getDescription());
        }
        if (request.getCompletionMessage() != null) {
            update.set("completionMessage", request.getCompletionMessage());
        }
        if (!customTableVersionRepository.updateDraft(draft, update)) {
            throw new ServiceException(QuestionnaireError.TABLE_VERSION_CONFLICT, "草稿已变更，请刷新后重试");
        }
    }

    /**
     * 读取请求指定的可编辑草稿。草稿版本固定为当前发布版本加一，且记录状态必须为 DRAFT。
     */
    private TableVersionEntity requireEditableDraft(String resourceId, Integer version) {
        TableEntity table = tableRepository.findById(resourceId)
                .orElseThrow(() -> new ServiceException(QuestionnaireError.TABLE_NOT_FOUND));
        int draftVersion = table.getVersion() + 1;
        if (version != draftVersion) {
            throw new ServiceException(QuestionnaireError.TABLE_VERSION_CONFLICT);
        }
        TableVersionEntity draft = tableVersionRepository.findByResourceIdAndVersion(resourceId, draftVersion)
                .orElseThrow(() -> new ServiceException(QuestionnaireError.TABLE_VERSION_NOT_FOUND));
        if (draft.getStatus() != TableVersionStatus.DRAFT) {
            throw new ServiceException(QuestionnaireError.TABLE_VERSION_STATUS_INVALID);
        }
        return draft;
    }

    /** 按 columnId 定位题目在草稿列表中的下标，找不到时抛出 TABLE_COLUMN_INVALID。 */
    private int requireColumnIndex(List<TableColumn> columns, String columnId) {
        for (int i = 0; i < columns.size(); i++) {
            if (columnId.equals(columns.get(i).getColumnId())) {
                return i;
            }
        }
        throw new ServiceException(QuestionnaireError.TABLE_COLUMN_INVALID, "列不存在: " + columnId);
    }
}
