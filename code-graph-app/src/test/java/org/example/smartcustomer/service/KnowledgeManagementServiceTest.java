package org.example.smartcustomer.service;

import org.example.smartcustomer.entity.IntentDict;
import org.example.smartcustomer.repository.BusinessGlossaryRepository;
import org.example.smartcustomer.repository.IntentDictRepository;
import org.example.smartcustomer.repository.SystemRegistryRepository;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class KnowledgeManagementServiceTest {

    @Test
    void matchIntentsIgnoresBlankAndGenericTokens() {
        IntentDict blank = intent("获取状态", "", "", "llm-generated");
        IntentDict generic = intent("查询接口", "", "查询,接口", "llm-generated");
        IntentDict av = intent("余位查询", "座位查询", "余位,无数据", "llm-generated");

        IntentDictRepository intentRepo = mock(IntentDictRepository.class);
        when(intentRepo.findBySystemCode("ats-avd")).thenReturn(List.of(blank, generic, av));

        KnowledgeManagementService service = new KnowledgeManagementService(
            intentRepo,
            mock(BusinessGlossaryRepository.class),
            mock(SystemRegistryRepository.class)
        );

        List<IntentDict> matched = service.matchIntents("ats-avd", "余位查询接口无数据返回可能是什么原因");

        assertEquals(1, matched.size());
        assertEquals("余位查询", matched.get(0).getIntent());
    }

    @Test
    void matchIntentsAllowsBusinessTermFragmentToHitLongerIntentToken() {
        IntentDict av = intent("余位查询,实时接口", "余位查询,座位查询,舱位查询", "", "llm-generated");

        IntentDictRepository intentRepo = mock(IntentDictRepository.class);
        when(intentRepo.findBySystemCode("ats-avd")).thenReturn(List.of(av));

        KnowledgeManagementService service = new KnowledgeManagementService(
            intentRepo,
            mock(BusinessGlossaryRepository.class),
            mock(SystemRegistryRepository.class)
        );

        List<IntentDict> matched = service.matchIntents("ats-avd", "余位");

        assertEquals(1, matched.size());
        assertEquals("余位查询,实时接口", matched.get(0).getIntent());
    }

    private IntentDict intent(String intent, String synonyms, String keywords, String source) {
        IntentDict dict = new IntentDict();
        dict.setSystemCode("ats-avd");
        dict.setIntent(intent);
        dict.setSynonyms(synonyms);
        dict.setKeywords(keywords);
        dict.setSource(source);
        return dict;
    }
}
