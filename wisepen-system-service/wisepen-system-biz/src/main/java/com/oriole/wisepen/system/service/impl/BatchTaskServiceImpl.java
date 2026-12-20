package com.oriole.wisepen.system.service.impl;

import cn.hutool.core.bean.BeanUtil;
import cn.hutool.core.bean.copier.CopyOptions;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.oriole.wisepen.common.core.domain.PageR;
import com.oriole.wisepen.common.core.exception.ServiceException;
import com.oriole.wisepen.system.api.domain.dto.req.BatchTaskCreateRequest;
import com.oriole.wisepen.system.api.domain.dto.res.BatchTaskItemResponse;
import com.oriole.wisepen.system.api.domain.dto.res.BatchTaskResponse;
import com.oriole.wisepen.system.api.enums.BatchTaskItemStatus;
import com.oriole.wisepen.system.api.enums.BatchTaskType;
import com.oriole.wisepen.system.api.enums.BatchTaskStatus;
import com.oriole.wisepen.system.domain.entity.BatchTaskEntity;
import com.oriole.wisepen.system.domain.entity.BatchTaskItemEntity;
import com.oriole.wisepen.system.excpetion.SysError;
import com.oriole.wisepen.system.mapper.BatchTaskItemMapper;
import com.oriole.wisepen.system.mapper.BatchTaskMapper;
import com.oriole.wisepen.system.service.BatchTaskExecutionService;
import com.oriole.wisepen.system.service.BatchTaskService;
import com.oriole.wisepen.system.service.batch.BatchTaskExecutor;
import com.oriole.wisepen.system.service.batch.BatchTaskExecutorRegistry;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

@Slf4j
@Service
@RequiredArgsConstructor
public class BatchTaskServiceImpl implements BatchTaskService {

    private static final int INSERT_BATCH_SIZE = 500;

    private final BatchTaskMapper batchTaskMapper;
    private final BatchTaskItemMapper batchTaskItemMapper;
    private final BatchTaskExecutionService batchTaskExecutionService;
    private final BatchTaskExecutorRegistry executorRegistry;
    private final ObjectMapper objectMapper;
    private final TransactionTemplate transactionTemplate;

    @Override
    public Long createTask(BatchTaskCreateRequest request, Long operatorUserId) {

        BatchTaskEntity task = new BatchTaskEntity();
        BeanUtil.copyProperties(request, task, CopyOptions.create().setIgnoreProperties("meta"));

        task.setName(request.getName().trim());
        task.setStatus(BatchTaskStatus.CREATED);
        task.setOperatorUserId(operatorUserId);

        try {
            task.setMeta(objectMapper.writeValueAsString(request.getMeta()));
        } catch (JsonProcessingException e) {
            throw new ServiceException(SysError.BATCH_TASK_META_INVALID);
        }

        // 分解子任务
        BatchTaskExecutor executor = executorRegistry.get(request.getType());
        List<BatchTaskItemEntity> items = executor.expandTask(task);

        if (task.getMeta() == null || items == null || items.isEmpty()) {
            throw new ServiceException(SysError.BATCH_TASK_META_INVALID);
        }

        Long taskId = transactionTemplate.execute(status -> {
            batchTaskMapper.insert(task);
            LocalDateTime now = LocalDateTime.now();
            for (BatchTaskItemEntity item : items) {
                item.setTaskId(task.getId());
                if (item.getStatus() == BatchTaskItemStatus.FAILED) item.setFinishTime(now);
                item.setCreateTime(now);
                item.setUpdateTime(now);
            }
            // 批量插入 BatchTaskItem 表
            for (int start = 0; start < items.size(); start += INSERT_BATCH_SIZE) {
                batchTaskItemMapper.insertBatch(items.subList(
                        start, Math.min(start + INSERT_BATCH_SIZE, items.size())));
            }
            return task.getId();
        });
        log.info("batch task created. taskId={} type={} operatorUserId={} items={}",
                taskId, request.getType(), operatorUserId, items.size());
        return taskId;
    }

    @Override
    public void startTask(Long taskId) {
        BatchTaskEntity task = getTaskEntity(taskId);
        // 任务已经在运行或等待调度
        if (task.getStatus() == BatchTaskStatus.PENDING || task.getStatus() == BatchTaskStatus.RUNNING) {
            return;
        }

        BatchTaskStatus targetStatus;
        if (task.getStatus() == BatchTaskStatus.CREATED) { // 如原状态是 CREATED
            targetStatus = BatchTaskStatus.PENDING;// 转为 PENDING
        } else if (task.getStatus() == BatchTaskStatus.PAUSING
                || task.getStatus() == BatchTaskStatus.PAUSED) { // 如原状态是 PAUSING 或 PAUSED
            targetStatus = BatchTaskStatus.RUNNING;// 转为 RUNNING
        } else {
            throw new ServiceException(SysError.BATCH_TASK_STATE_INVALID); // 否则报错
        }
        // 更新状态
        LocalDateTime now = LocalDateTime.now();
        LambdaUpdateWrapper<BatchTaskEntity> updateWrapper = Wrappers.<BatchTaskEntity>lambdaUpdate()
                .eq(BatchTaskEntity::getId, taskId)
                .isNull(BatchTaskEntity::getDeletedAt)
                .set(BatchTaskEntity::getStatus, targetStatus)
                .set(BatchTaskEntity::getUpdateTime, now);
        if (task.getStatus() == BatchTaskStatus.CREATED) {
            updateWrapper.eq(BatchTaskEntity::getStatus, BatchTaskStatus.CREATED)
                    .set(BatchTaskEntity::getStartTime, now);
        } else {
            // PAUSING 可能在更新前收敛为 PAUSED，恢复操作同时接受这两个来源状态
            updateWrapper.in(BatchTaskEntity::getStatus,
                    BatchTaskStatus.PAUSING, BatchTaskStatus.PAUSED);
        }

        int updated = batchTaskMapper.update(null, updateWrapper);
        if (updated == 0) {
            // 可能是并发，进行检查
            BatchTaskStatus currentStatus = getTaskEntity(taskId).getStatus();
            if (currentStatus != BatchTaskStatus.PENDING && currentStatus != BatchTaskStatus.RUNNING) {
                throw new ServiceException(SysError.BATCH_TASK_STATE_INVALID);
            }
        } else {
            log.info("batch task status changed. taskId={} from={} to={}",
                    taskId, task.getStatus(), targetStatus);
        }
        batchTaskExecutionService.reconcileTaskStatus(taskId);
    }

    @Override
    public void stopTask(Long taskId) {
        BatchTaskEntity task = getTaskEntity(taskId);
        // 如任务处在 PAUSING 或 PAUSED，则仅刷新状态
        if (task.getStatus() == BatchTaskStatus.PAUSING || task.getStatus() == BatchTaskStatus.PAUSED) {
            batchTaskExecutionService.reconcileTaskStatus(taskId);
            return;
        }
        // 不能停止一个不在 PENDING 也不在 RUNNING 的任务
        if (task.getStatus() != BatchTaskStatus.PENDING && task.getStatus() != BatchTaskStatus.RUNNING) {
            throw new ServiceException(SysError.BATCH_TASK_STATE_INVALID);
        }

        // 更新状态
        LocalDateTime now = LocalDateTime.now();
        int updated = batchTaskMapper.update(null, Wrappers.<BatchTaskEntity>lambdaUpdate()
                .eq(BatchTaskEntity::getId, taskId)
                .in(BatchTaskEntity::getStatus, BatchTaskStatus.PENDING, BatchTaskStatus.RUNNING)
                .isNull(BatchTaskEntity::getDeletedAt)
                .set(BatchTaskEntity::getStatus, BatchTaskStatus.PAUSING)
                .set(BatchTaskEntity::getUpdateTime, now));
        if (updated == 0) {
            // 可能是并发，进行检查
            BatchTaskStatus currentStatus = getTaskEntity(taskId).getStatus();
            if (currentStatus != BatchTaskStatus.PAUSING && currentStatus != BatchTaskStatus.PAUSED) {
                throw new ServiceException(SysError.BATCH_TASK_STATE_INVALID);
            }
        } else {
            log.info("batch task status changed. taskId={} from={} to={}",
                    taskId, task.getStatus(), BatchTaskStatus.PAUSING);
        }
        batchTaskExecutionService.reconcileTaskStatus(taskId);
    }

    @Override
    public void deleteTask(Long taskId, Long operatorUserId) {
        BatchTaskEntity task = getTaskEntity(taskId);
        // 任务是否已经结束 或 刚创建 或 已经被成功暂停
        boolean deletable = task.getStatus() == BatchTaskStatus.CREATED
                || task.getStatus() == BatchTaskStatus.PAUSED
                || task.getStatus().isTerminal();
        if (!deletable) { // 不在上述状态不能删除
            throw new ServiceException(SysError.BATCH_TASK_STATE_INVALID);
        }

        // 更新状态
        LocalDateTime now = LocalDateTime.now();
        int updated = batchTaskMapper.update(null, Wrappers.<BatchTaskEntity>lambdaUpdate()
                .eq(BatchTaskEntity::getId, taskId)
                .eq(BatchTaskEntity::getStatus, task.getStatus())
                .isNull(BatchTaskEntity::getDeletedAt)
                .set(BatchTaskEntity::getDeletedAt, now)
                .set(BatchTaskEntity::getDeletedBy, operatorUserId)
                .set(BatchTaskEntity::getUpdateTime, now));
        if (updated == 0) {
            throw new ServiceException(SysError.BATCH_TASK_STATE_INVALID);
        }
        log.info("batch task deleted. taskId={} status={} operatorUserId={}",
                taskId, task.getStatus(), operatorUserId);
    }

    @Override
    public PageR<BatchTaskResponse> listTasks(Long taskId, BatchTaskType type, BatchTaskStatus status,
                                               int page, int size) {
        // 大批量注册参数不应进入列表查询、序列化或审计。
        LambdaQueryWrapper<BatchTaskEntity> query = Wrappers.<BatchTaskEntity>lambdaQuery()
                .select(BatchTaskEntity::getId, BatchTaskEntity::getName, BatchTaskEntity::getType,
                        BatchTaskEntity::getStatus, BatchTaskEntity::getOperatorUserId,
                        BatchTaskEntity::getCreateTime, BatchTaskEntity::getStartTime, BatchTaskEntity::getFinishTime)
                .isNull(BatchTaskEntity::getDeletedAt)
                .eq(taskId != null, BatchTaskEntity::getId, taskId)
                .eq(type != null, BatchTaskEntity::getType, type)
                .eq(status != null, BatchTaskEntity::getStatus, status)
                .orderByDesc(BatchTaskEntity::getCreateTime, BatchTaskEntity::getId);
        IPage<BatchTaskEntity> result = batchTaskMapper.selectPage(new Page<>(page, size), query);
        PageR<BatchTaskResponse> response = new PageR<>(result.getTotal(), page, size);
        response.addAll(summarize(result.getRecords()));
        return response;
    }

    private List<BatchTaskResponse> summarize(List<BatchTaskEntity> tasks) {
        if (tasks.isEmpty()) return List.of();
        List<Long> ids = tasks.stream().map(BatchTaskEntity::getId).toList();
        Map<Long, BatchTaskResponse> counts = batchTaskItemMapper.countByTaskIds(ids).stream()
                .collect(Collectors.toMap(BatchTaskResponse::getTaskId, Function.identity()));
        return tasks.stream().map(task -> {
            BatchTaskResponse row = counts.getOrDefault(task.getId(), new BatchTaskResponse());
            row.setTaskId(task.getId());
            row.setType(task.getType());
            row.setName(task.getName());
            row.setStatus(task.getStatus());
            row.setOperatorUserId(task.getOperatorUserId());
            row.setCreateTime(task.getCreateTime());
            row.setStartTime(task.getStartTime());
            row.setFinishTime(task.getFinishTime());
            row.setMeta(Map.of());
            return row;
        }).toList();
    }

    @Override
    public BatchTaskResponse getTaskInfo(Long taskId) {
        BatchTaskEntity task = getTaskEntity(taskId);
        BatchTaskResponse response = summarize(List.of(task)).getFirst();
        if (task.getType() == BatchTaskType.RESOURCE_FORK) {
            response.setMeta(readJson(task.getMeta()));
        }
        return response;
    }

    @Override
    public PageR<BatchTaskItemResponse> listTaskItems(Long taskId, BatchTaskItemStatus status, int page, int size) {
        BatchTaskEntity task = getTaskEntity(taskId);
        LambdaQueryWrapper<BatchTaskItemEntity> wrapper = Wrappers.<BatchTaskItemEntity>lambdaQuery()
                .eq(BatchTaskItemEntity::getTaskId, taskId)
                .eq(status != null, BatchTaskItemEntity::getStatus, status)
                .orderByAsc(BatchTaskItemEntity::getId);

        IPage<BatchTaskItemEntity> result = batchTaskItemMapper.selectPage(new Page<>(page, size), wrapper);
        PageR<BatchTaskItemResponse> response = new PageR<>(result.getTotal(), page, size);

        response.addAll(result.getRecords().stream().map(item -> {
            BatchTaskItemResponse itemResponse = BeanUtil.copyProperties(
                    item, BatchTaskItemResponse.class, "meta", "result");
            itemResponse.setItemId(item.getId());
            if (task.getType() == BatchTaskType.USER_REGISTER) {
                // 历史任务可能包含密码与联系方式，只展示定位失败行所需的用户名。
                try {
                    String username = objectMapper.readTree(item.getMeta()).at("/users/0/username").asText("");
                    itemResponse.setMeta(Map.of("username", username));
                } catch (JsonProcessingException e) {
                    throw new ServiceException(SysError.BATCH_TASK_META_INVALID);
                }
            } else {
                itemResponse.setMeta(readJson(item.getMeta()));
            }
            Map<String, Object> resultFields = readJson(item.getResult());
            // 历史执行器将 Long 写成 JSON 数字，不能让浏览器丢失精度。
            resultFields.computeIfPresent("userId", (key, value) -> value.toString());
            resultFields.computeIfPresent("targetUserId", (key, value) -> value.toString());
            itemResponse.setResult(resultFields);
            return itemResponse;
        }).toList());

        return response;
    }

    private BatchTaskEntity getTaskEntity(Long taskId) {
        BatchTaskEntity task = batchTaskMapper.selectOne(Wrappers.<BatchTaskEntity>lambdaQuery()
                .eq(BatchTaskEntity::getId, taskId)
                .isNull(BatchTaskEntity::getDeletedAt));
        if (task == null) throw new ServiceException(SysError.BATCH_TASK_NOT_FOUND);
        return task;
    }

    private Map<String, Object> readJson(String value) {
        if (value == null) return new HashMap<>();
        try {
            return objectMapper.readValue(value, new TypeReference<>() {
            });
        } catch (JsonProcessingException e) {
            throw new ServiceException(SysError.BATCH_TASK_META_INVALID);
        }
    }
}
