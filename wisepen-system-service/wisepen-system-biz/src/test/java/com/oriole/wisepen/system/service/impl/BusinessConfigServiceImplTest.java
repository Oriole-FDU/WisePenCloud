package com.oriole.wisepen.system.service.impl;

import com.alibaba.cloud.nacos.NacosConfigManager;
import com.alibaba.cloud.nacos.NacosConfigProperties;
import com.alibaba.nacos.api.config.ConfigService;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.dataformat.yaml.YAMLMapper;
import com.oriole.wisepen.common.core.exception.ServiceException;
import com.oriole.wisepen.system.api.domain.dto.req.BusinessConfigApplyRequest;
import com.oriole.wisepen.system.excpetion.SysError;
import com.oriole.wisepen.system.service.config.BusinessConfigCatalog;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.util.DigestUtils;

import java.nio.charset.StandardCharsets;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class BusinessConfigServiceImplTest {
    private static final String DATA_ID = "wisepen-system-service-test.yaml";
    private static final String GROUP = "DEFAULT_GROUP";
    private static final String ORIGINAL = """
            wisepen:
              batch-task:
                execution:
                  batch-size: 20
                  stale-minutes: 30
                schedule:
                  poll-delay-ms: 10000
            """;

    private final ConfigService nacos = mock(ConfigService.class);
    private final BusinessConfigApplyRequest request = new BusinessConfigApplyRequest();
    private BusinessConfigServiceImpl service;

    @BeforeEach
    void setUp() throws Exception {
        ObjectMapper mapper = new ObjectMapper();
        MockEnvironment environment = new MockEnvironment();
        environment.setActiveProfiles("test");
        BusinessConfigCatalog catalog = new BusinessConfigCatalog(mapper, environment);
        catalog.loadCatalogs();
        NacosConfigManager manager = mock(NacosConfigManager.class);
        when(manager.getConfigService()).thenReturn(nacos);
        when(manager.getNacosConfigProperties()).thenReturn(new NacosConfigProperties());
        when(nacos.getConfig(eq(DATA_ID), eq(GROUP), anyLong())).thenReturn(ORIGINAL);
        service = new BusinessConfigServiceImpl(catalog, manager, mapper);

        request.setCode("batch-task-execution");
        request.setRevision(service.listServiceConfigs("wisepen-system-service").getRevision());
        request.setValue(Map.of("batch-size", 19, "stale-minutes", 30));
    }

    @Test
    void publishesYamlWithOriginalDocumentRevision() throws Exception {
        String revision = DigestUtils.md5DigestAsHex(ORIGINAL.getBytes(StandardCharsets.UTF_8));
        when(nacos.publishConfigCas(eq(DATA_ID), eq(GROUP), anyString(), eq(revision), eq("yaml")))
                .thenReturn(true);

        var result = service.applyConfig(request);

        ArgumentCaptor<String> content = ArgumentCaptor.forClass(String.class);
        verify(nacos).publishConfigCas(eq(DATA_ID), eq(GROUP), content.capture(), eq(revision), eq("yaml"));
        YAMLMapper yaml = new YAMLMapper();
        assertEquals(yaml.readTree(ORIGINAL.replace("batch-size: 20", "batch-size: 19")),
                yaml.readTree(content.getValue()));
        assertTrue(result.isPublished());
        assertEquals(DigestUtils.md5DigestAsHex(content.getValue().getBytes(StandardCharsets.UTF_8)),
                result.getRevision());
    }

    @Test
    void rejectsStaleRevisionBeforePublishing() throws Exception {
        when(nacos.getConfig(eq(DATA_ID), eq(GROUP), anyLong())).thenReturn(ORIGINAL.replace("10000", "12000"));

        ServiceException error = assertThrows(ServiceException.class, () -> service.applyConfig(request));

        assertEquals(SysError.BUSINESS_CONFIG_REVISION_CONFLICT, error.getErrorResult());
        verify(nacos, never()).publishConfigCas(anyString(), anyString(), anyString(), anyString(), anyString());
    }

    @Test
    void reportsConflictWhenNacosRejectsCas() throws Exception {
        when(nacos.publishConfigCas(eq(DATA_ID), eq(GROUP), anyString(), eq(request.getRevision()), eq("yaml")))
                .thenReturn(false);

        ServiceException error = assertThrows(ServiceException.class, () -> service.applyConfig(request));

        assertEquals(SysError.BUSINESS_CONFIG_REVISION_CONFLICT, error.getErrorResult());
        verify(nacos).publishConfigCas(eq(DATA_ID), eq(GROUP), anyString(), eq(request.getRevision()), eq("yaml"));
    }
}
