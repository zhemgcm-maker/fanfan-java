package org.example.fanfan.pojo;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public record CravingIntent(
        String originalText,
        String query,
        List<String> tagsAny,
        List<String> excludeTags,
        String source
) {

    public CravingIntent {
        originalText = originalText == null ? "" : originalText;
        query = query == null ? "" : query;
        tagsAny = tagsAny == null ? List.of() : List.copyOf(tagsAny);
        excludeTags = excludeTags == null ? List.of() : List.copyOf(excludeTags);
        source = source == null ? "fallback" : source;
    }

    public boolean hasAny() {
        return !query.isBlank() || !tagsAny.isEmpty() || !excludeTags.isEmpty();
    }

    public Map<String, Object> toMap() {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("originalText", originalText);
        out.put("query", query);
        out.put("tagsAny", tagsAny);
        out.put("excludeTags", excludeTags);
        out.put("source", source);
        return out;
    }
}
