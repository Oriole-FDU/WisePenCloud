package com.oriole.wisepen.system.service.executor;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.oriole.wisepen.common.config.JacksonConfiguration;
import com.oriole.wisepen.common.core.domain.R;
import com.oriole.wisepen.common.core.domain.enums.IdentityType;
import com.oriole.wisepen.common.core.exception.ServiceException;
import com.oriole.wisepen.note.api.domain.dto.res.NoteSnapshotResponse;
import com.oriole.wisepen.note.api.feign.RemoteNoteService;
import com.oriole.wisepen.resource.domain.dto.ResourceItemInfoResDTO;
import com.oriole.wisepen.resource.enums.ResourceType;
import com.oriole.wisepen.resource.feign.RemoteResourceService;
import com.oriole.wisepen.system.api.enums.BatchTaskItemStatus;
import com.oriole.wisepen.system.domain.entity.BatchTaskEntity;
import com.oriole.wisepen.system.service.executor.resource.fork.ResourceForkBatchTaskExecutor;
import com.oriole.wisepen.system.service.executor.user.register.UserRegisterBatchTaskExecutor;
import com.oriole.wisepen.user.api.domain.base.UserDisplayBase;
import com.oriole.wisepen.user.api.feign.RemoteUserService;
import org.junit.jupiter.api.Test;
import org.springframework.http.converter.json.Jackson2ObjectMapperBuilder;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class TaskExecutorTest {
    private final RemoteResourceService resource = mock(RemoteResourceService.class);
    private final RemoteNoteService note = mock(RemoteNoteService.class);
    private final RemoteUserService user = mock(RemoteUserService.class);
    private final ObjectMapper mapper;
    private final long target = 9007199254740993L;

    TaskExecutorTest() {
        var builder = new Jackson2ObjectMapperBuilder();
        new JacksonConfiguration().jackson2ObjectMapperBuilderCustomizer().customize(builder);
        mapper = builder.build();
    }

    @Test
    void derivesTypeFromSourceAndKeepsLongIds() throws Exception {
        var executor = new ResourceForkBatchTaskExecutor(mapper, resource, note, user);
        var task = BatchTaskEntity.builder().meta("""
                {"sourceResourceId":"sample","targetUserIds":["9007199254740993","9007199254740993","42"]}
                """).build();
        var source = new ResourceItemInfoResDTO();
        source.setResourceType(ResourceType.DRAWIO);
        source.setResourceId("sample");
        source.setResourceName("示例");
        when(resource.listResourceBaseInfo(any())).thenReturn(R.ok(List.of(source)));
        when(user.getUserDisplayInfo(any())).thenReturn(R.ok(Map.of(target, new UserDisplayBase())));
        when(note.getNoteLatestVersion("sample")).thenReturn(R.ok(NoteSnapshotResponse.builder().version(3).build()));
        when(note.forkNote(any())).thenReturn(R.ok("copy"));
        var items = executor.expandTask(task);
        assertEquals(2, items.size());
        assertEquals(BatchTaskItemStatus.FAILED, items.getLast().getStatus());
        var meta = mapper.readTree(items.getFirst().getMeta());
        assertEquals("DRAWIO", meta.get("sourceResourceType").textValue());
        assertEquals("9007199254740993", meta.at("/targetUserIds/0").textValue());
        executor.executeItem(items.getFirst());
        verify(note).forkNote(argThat(req -> "sample".equals(req.getResourceId())
                && req.getForkedResourceVersion() == 3 && "9007199254740993".equals(req.getTargetOwnerUserId())));
    }

    @Test
    void absentResourceIsBusinessError() {
        var executor = new ResourceForkBatchTaskExecutor(mapper, resource, note, user);
        when(user.getUserDisplayInfo(any())).thenReturn(R.ok(Map.of()));
        when(resource.listResourceBaseInfo(any())).thenReturn(R.ok(List.of()));
        var task = BatchTaskEntity.builder().meta("""
                {"sourceResourceId":"absent","targetUserIds":["42"]}
                """).build();
        assertThrows(ServiceException.class, () -> executor.expandTask(task));
        verifyNoInteractions(note);
    }

    @Test
    void registrationPreservesIdentityAndReturnsStringId() throws Exception {
        var executor = new UserRegisterBatchTaskExecutor(mapper, user);
        var task = BatchTaskEntity.builder().meta("""
                {"users":[{"username":"sample_A","identityType":2}]}
                """).build();
        when(user.createUser(any())).thenReturn(R.ok(target));
        var item = executor.expandTask(task).getFirst();
        verifyNoInteractions(user);
        executor.executeItem(item);
        verify(user).createUser(argThat(dto -> dto.getIdentityType() == IdentityType.TEACHER
                && dto.getPassword() == null));
        assertEquals("9007199254740993", mapper.readTree(item.getResult()).get("userId").textValue());
    }
}
