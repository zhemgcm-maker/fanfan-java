package org.example.fanfan.service;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import org.example.fanfan.pojo.CravingIntent;
import org.springframework.stereotype.Service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

import lombok.extern.slf4j.Slf4j;

@Slf4j
@Service
public class CravingIntentService {

    private static final int LLM_TAG_LIMIT = 6;
    private static final int LLM_EXCLUDE_LIMIT = 4;
    private static final int PROMPT_COMMON_TAG_LIMIT = 80;

    private static final Map<String, List<String>> POSITIVE_SYNONYMS =
            Map.ofEntries(
                    Map.entry("热乎", List.of("热", "暖", "汤")),
                    Map.entry("热的", List.of("热", "暖", "汤")),
                    Map.entry("热腾腾", List.of("热", "汤")),
                    Map.entry("暖和", List.of("热", "暖", "汤")),
                    Map.entry("暖胃", List.of("暖", "汤", "清淡")),
                    Map.entry("养胃", List.of("暖", "汤", "清淡")),
                    Map.entry("清淡", List.of("清淡", "爽口", "素", "蔬菜")),
                    Map.entry("清爽", List.of("清淡", "爽口", "凉", "素")),
                    Map.entry("解腻", List.of("清淡", "爽口")),
                    Map.entry("不油腻", List.of("清淡", "爽口")),
                    Map.entry("顶饱", List.of("顶饱", "扎实", "主食")),
                    Map.entry("管饱", List.of("顶饱", "扎实", "主食")),
                    Map.entry("耐饿", List.of("顶饱", "扎实", "主食")),
                    Map.entry("重口", List.of("重口", "香辣", "酸辣")),
                    Map.entry("够味", List.of("重口", "香辣", "酸辣")),
                    Map.entry("香辣", List.of("香辣", "辣")),
                    Map.entry("酸辣", List.of("酸辣")),
                    Map.entry("软糯", List.of("软糯")),
                    Map.entry("鲜美", List.of("鲜")),
                    Map.entry("便宜", List.of("便宜")),
                    Map.entry("实惠", List.of("便宜")),
                    Map.entry("下饭", List.of("下饭")),
                    Map.entry("开胃", List.of("开胃", "酸辣", "香辣")),
                    Map.entry("解馋", List.of("重口", "香辣", "酸辣"))
            );

    private static final Map<String, List<String>> NEGATIVE_SYNONYMS =
            Map.ofEntries(
                    Map.entry("不要太辣", List.of("辣", "重口", "香辣", "酸辣")),
                    Map.entry("不要辣", List.of("辣", "重口", "香辣", "酸辣")),
                    Map.entry("不吃辣", List.of("辣", "重口", "香辣", "酸辣")),
                    Map.entry("不想吃辣", List.of("辣", "重口", "香辣", "酸辣")),
                    Map.entry("别太辣", List.of("辣", "重口", "香辣", "酸辣")),
                    Map.entry("不辣", List.of("辣", "重口", "香辣", "酸辣")),
                    Map.entry("不要凉的", List.of("凉")),
                    Map.entry("不吃凉的", List.of("凉")),
                    Map.entry("不想吃凉", List.of("凉")),
                    Map.entry("不要凉", List.of("凉"))
            );

    private static final List<String> CORE_PROMPT_TAGS = List.of(
            "热", "暖", "汤", "浓汤", "清汤", "清淡", "爽口", "解腻",
            "顶饱", "扎实", "主食", "下饭", "重口", "香辣", "酸辣",
            "鲜", "软糯", "便宜", "开胃", "凉", "素", "蔬菜",
            "川", "粤", "湘", "西北", "家常"
    );

    // 移除已匹配的口语词后，如果只剩这些填充词，就认为不需要再调用大模型。
    private static final List<String> FILLER_PHRASES = List.of(
            "今天中午", "今天晚上", "有没有", "推荐一下", "吃点什么",
            "今天", "中午", "晚上", "早餐", "午饭", "晚饭",
            "想要", "想吃", "想喝", "吃点", "喝点", "来点", "来一份",
            "一点", "一些", "东西", "食物", "饭菜", "一份", "比较",
            "可以", "什么", "一下", "我", "想", "要", "吃", "喝",
            "点", "的", "个", "些", "太", "得", "别"
    );

    private final LlmProxyService llmProxyService;
    private final CatalogService catalogService;
    private final ObjectMapper objectMapper;

    public CravingIntentService(
            LlmProxyService llmProxyService,
            CatalogService catalogService,
            ObjectMapper objectMapper
    ) {
        this.llmProxyService = llmProxyService;
        this.catalogService = catalogService;
        this.objectMapper = objectMapper;
    }

    public CravingIntent resolve(String rawText) {
        String text = rawText == null ? "" : rawText.trim();
        if (text.isBlank()) {
            return new CravingIntent("", "", List.of(), List.of(), "empty");
        }

        SynonymMatch synonymMatch = matchSynonyms(text);
        if (synonymMatch.hasAny()
                && isPureSynonymUtterance(text, synonymMatch.matchedPhrases())) {
            return synonymMatch.intent();
        }

        if (!llmProxyService.isConfigured()) {
            return synonymMatch.hasAny()
                    ? synonymMatch.intent()
                    : fallbackIntent(text);
        }

        try {
            CravingIntent llmIntent = rewriteWithLlm(text);
            if (llmIntent != null && llmIntent.hasAny()) {
                return llmIntent;
            }
        } catch (RuntimeException exception) {
            log.warn(
                    "今日想吃意图改写失败，降级为本地同义词/原句软评分：{}",
                    exception.getMessage()
            );
        }

        return synonymMatch.hasAny()
                ? synonymMatch.intent()
                : fallbackIntent(text);
    }

    private SynonymMatch matchSynonyms(String text) {
        String lowerText = text.toLowerCase(Locale.ROOT);
        Set<String> vocabulary = catalogService.normalizedTagVocabulary();
        Set<String> tags = new LinkedHashSet<>();
        Set<String> excludes = new LinkedHashSet<>();
        List<String> matchedPhrases = new ArrayList<>();

        for (Map.Entry<String, List<String>> entry : POSITIVE_SYNONYMS.entrySet()) {
            if (!lowerText.contains(entry.getKey())) {
                continue;
            }
            matchedPhrases.add(entry.getKey());
            addValidTags(tags, entry.getValue(), vocabulary);
        }
        for (Map.Entry<String, List<String>> entry : NEGATIVE_SYNONYMS.entrySet()) {
            if (!lowerText.contains(entry.getKey())) {
                continue;
            }
            matchedPhrases.add(entry.getKey());
            addValidTags(excludes, entry.getValue(), vocabulary);
        }
        tags.removeAll(excludes);

        CravingIntent intent = new CravingIntent(
                text,
                "",
                new ArrayList<>(tags),
                new ArrayList<>(excludes),
                matchedPhrases.isEmpty() ? "none" : "synonym"
        );
        return new SynonymMatch(intent, List.copyOf(matchedPhrases));
    }

    private boolean isPureSynonymUtterance(
            String text,
            List<String> matchedPhrases
    ) {
        String remainder = text.toLowerCase(Locale.ROOT);
        for (String phrase : matchedPhrases) {
            remainder = remainder.replace(phrase, "");
        }
        for (String filler : FILLER_PHRASES) {
            remainder = remainder.replace(filler, "");
        }
        remainder = remainder.replaceAll("[\\s，。！？、：；,.!?~～]+", "");
        return remainder.isBlank();
    }

    private CravingIntent rewriteWithLlm(String text) {
        ObjectNode payload = objectMapper.createObjectNode();
        payload.put("model", "deepseek-chat");
        payload.put("temperature", 0.1);
        payload.put("max_tokens", 300);

        ArrayNode messages = payload.putArray("messages");
        messages.addObject()
                .put("role", "system")
                .put("content", rewritePrompt());
        messages.addObject()
                .put("role", "user")
                .put("content", text);

        Map<String, Object> response = llmProxyService.chat(payload);
        String raw = String.valueOf(response.getOrDefault("text", ""));
        JsonNode node = parseJsonObject(raw);
        if (node == null) {
            return null;
        }

        Set<String> vocabulary = catalogService.normalizedTagVocabulary();
        Set<String> tags = new LinkedHashSet<>();
        addValidTags(
                tags,
                textList(node.path("tagsAny")),
                vocabulary,
                LLM_TAG_LIMIT
        );
        Set<String> excludes = new LinkedHashSet<>();
        addValidTags(
                excludes,
                textList(node.path("excludeTags")),
                vocabulary,
                LLM_EXCLUDE_LIMIT
        );
        tags.removeAll(excludes);

        String query = canonicalQuery(
                node.path("query").asText(""),
                text,
                vocabulary
        );
        return new CravingIntent(
                text,
                query,
                new ArrayList<>(tags),
                new ArrayList<>(excludes),
                "llm"
        );
    }

    private String rewritePrompt() {
        return """
                你是餐饮检索的查询解析器。把用户口语转换为结构化检索意图。
                只输出一个 JSON 对象，不要解释，不要 Markdown，不要代码块。

                输出字段：
                - query：一个明确的菜名、菜系、食材或做法关键词；没有就填空字符串。
                  不要把整句口语放进 query。
                - tagsAny：0 到 6 个软偏好标签，表示同一类想吃的感觉，命中任意一个都算匹配。
                - excludeTags：0 到 4 个用户明确表示不想要的标签。

                规则：
                1. 只能从可用标签中选择 tagsAny 和 excludeTags，不能发明新标签。
                2. “热乎”应优先映射到 热、暖、汤，不要擅自映射成辣或川菜。
                3. “清淡/解腻”可映射到 清淡、爽口、素；不要过度扩展。
                4. 用户没有表达的意思不要猜。
                5. 不要处理忌口、预算、辣度上限和排除菜品，这些由后端硬过滤负责。
                6. cuisine 类明确要求可以放进 query，例如“川菜”转成“川”。

                可用标签：%s

                输出示例：
                {"query":"","tagsAny":["热","暖","汤"],"excludeTags":[]}
                """.formatted(promptVocabulary());
    }

    private String promptVocabulary() {
        Set<String> all = catalogService.normalizedTagVocabulary();
        LinkedHashSet<String> selected = new LinkedHashSet<>();
        for (String tag : CORE_PROMPT_TAGS) {
            if (all.contains(tag)) {
                selected.add(tag);
            }
        }
        for (String tag : catalogService.commonTagVocabulary(PROMPT_COMMON_TAG_LIMIT)) {
            if (all.contains(tag)) {
                selected.add(tag);
            }
        }
        return String.join("、", selected);
    }

    private JsonNode parseJsonObject(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        int start = raw.indexOf('{');
        int end = raw.lastIndexOf('}');
        if (start < 0 || end <= start) {
            return null;
        }
        try {
            JsonNode node = objectMapper.readTree(raw.substring(start, end + 1));
            return node != null && node.isObject() ? node : null;
        } catch (Exception exception) {
            return null;
        }
    }

    private List<String> textList(JsonNode node) {
        if (node == null || !node.isArray()) {
            return List.of();
        }
        List<String> values = new ArrayList<>();
        node.forEach(item -> {
            String value = item.asText("").trim();
            if (!value.isEmpty()) {
                values.add(value);
            }
        });
        return values;
    }

    private void addValidTags(
            Set<String> target,
            List<String> candidates,
            Set<String> vocabulary
    ) {
        addValidTags(target, candidates, vocabulary, Integer.MAX_VALUE);
    }

    private void addValidTags(
            Set<String> target,
            List<String> candidates,
            Set<String> vocabulary,
            int limit
    ) {
        for (String candidate : candidates) {
            if (target.size() >= limit) {
                return;
            }
            String normalized = catalogService.normalizeTagValue(candidate);
            if (normalized != null
                    && !normalized.isBlank()
                    && vocabulary.contains(normalized)) {
                target.add(normalized);
            }
        }
    }

    private String canonicalQuery(
            String rawQuery,
            String originalText,
            Set<String> vocabulary
    ) {
        String query = rawQuery == null ? "" : rawQuery.trim();
        if (query.isBlank()
                || query.length() > 16
                || query.equalsIgnoreCase(originalText.trim())
                || query.matches(".*[\\s，。！？、：；,.!?~～].*")) {
            return "";
        }

        String normalizedTag = catalogService.normalizeTagValue(query);
        if (normalizedTag != null && vocabulary.contains(normalizedTag)) {
            return normalizedTag;
        }
        return catalogService.hasAnyDishMatchingQuery(query) ? query : "";
    }

    private CravingIntent fallbackIntent(String text) {
        return new CravingIntent(text, "", List.of(), List.of(), "fallback");
    }

    private record SynonymMatch(
            CravingIntent intent,
            List<String> matchedPhrases
    ) {
        boolean hasAny() {
            return !intent.tagsAny().isEmpty() || !intent.excludeTags().isEmpty();
        }
    }
}
