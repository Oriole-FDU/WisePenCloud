package com.oriole.wisepen.questionnaire.service;

import com.oriole.wisepen.questionnaire.api.domain.dto.req.QuestionnaireColumnDeleteRequest;
import com.oriole.wisepen.questionnaire.api.domain.dto.req.QuestionnaireColumnSaveRequest;
import com.oriole.wisepen.questionnaire.api.domain.dto.req.QuestionnaireDraftSettingsUpdateRequest;
import com.oriole.wisepen.questionnaire.api.domain.dto.req.QuestionnairePagesUpdateRequest;
import com.oriole.wisepen.questionnaire.api.domain.dto.res.QuestionnaireVersionInfoResponse;
import com.oriole.wisepen.questionnaire.api.domain.model.QuestionnairePageDefinition;
import com.oriole.wisepen.questionnaire.api.domain.model.column.TableColumn;

import java.util.List;

/**
 * 问卷草稿查询与编辑服务。
 */
public interface IQuestionnaireDraftService {

    QuestionnaireVersionInfoResponse getQuestionnaireDraft(String resourceId, Integer draftVersion);

    TableColumn createQuestionnaireColumn(QuestionnaireColumnSaveRequest request);

    TableColumn updateQuestionnaireColumn(QuestionnaireColumnSaveRequest request);

    void deleteQuestionnaireColumn(QuestionnaireColumnDeleteRequest request);

    List<QuestionnairePageDefinition> updateQuestionnairePages(QuestionnairePagesUpdateRequest request);

    void updateQuestionnaireSubmissionPolicy(QuestionnaireDraftSettingsUpdateRequest request);
}
