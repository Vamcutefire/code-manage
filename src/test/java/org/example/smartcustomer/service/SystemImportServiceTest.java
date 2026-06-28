package org.example.smartcustomer.service;

import org.example.smartcustomer.entity.SystemImportFile;
import org.example.smartcustomer.entity.SystemRegistry;
import org.example.smartcustomer.repository.BusinessGlossaryRepository;
import org.example.smartcustomer.repository.IntentDictRepository;
import org.example.smartcustomer.repository.SystemImportFileRepository;
import org.example.smartcustomer.repository.SystemRegistryRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.neo4j.driver.Driver;
import org.neo4j.driver.Result;
import org.neo4j.driver.Session;
import org.springframework.transaction.support.TransactionCallback;
import org.springframework.transaction.support.TransactionTemplate;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

class SystemImportServiceTest {

    @TempDir
    Path tempDir;

    @Test
    void importSystemStoresManualMetadataAndNewImportFiles() throws Exception {
        Path externalCalls = tempDir.resolve("external_calls.json");
        Files.writeString(externalCalls, "{"
            + "\"externalCalls\":[{"
            + "\"id\":\"call-1\","
            + "\"callerMethod\":\"com.example.DscService#query()\","
            + "\"callType\":\"HTTP\","
            + "\"httpMethod\":\"GET\","
            + "\"pathLiteral\":\"/av/query/realTime\","
            + "\"urlConfigKey\":\"avd.query.realtime.url\","
            + "\"targetSystemCandidate\":\"avd\","
            + "\"targetEndpointCandidate\":\"GET /av/query/realTime\","
            + "\"resolutionStatus\":\"candidate\","
            + "\"confidence\":0.9,"
            + "\"line\":123"
            + "}]}");
        Path configCatalog = tempDir.resolve("config_catalog.json");
        Files.writeString(configCatalog, "{"
            + "\"configs\":[{"
            + "\"key\":\"avd.query.realtime.url\","
            + "\"description\":\"AVD实时余位地址\","
            + "\"defaultValue\":\"http://avd/av/query/realTime\","
            + "\"runtimeOverridable\":true,"
            + "\"valueStatus\":\"candidate\","
            + "\"usedByMethods\":[\"com.example.DscService#query()\"]"
            + "}]}");

        SystemRegistryRepository systemRepo = mock(SystemRegistryRepository.class);
        when(systemRepo.findBySystemCode("dsc")).thenReturn(Optional.empty());
        SystemImportFileRepository fileRepo = mock(SystemImportFileRepository.class);
        Driver driver = mock(Driver.class);
        Session session = mock(Session.class);
        Result result = mock(Result.class);
        when(driver.session()).thenReturn(session);
        when(session.run(anyString())).thenReturn(result);
        when(session.run(anyString(), anyMap())).thenReturn(result);
        when(result.hasNext()).thenReturn(false);

        SystemImportService service = new SystemImportService(
            systemRepo,
            mock(IntentDictRepository.class),
            mock(BusinessGlossaryRepository.class),
            fileRepo,
            driver,
            transactionTemplate()
        );

        SystemImportService.ImportRequest request = new SystemImportService.ImportRequest();
        request.setSystemCode("dsc");
        request.setSystemName("动态打包系统");
        request.setRepoPath("/repo/dsc");
        request.setDescription("负责上游请求组装");
        request.setAliases("dsc,动态打包");
        request.setDomains("余位调用,请求组装");
        request.setOwner("flight-team");
        request.setEnv("prod");
        request.setFullImport(false);
        request.setExternalCallsPath(externalCalls.toString());
        request.setConfigCatalogPath(configCatalog.toString());

        SystemImportService.ImportResult importResult = service.importSystem(request);

        verify(systemRepo).save(argThat(system ->
            "dsc".equals(system.getSystemCode())
                && "dsc,动态打包".equals(system.getAliases())
                && "余位调用,请求组装".equals(system.getDomains())
                && "flight-team".equals(system.getOwner())
                && "prod".equals(system.getEnv())
        ));
        verify(fileRepo).save(argThat(file ->
            "external_calls".equals(file.getFileType()) && "imported".equals(file.getImportStatus())
        ));
        verify(fileRepo).save(argThat(file ->
            "config_catalog".equals(file.getFileType()) && "imported".equals(file.getImportStatus())
        ));
        verify(session, atLeastOnce()).run(contains("ExternalCall"), anyMap());
        verify(session, atLeastOnce()).run(contains("URL_FROM_CONFIG"), anyMap());
        assertTrue(importResult.getSteps().stream().anyMatch(step -> step.contains("external_calls")));
        assertTrue(importResult.getSteps().stream().anyMatch(step -> step.contains("config_catalog")));
    }

    @SuppressWarnings({"rawtypes", "unchecked"})
    private TransactionTemplate transactionTemplate() {
        TransactionTemplate template = mock(TransactionTemplate.class);
        when(template.execute(any())).thenAnswer(invocation -> {
            TransactionCallback callback = invocation.getArgument(0);
            return callback.doInTransaction(null);
        });
        return template;
    }
}
