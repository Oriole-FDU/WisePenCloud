package com.oriole.wisepen.system.service;

import com.oriole.wisepen.common.core.domain.PageR;
import com.oriole.wisepen.system.api.domain.dto.req.BatchTaskCreateRequest;
import com.oriole.wisepen.system.api.domain.dto.res.BatchTaskItemResponse;
import com.oriole.wisepen.system.api.domain.dto.res.BatchTaskResponse;
import com.oriole.wisepen.system.api.enums.BatchTaskItemStatus;
import com.oriole.wisepen.system.api.enums.BatchTaskStatus;
import com.oriole.wisepen.system.api.enums.BatchTaskType;

public interface BatchTaskService {

    Long createTask(BatchTaskCreateRequest request, Long operatorUserId);

    void startTask(Long taskId);

    void stopTask(Long taskId);

    void deleteTask(Long taskId, Long operatorUserId);

    PageR<BatchTaskResponse> listTasks(Long taskId, BatchTaskType type, BatchTaskStatus status, int page, int size);

    BatchTaskResponse getTaskInfo(Long taskId);

    PageR<BatchTaskItemResponse> listTaskItems(Long taskId, BatchTaskItemStatus status, int page, int size);
}
