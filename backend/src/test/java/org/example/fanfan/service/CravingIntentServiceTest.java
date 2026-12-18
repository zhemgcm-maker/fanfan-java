package org.example.fanfan.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.Map;
import java.util.Set;

import org.example.fanfan.pojo.CravingIntent;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

@ExtendWith(MockitoExtension.class)
class CravingIntentServiceTest {

    private static final Set<String> VOCABULARY = Set.of(
            "热", "暖", "汤", "清淡", "爽口", "素", "蔬菜",
            "凉", "辣", "重口", "香辣", "酸辣", "川"
    );

    @Mock
    private LlmProxyService llmProxyService;

    @Mock
    private CatalogService catalogService;

    private final ObjectMapper objectMapper = new ObjectMapper();
    private CravingIntentService service;

    @BeforeEach
    void setUp() {
        service = new CravingIntentService(
                llmProxyService,
                catalogService,
                objectMapper
        );
        lenient().when(catalogService.normalizedTagVocabulary())
                .thenReturn(VOCABULARY);
        lenient().when(catalogService.normalizeTagValue(anyString()))
                .thenAnswer(invocation -> {
                    String value = invocation.getArgument(0);
                    if (value == null) {
                        return "";
                    }
                    String normalized = value.trim().toLowerCase();
                    return "川菜".equals(normalized) ? "川" : normalized;
                });
        lenient().when(catalogService.commonTagVocabulary(anyInt()))
                .thenReturn(List.of("热", "汤", "清淡", "川"));
    }

    @Test
    void shouldUseSynonymsFastPathWithoutCallingLlm() {
        CravingIntent intent = service.resolve("想吃点热乎的");

        assertEquals("synonym", intent.source());
        assertEquals("想吃点热乎的", intent.originalText());
        assertEquals("", intent.query());
        assertTrue(intent.tagsAny().containsAll(List.of("热", "暖", "汤")));
        assertTrue(intent.excludeTags().isEmpty());
        verifyNoInteractions(llmProxyService);
    }

    @Test
    void shouldMapExplicitExclusionsAndRemoveThemFromPositiveTags() {
        CravingIntent intent = service.resolve("想吃点热乎的，不要凉的");

        assertEquals("synonym", intent.source());
        assertTrue(intent.tagsAny().containsAll(List.of("热", "暖", "汤")));
        assertFalse(intent.tagsAny().contains("凉"));
        assertTrue(intent.excludeTags().contains("凉"));
    }

    @Test
    void shouldUseLlmForMixedRequestAndRejectUnknownTags() {
        when(llmProxyService.isConfigured()).thenReturn(true);
        when(llmProxyService.chat(any(JsonNode.class))).thenReturn(Map.of(
                "text",
                """
                {"query":"川菜","tagsAny":["热","暖","不存在","汤","清淡","辣","重口"],"excludeTags":["凉","不存在"]}
                """
        ));

        CravingIntent intent = service.resolve("想吃点热乎的川菜");

        assertEquals("llm", intent.source());
        assertEquals("川", intent.query());
        assertEquals(6, intent.tagsAny().size());
        assertFalse(intent.tagsAny().contains("不存在"));
        assertEquals(List.of("凉"), intent.excludeTags());

        ArgumentCaptor<JsonNode> payload = ArgumentCaptor.forClass(JsonNode.class);
        verify(llmProxyService).chat(payload.capture());
        String prompt = payload.getValue().toString();
        assertTrue(prompt.contains("可用标签"));
        assertTrue(prompt.contains("热"));
    }

    @Test
    void shouldFallbackWhenLlmUnavailableOrFails() {
        when(llmProxyService.isConfigured()).thenReturn(false);
        CravingIntent noLlm = service.resolve("来点有锅气的");
        assertEquals("fallback", noLlm.source());
        assertFalse(noLlm.hasAny());
        verify(llmProxyService, never()).chat(any(JsonNode.class));

        when(llmProxyService.isConfigured()).thenReturn(true);
        when(llmProxyService.chat(any(JsonNode.class)))
                .thenThrow(new IllegalStateException("模拟超时"));
        CravingIntent failed = service.resolve("想吃点热乎的川菜");
        assertEquals("synonym", failed.source());
        assertTrue(failed.tagsAny().containsAll(List.of("热", "暖", "汤")));
    }
}
