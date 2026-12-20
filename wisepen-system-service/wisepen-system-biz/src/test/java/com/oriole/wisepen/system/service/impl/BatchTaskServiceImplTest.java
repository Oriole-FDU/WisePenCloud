package com.oriole.wisepen.system.service.impl;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.conditions.Wrapper;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.oriole.wisepen.common.core.exception.ServiceException;
import com.oriole.wisepen.system.api.domain.dto.res.BatchTaskResponse;
import com.oriole.wisepen.system.api.enums.BatchTaskItemStatus;
import com.oriole.wisepen.system.api.enums.BatchTaskStatus;
import com.oriole.wisepen.system.api.enums.BatchTaskType;
import com.oriole.wisepen.system.domain.entity.BatchTaskEntity;
import com.oriole.wisepen.system.domain.entity.BatchTaskItemEntity;
import com.oriole.wisepen.system.mapper.BatchTaskItemMapper;
import com.oriole.wisepen.system.mapper.BatchTaskMapper;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class BatchTaskServiceImplTest {
    private final BatchTaskMapper tasks = mock(BatchTaskMapper.class);
    private final BatchTaskItemMapper items = mock(BatchTaskItemMapper.class);
    private final BatchTaskServiceImpl service = new BatchTaskServiceImpl(
            tasks, items, null, null, new ObjectMapper(), null);

    @BeforeAll
    static void prepareMappings() {
        for (Class<?> type : List.of(BatchTaskEntity.class, BatchTaskItemEntity.class)) {
            TableInfoHelper.initTableInfo(new MapperBuilderAssistant(new MybatisConfiguration(), ""), type);
        }
    }

    private BatchTaskEntity task(long id) {
        return BatchTaskEntity.builder().id(id).type(BatchTaskType.USER_REGISTER)
                .status(BatchTaskStatus.RUNNING).name("批量注册").meta("{}").build();
    }

    @Test
    void listFiltersAndAggregatesOnlyCurrentPage() {
        Page<BatchTaskEntity> page = new Page<>(2, 2, 4);
        page.setRecords(List.of(task(8), task(7)));
        doAnswer(call -> {
            Wrapper<BatchTaskEntity> query = call.getArgument(1);
            String sql = query.getSqlSegment().toLowerCase();
            assertTrue(sql.contains("deleted_at is null"));
            assertTrue(sql.contains("status =") && sql.contains("type =") && sql.contains("id desc"));
            assertFalse(query.getSqlSelect().contains("meta"));
            return page;
        }).when(tasks).selectPage(any(), any());
        BatchTaskResponse counts = new BatchTaskResponse();
        counts.setTaskId(7L);
        counts.setFailedCount(2);
        counts.setTotalCount(2);
        when(items.countByTaskIds(List.of(8L, 7L))).thenReturn(List.of(counts));
        var result = service.listTasks(null, BatchTaskType.USER_REGISTER, BatchTaskStatus.RUNNING, 2, 2);
        assertEquals(4, result.getTotal());
        assertEquals(8L, result.getList().getFirst().getTaskId());
        assertEquals(2, result.getList().getLast().getFailedCount());
        verify(items).countByTaskIds(List.of(8L, 7L));
        verifyNoMoreInteractions(items);
    }

    @Test
    void emptyPageSkipsAggregation() {
        doReturn(new Page<BatchTaskEntity>(1, 20)).when(tasks).selectPage(any(), any());
        assertTrue(service.listTasks(1L, null, null, 1, 20).getList().isEmpty());
        verifyNoInteractions(items);
    }

    @Test
    void registrationDetailsNeverExposePayload() {
        var task = task(7);
        task.setMeta("{\"users\":[{\"username\":\"sample_A\",\"password\":null,\"profile\":{}}]}");
        when(tasks.selectOne(any())).thenReturn(task);
        assertTrue(service.getTaskInfo(7L).getMeta().isEmpty());
        var page = new Page<BatchTaskItemEntity>(1, 20, 2);
        page.setRecords(List.of(
                BatchTaskItemEntity.builder().id(3L).taskId(7L).meta(task.getMeta())
                        .result("{\"userId\":9007199254740993}").build(),
                BatchTaskItemEntity.builder().id(4L).taskId(7L).meta(task.getMeta())
                        .status(BatchTaskItemStatus.FAILED).build()));
        doReturn(page).when(items).selectPage(any(), any());
        var rows = service.listTaskItems(7L, null, 1, 20).getList();
        assertEquals(Map.of("username", "sample_A"), rows.getFirst().getMeta());
        assertEquals("9007199254740993", rows.getFirst().getResult().get("userId"));
        assertTrue(rows.getLast().getResult().isEmpty());
    }

    @Test
    void missingTaskCannotListItems() {
        assertThrows(ServiceException.class, () -> service.listTaskItems(7L, null, 1, 20));
        verifyNoInteractions(items);
    }

    @Test
    void runningTaskCannotBeDeleted() {
        when(tasks.selectOne(any())).thenReturn(task(7));
        assertThrows(ServiceException.class, () -> service.deleteTask(7L, 1L));
    }
}
