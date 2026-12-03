package com.oriole.wisepen.questionnaire.controller;

import com.oriole.wisepen.common.core.context.SecurityContextHolder;
import com.oriole.wisepen.common.core.domain.R;
import com.oriole.wisepen.common.core.domain.enums.BusinessType;
import com.oriole.wisepen.common.core.exception.ServiceException;
import com.oriole.wisepen.common.log.annotation.Log;
import com.oriole.wisepen.common.security.annotation.CheckRole;
import com.oriole.wisepen.questionnaire.api.domain.dto.req.QuestionnaireColumnDeleteRequest;
import com.oriole.wisepen.questionnaire.api.domain.dto.req.QuestionnaireColumnSaveRequest;
import com.oriole.wisepen.questionnaire.api.domain.dto.req.QuestionnaireDraftSettingsUpdateRequest;
import com.oriole.wisepen.questionnaire.api.domain.dto.req.QuestionnairePagesUpdateRequest;
import com.oriole.wisepen.questionnaire.api.domain.dto.res.QuestionnaireInfoResponse;
import com.oriole.wisepen.questionnaire.api.domain.dto.res.QuestionnaireVersionInfoResponse;
import com.oriole.wisepen.questionnaire.api.domain.model.QuestionnairePageDefinition;
import com.oriole.wisepen.questionnaire.api.domain.model.column.TableColumn;
import com.oriole.wisepen.questionnaire.domain.entity.TableEntity;
import com.oriole.wisepen.questionnaire.exception.QuestionnaireError;
import com.oriole.wisepen.questionnaire.service.IQuestionnaireDraftService;
import com.oriole.wisepen.questionnaire.service.IQuestionnaireService;
import com.oriole.wisepen.resource.domain.dto.ResourceCheckPermissionReqDTO;
import com.oriole.wisepen.resource.domain.dto.ResourceCheckPermissionResDTO;
import com.oriole.wisepen.resource.domain.dto.ResourceInfoGetReqDTO;
import com.oriole.wisepen.resource.domain.dto.res.ResourceItemResponse;
import com.oriole.wisepen.resource.enums.ResourceAction;
import com.oriole.wisepen.resource.feign.RemoteResourceService;
import com.oriole.wisepen.user.api.domain.base.UserDisplayBase;
import com.oriole.wisepen.user.api.feign.RemoteUserService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

@Tag(name = "问卷草稿", description = "问卷草稿查询及题目、页面与提交策略编辑")
@RestController
@RequestMapping("/questionnaire")
@RequiredArgsConstructor
@Validated
public class QuestionnaireDraftController {
    private final IQuestionnaireDraftService questionnaireDraftService;
    private final IQuestionnaireService questionnaireService;
    private final RemoteResourceService remoteResourceService;
    private final RemoteUserService remoteUserService;

    @Operation(
            summary = "获取问卷草稿",
            description = """
                    - 用途：为问卷编辑页提供当前可编辑草稿及资源信息。
                    - 请求：resourceId 指定问卷资源。
                    - 约束：当前用户必须已登录并拥有目标资源 EDIT 动作；草稿版本固定为当前发布版本加 1。
                    - 处理：获取资源详情并校验 EDIT 权限，读取主档作者及当前草稿，批量补充作者展示信息；不修改问卷数据。
                    - 失败：未登录 -> PermissionError.NOT_LOGIN；资源不存在 -> ResourceError.RESOURCE_NOT_FOUND；无 EDIT 权限 -> QuestionnaireError.QUESTIONNAIRE_PERMISSION_DENIED；
                           问卷主档不存在 -> QuestionnaireError.TABLE_NOT_FOUND；草稿不存在 -> QuestionnaireError.TABLE_VERSION_NOT_FOUND。
                    - 响应：resourceInfo 返回资源详情，questionnaireVersionInfo 返回草稿版本号及完整问卷定义，内含 questionnaireType。authorsDisplay 返回作者 ID 到展示信息的映射，查询失败时为 null。
                    """
    )
    @CheckRole
    @GetMapping("/getQuestionnaireDraft")
    public R<QuestionnaireInfoResponse> getQuestionnaireDraft(@RequestParam String resourceId) {
        ResourceItemResponse resourceInfo = remoteResourceService.getResourceInfo(new ResourceInfoGetReqDTO(
                resourceId, SecurityContextHolder.getUserId(), SecurityContextHolder.getGroupRoleMap(), null)).getData();
        if (resourceInfo == null || resourceInfo.getCurrentActions() == null || !resourceInfo.getCurrentActions().contains(ResourceAction.EDIT)) {
            throw new ServiceException(QuestionnaireError.QUESTIONNAIRE_PERMISSION_DENIED);
        }

        TableEntity questionnaireInfo = questionnaireService.getQuestionnaireInfo(resourceId);
        QuestionnaireVersionInfoResponse questionnaireVersionInfo = questionnaireDraftService.getQuestionnaireDraft(resourceId, questionnaireInfo.getVersion() + 1);

        Map<Long, UserDisplayBase> authorsDisplay = null;
        try {
            authorsDisplay = remoteUserService.getUserDisplayInfo(questionnaireInfo.getAuthors()).getData();
        } catch (Exception ignored) {
        }

        QuestionnaireInfoResponse response = QuestionnaireInfoResponse.builder()
                .resourceInfo(resourceInfo)
                .questionnaireVersionInfo(questionnaireVersionInfo)
                .authorsDisplay(authorsDisplay)
                .build();
        return R.ok(response);
    }

    @Operation(
            summary = "创建草稿题目",
            description = """
                    - 用途：在当前草稿添加一道题目。
                    - 请求：resourceId 和 version 标识草稿。column.type 指定题型，column 携带题目配置。创建时省略 columnId 和 optionId。选择题必传 column.multiple，false 为单选，true 为多选。选择题的 defaultValue 可在取得 optionId 后通过更新接口设置。
                    - 约束：当前用户必须拥有 EDIT 动作，version 必须匹配当前 DRAFT 版本。题型配置和默认值必须合法。单选题和多选题均至少配置一个选项。多选题的 minSelections 和 maxSelections 可选，配置时分别至少为 1 和 2，且不能超过选项总数。只有一个选项的多选题应省略 maxSelections。两者均配置时，minSelections 不得超过 maxSelections。
                    - 处理：为题目和选择题的每个选项生成 UUID。required 省略时默认为 true，通过题目定义和默认值校验后保存。
                    - 失败：无 EDIT 权限 -> QuestionnaireError.QUESTIONNAIRE_PERMISSION_DENIED；草稿版本不匹配或并发更新 -> QuestionnaireError.TABLE_VERSION_CONFLICT；目标状态非法 -> QuestionnaireError.TABLE_VERSION_STATUS_INVALID；题目定义或默认值非法 -> QuestionnaireError.TABLE_COLUMN_INVALID。
                    - 响应：data 为保存后的完整题目，包含新生成的 ID。
                    """
    )
    @Log(title = "创建草稿题目", businessType = BusinessType.INSERT, isSaveRequestData = false, isSaveResponseData = false)
    @CheckRole
    @PostMapping("/createQuestionnaireColumn")
    public R<TableColumn> createQuestionnaireColumn(@Validated @RequestBody QuestionnaireColumnSaveRequest request) {
        ResourceCheckPermissionResDTO permission = remoteResourceService.checkResPermission(ResourceCheckPermissionReqDTO.builder()
                .resourceId(request.getResourceId()).userId(SecurityContextHolder.getUserId()).groupRoles(SecurityContextHolder.getGroupRoleMap()).targetVersion(null).build()).getData();
        if (permission == null || permission.getAllowedActions() == null || !permission.getAllowedActions().contains(ResourceAction.EDIT)) {
            throw new ServiceException(QuestionnaireError.QUESTIONNAIRE_PERMISSION_DENIED);
        }

        return R.ok(questionnaireDraftService.createQuestionnaireColumn(request));
    }

    @Operation(
            summary = "更新草稿题目",
            description = """
                    - 用途：保存一道现有题目的编辑内容。
                    - 请求：resourceId 和 version 标识草稿。column 传入含原 columnId 和 type 的完整题目定义。选择题必传 column.multiple，false 为单选，true 为多选。传入修改后的完整选项列表，已有选项携带原 optionId，新增选项省略 optionId。
                    - 约束：当前用户必须拥有 EDIT 动作。题目必须存在，题型配置和默认值必须合法。单选题和多选题均至少配置一个选项。多选题的 minSelections 和 maxSelections 可选，配置时分别至少为 1 和 2，且不能超过选项总数。只有一个选项的多选题应省略 maxSelections。两者均配置时，minSelections 不得超过 maxSelections。
                    - 处理：按 columnId 替换这道题目的定义。为新增选项生成 UUID，保留已有选项的 ID，移除列表中省略的旧选项。省略的可选题目字段清空。
                    - 失败：草稿版本不匹配或并发更新 -> QuestionnaireError.TABLE_VERSION_CONFLICT；题目不存在、配置或默认值非法 -> QuestionnaireError.TABLE_COLUMN_INVALID。
                    - 响应：data 为保存后的完整题目。
                    """
    )
    @Log(title = "更新草稿题目", businessType = BusinessType.UPDATE, isSaveRequestData = false, isSaveResponseData = false)
    @CheckRole
    @PostMapping("/updateQuestionnaireColumn")
    public R<TableColumn> updateQuestionnaireColumn(@Validated @RequestBody QuestionnaireColumnSaveRequest request) {
        ResourceCheckPermissionResDTO permission = remoteResourceService.checkResPermission(ResourceCheckPermissionReqDTO.builder()
                .resourceId(request.getResourceId()).userId(SecurityContextHolder.getUserId()).groupRoles(SecurityContextHolder.getGroupRoleMap()).targetVersion(null).build()).getData();
        if (permission == null || permission.getAllowedActions() == null || !permission.getAllowedActions().contains(ResourceAction.EDIT)) {
            throw new ServiceException(QuestionnaireError.QUESTIONNAIRE_PERMISSION_DENIED);
        }

        return R.ok(questionnaireDraftService.updateQuestionnaireColumn(request));
    }

    @Operation(
            summary = "删除草稿题目",
            description = """
                    - 用途：从当前草稿移除一道题目。
                    - 请求：resourceId 和 version 标识草稿，columnId 指定题目。
                    - 约束：当前用户必须拥有 EDIT 动作，目标题目必须存在于当前草稿。
                    - 处理：同时删除题目定义和草稿页面中的对应引用。
                    - 失败：草稿版本不匹配或并发更新 -> QuestionnaireError.TABLE_VERSION_CONFLICT；题目不存在 -> QuestionnaireError.TABLE_COLUMN_INVALID。
                    - 响应：成功时返回空结果。
                    """
    )
    @Log(title = "删除草稿题目", businessType = BusinessType.DELETE, isSaveRequestData = false)
    @CheckRole
    @PostMapping("/deleteQuestionnaireColumn")
    public R<Void> deleteQuestionnaireColumn(@Validated @RequestBody QuestionnaireColumnDeleteRequest request) {
        ResourceCheckPermissionResDTO permission = remoteResourceService.checkResPermission(ResourceCheckPermissionReqDTO.builder()
                .resourceId(request.getResourceId()).userId(SecurityContextHolder.getUserId()).groupRoles(SecurityContextHolder.getGroupRoleMap()).targetVersion(null).build()).getData();
        if (permission == null || permission.getAllowedActions() == null || !permission.getAllowedActions().contains(ResourceAction.EDIT)) {
            throw new ServiceException(QuestionnaireError.QUESTIONNAIRE_PERMISSION_DENIED);
        }

        questionnaireDraftService.deleteQuestionnaireColumn(request);
        return R.ok();
    }

    @Operation(
            summary = "更新草稿页面",
            description = """
                    - 用途：保存当前草稿的页面编排。
                    - 请求：resourceId 和 version 标识草稿。pages 传完整页面列表，空列表清空页面。页面可选传 restartQuestionNumbering，true 表示本页题号从 1 开始，false 或省略表示接续上一页。
                    - 约束：当前用户必须拥有 EDIT 动作。页面通过 columnId 引用现有题目，每题最多引用一次。
                    - 处理：页面和页内题目分别按传入的 index 升序排列。未传 index 的元素排在末尾，相同 index 保留请求顺序。页码从 1 连续编号，题号从 1 开始并按 restartQuestionNumbering 决定是否在本页重新编号。保存排序后的列表和新编号。
                    - 失败：草稿版本不匹配或并发更新 -> QuestionnaireError.TABLE_VERSION_CONFLICT；页面或题目引用非法 -> QuestionnaireError.TABLE_COLUMN_INVALID；重复引用 -> QuestionnaireError.TABLE_COLUMN_DUPLICATED。
                    - 响应：data 为保存后的页面列表，包含重排后的页码和题号。清空页面时返回空列表。
                    """
    )
    @Log(title = "更新草稿页面", businessType = BusinessType.UPDATE, isSaveRequestData = false)
    @CheckRole
    @PostMapping("/updateQuestionnairePages")
    public R<List<QuestionnairePageDefinition>> updateQuestionnairePages(@Validated @RequestBody QuestionnairePagesUpdateRequest request) {
        ResourceCheckPermissionResDTO permission = remoteResourceService.checkResPermission(ResourceCheckPermissionReqDTO.builder()
                .resourceId(request.getResourceId()).userId(SecurityContextHolder.getUserId()).groupRoles(SecurityContextHolder.getGroupRoleMap()).targetVersion(null).build()).getData();
        if (permission == null || permission.getAllowedActions() == null || !permission.getAllowedActions().contains(ResourceAction.EDIT)) {
            throw new ServiceException(QuestionnaireError.QUESTIONNAIRE_PERMISSION_DENIED);
        }

        return R.ok(questionnaireDraftService.updateQuestionnairePages(request));
    }

    @Operation(
            summary = "更新草稿提交策略",
            description = """
                    - 用途：保存当前草稿的填写和提交规则、问卷描述及提交完成文案。
                    - 请求：resourceId 和 version 标识草稿。submissionPolicy 传完整策略，maxSubmissionsPerUser 为 null 表示不限次数，showAnswersAfterSubmit 仅在为 true 时开启。description 和 completionMessage 可选，省略或为 null 时保留原值，空字符串清空对应字段。
                    - 约束：当前用户必须拥有 EDIT 动作。开始和结束时间同时设置时，开始时间不得晚于结束时间。showAnswersAfterSubmit 为 true 时，maxSubmissionsPerUser 必须为正整数。
                    - 处理：更新草稿的提交策略，并保存一同提交的问卷描述和完成文案。
                    - 失败：草稿版本不匹配或并发更新 -> QuestionnaireError.TABLE_VERSION_CONFLICT；时间范围或答案展示配置非法 -> QuestionnaireError.SUBMISSION_POLICY_INVALID。
                    - 响应：成功时返回空结果。
                    """
    )
    @Log(title = "更新草稿提交策略", businessType = BusinessType.UPDATE, isSaveRequestData = false)
    @CheckRole
    @PostMapping("/updateQuestionnaireSubmissionPolicy")
    public R<Void> updateQuestionnaireSubmissionPolicy(@Validated @RequestBody QuestionnaireDraftSettingsUpdateRequest request) {
        ResourceCheckPermissionResDTO permission = remoteResourceService.checkResPermission(ResourceCheckPermissionReqDTO.builder()
                .resourceId(request.getResourceId()).userId(SecurityContextHolder.getUserId()).groupRoles(SecurityContextHolder.getGroupRoleMap()).targetVersion(null).build()).getData();
        if (permission == null || permission.getAllowedActions() == null || !permission.getAllowedActions().contains(ResourceAction.EDIT)) {
            throw new ServiceException(QuestionnaireError.QUESTIONNAIRE_PERMISSION_DENIED);
        }

        questionnaireDraftService.updateQuestionnaireSubmissionPolicy(request);
        return R.ok();
    }
}
