package org.example.fanfan.cache;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;

import com.fasterxml.jackson.databind.JsonNode;

/**
 * 把高德请求的 path 和 params 转换成稳定、可读前缀的缓存 Key。
 *
 * 本类只做纯计算，不访问 Redis，也不访问网络。
 */
public final class AmapCacheKey {

    public record Keys(String cacheKey, String lockKey) {
    }

    private static final Set<String> CACHEABLE_PATHS = Set.of(
            "/geocode/geo",
            "/place/around"
    );
    private static final Set<String> NUMERIC_FIELDS = Set.of(
            "radius",
            "offset",
            "page"
    );
    private static final Pattern WHITESPACE = Pattern.compile("\\s+");
    private static final int HASH_HEX_LENGTH = 32;

    private AmapCacheKey() {
    }

    public static Optional<String> of(String path, JsonNode params) {
        return keys(path, params).map(Keys::cacheKey);
    }

    public static Optional<Keys> keys(String path, JsonNode params) {
        if (path == null || !CACHEABLE_PATHS.contains(path)) {
            return Optional.empty();
        }

        String canonical = canonicalize(params);
        String hash = sha256(canonical).substring(0, HASH_HEX_LENGTH);
        String namespace = "/geocode/geo".equals(path) ? "geo" : "around";
        String cacheKey = "fanfan:amap:" + namespace + ":v1:" + hash;
        String lockKey = "fanfan:amap:lock:" + namespace + ":" + hash;
        return Optional.of(new Keys(cacheKey, lockKey));
    }

    private static String canonicalize(JsonNode params) {
        if (params == null || !params.isObject()) {
            return "";
        }

        List<Map.Entry<String, JsonNode>> fields = new ArrayList<>();
        Iterator<Map.Entry<String, JsonNode>> iterator = params.fields();
        while (iterator.hasNext()) {
            fields.add(iterator.next());
        }
        fields.sort(Comparator.comparing(Map.Entry::getKey));

        StringBuilder canonical = new StringBuilder();
        for (Map.Entry<String, JsonNode> field : fields) {
            String name = field.getKey();
            String value = normalizeValue(name, field.getValue());
            if (value.isEmpty()) {
                continue;
            }
            // 使用长度前缀，避免参数值里出现 "="、"&" 或 ";" 时产生歧义。
            canonical.append(name.length())
                    .append(':')
                    .append(name)
                    .append('=')
                    .append(value.length())
                    .append(':')
                    .append(value)
                    .append(';');
        }
        return canonical.toString();
    }

    private static String normalizeValue(String field, JsonNode node) {
        if (node == null || node.isNull()) {
            return "";
        }

        String value = node.asText("")
                .trim()
                .transform(input -> WHITESPACE.matcher(input).replaceAll(" "))
                .toLowerCase(Locale.ROOT);
        if (value.isEmpty()) {
            return "";
        }

        if ("location".equals(field)) {
            return normalizeLocation(value);
        }
        if (NUMERIC_FIELDS.contains(field)) {
            return normalizeNumber(value);
        }
        return value;
    }

    private static String normalizeNumber(String value) {
        try {
            BigDecimal number = new BigDecimal(value).stripTrailingZeros();
            if (number.scale() < 0) {
                number = number.setScale(0);
            }
            return number.toPlainString();
        } catch (NumberFormatException exception) {
            // 非法值保持原样，避免把不同错误输入归并成同一个 Key。
            return value;
        }
    }

    private static String normalizeLocation(String value) {
        String[] parts = value.split(",", -1);
        if (parts.length != 2) {
            return value;
        }
        try {
            BigDecimal lng = new BigDecimal(parts[0].trim())
                    .setScale(6, RoundingMode.HALF_UP);
            BigDecimal lat = new BigDecimal(parts[1].trim())
                    .setScale(6, RoundingMode.HALF_UP);
            return lng.toPlainString() + "," + lat.toPlainString();
        } catch (NumberFormatException exception) {
            return value;
        }
    }

    private static String sha256(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] bytes = digest.digest(value.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(bytes);
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("当前 JDK 不支持 SHA-256", exception);
        }
    }
}
