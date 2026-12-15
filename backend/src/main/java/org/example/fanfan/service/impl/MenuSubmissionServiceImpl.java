package org.example.fanfan.service.impl;

import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

import org.example.fanfan.common.ApiException;
import org.example.fanfan.mapper.MenuSubmissionMapper;
import org.example.fanfan.pojo.LoginUser;
import org.example.fanfan.pojo.MenuSubmissionRow;
import org.example.fanfan.service.MenuSubmissionService;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

@Service
public class MenuSubmissionServiceImpl implements MenuSubmissionService {

    private static final long CHINA_OFFSET_MILLIS = 8L * 60 * 60 * 1000;
    private static final long DAY_MILLIS = 24L * 60 * 60 * 1000;

    private final MenuSubmissionMapper mapper;
    private final ObjectMapper objectMapper;
    private final int dailyMax;
    private final int perMinute;
    private final int maxImages;
    private final int maxImageChars;
    private final long exportMaxBytes;
    private final ConcurrentHashMap<String, Deque<Long>> submitHits =
            new ConcurrentHashMap<>();

    public MenuSubmissionServiceImpl(
            MenuSubmissionMapper mapper,
            ObjectMapper objectMapper,
            @Value("${app.submit.daily-max}") int dailyMax,
            @Value("${app.submit.per-minute}") int perMinute,
            @Value("${app.submit.max-images}") int maxImages,
            @Value("${app.submit.max-image-chars}") int maxImageChars,
            @Value("${app.submit.export-max-bytes}") long exportMaxBytes
    ) {
        this.mapper = mapper;
        this.objectMapper = objectMapper;
        this.dailyMax = dailyMax;
        this.perMinute = perMinute;
        this.maxImages = maxImages;
        this.maxImageChars = maxImageChars;
        this.exportMaxBytes = exportMaxBytes;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public Map<String, Object> submit(LoginUser user, JsonNode body) {
        String shop = text(body, "shop").trim();
        JsonNode images = body != null && body.path("images").isArray()
                ? body.path("images")
                : objectMapper.createArrayNode();

        if (shop.isEmpty()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "店名不能为空");
        }
        if (shop.length() > 60) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "店名太长");
        }
        if (images.size() > maxImages) {
            throw new ApiException(
                    HttpStatus.BAD_REQUEST,
                    "一次最多 " + maxImages + " 张图"
            );
        }
        for (JsonNode image : images) {
            String data = image.path("data").asText("");
            if (data.isEmpty()) {
                throw new ApiException(HttpStatus.BAD_REQUEST, "有图片没传全");
            }
            if (data.length() > maxImageChars) {
                throw new ApiException(
                        HttpStatus.PAYLOAD_TOO_LARGE,
                        "有图片太大，请重新拍一张"
                );
            }
        }

        if (submitTooFast(user.id())) {
            throw new ApiException(HttpStatus.TOO_MANY_REQUESTS, "提交太快了，缓一缓再来");
        }

        long[] dayRange = chinaDayRange(System.currentTimeMillis());
        int todayBefore = mapper.countBetween(user.id(), dayRange[0], dayRange[1]);
        if (todayBefore >= dailyMax) {
            Map<String, Object> error = new LinkedHashMap<>();
            error.put("error", "今天已经提交 " + dailyMax + " 家了，明天再来吧");
            error.put("today", todayBefore);
            error.put("left", 0);
            throw new ApiException(HttpStatus.TOO_MANY_REQUESTS, (String) error.get("error"));
        }

        String id = text(body, "id");
        if (id.isBlank()) {
            id = UUID.randomUUID().toString();
        } else if (id.length() > 40) {
            id = id.substring(0, 40);
        }

        boolean inserted = false;
        if (mapper.findById(id) == null) {
            MenuSubmissionRow row = new MenuSubmissionRow();
            row.setId(id);
            row.setUserId(user.id());
            row.setShopName(shop);
            row.setWhereText(limit(text(body, "where"), 120));
            row.setNote(limit(text(body, "note"), 300));
            row.setImages(images.toString());
            row.setCreatedAt(body.path("at").asLong(0L) > 0
                    ? body.path("at").asLong()
                    : System.currentTimeMillis());
            try {
                inserted = mapper.insertSubmission(row) == 1;
            } catch (DuplicateKeyException exception) {
                inserted = false;
            }
        }

        int today = todayBefore + (inserted ? 1 : 0);
        Map<String, Object> response = new LinkedHashMap<>();
        response.put("ok", true);
        response.put("id", id);
        response.put("today", today);
        response.put("left", Math.max(0, dailyMax - today));
        return response;
    }

    @Override
    public Map<String, Object> mine(String userId) {
        List<Map<String, Object>> items = new ArrayList<>();
        for (MenuSubmissionRow row : mapper.listMine(userId, 50)) {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("id", row.getId());
            item.put("shop_name", row.getShopName());
            item.put("status", row.getStatus());
            item.put("review_note", row.getReviewNote());
            item.put("created_at", row.getCreatedAt());
            items.add(item);
        }
        int today = currentDayCount(userId);
        Map<String, Object> response = new LinkedHashMap<>();
        response.put("items", items);
        response.put("today", today);
        response.put("left", Math.max(0, dailyMax - today));
        return response;
    }

    @Override
    public Map<String, Object> pendingSummary(int limit) {
        List<MenuSubmissionRow> rows = mapper.listByStatus("pending", normalizedLimit(limit));
        List<Map<String, Object>> items = new ArrayList<>();
        for (MenuSubmissionRow row : rows) {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("id", row.getId());
            item.put("shop", row.getShopName());
            item.put("where", row.getWhereText());
            item.put("note", row.getNote());
            item.put("images", parseImages(row.getImages()).size());
            item.put("at", row.getCreatedAt());
            items.add(item);
        }
        Map<String, Object> response = new LinkedHashMap<>();
        response.put("count", items.size());
        response.put("items", items);
        return response;
    }

    @Override
    public Map<String, Object> pendingExport(int limit) {
        List<MenuSubmissionRow> rows = mapper.listByStatus("pending", normalizedLimit(limit));
        List<Map<String, Object>> submissions = new ArrayList<>();
        long bytes = 0;
        boolean truncated = false;

        for (MenuSubmissionRow row : rows) {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("id", row.getId());
            item.put("at", row.getCreatedAt());
            item.put("shop", row.getShopName());
            item.put("where", nullToEmpty(row.getWhereText()));
            item.put("note", nullToEmpty(row.getNote()));
            item.put("images", parseImages(row.getImages()));

            long itemBytes;
            try {
                itemBytes = objectMapper.writeValueAsString(item)
                        .getBytes(StandardCharsets.UTF_8).length;
            } catch (JsonProcessingException exception) {
                itemBytes = row.getImages().getBytes(StandardCharsets.UTF_8).length;
            }
            if (bytes + itemBytes > exportMaxBytes) {
                truncated = true;
                break;
            }
            submissions.add(item);
            bytes += itemBytes;
        }

        Map<String, Object> response = new LinkedHashMap<>();
        response.put("v", 1);
        response.put("exportedAt", java.time.Instant.now().toString());
        response.put("count", submissions.size());
        response.put("truncated", truncated);
        response.put("submissions", submissions);
        return response;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public int review(List<String> ids, String status, String note) {
        if (!"accepted".equals(status) && !"rejected".equals(status)) {
            throw new ApiException(
                    HttpStatus.BAD_REQUEST,
                    "status 只能是 accepted 或 rejected"
            );
        }
        if (ids == null || ids.isEmpty()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "ids 不能为空");
        }

        long now = System.currentTimeMillis();
        String normalizedNote = limit(note, 200);
        int updated = 0;
        for (String id : ids.stream().limit(200).toList()) {
            if (id != null && !id.isBlank()) {
                updated += mapper.updateReview(id, status, now, normalizedNote);
            }
        }
        return updated;
    }

    public int configDailyMax() {
        return dailyMax;
    }

    public int configPerMinute() {
        return perMinute;
    }

    public int configMaxImages() {
        return maxImages;
    }

    private int currentDayCount(String userId) {
        long[] dayRange = chinaDayRange(System.currentTimeMillis());
        return mapper.countBetween(userId, dayRange[0], dayRange[1]);
    }

    private long[] chinaDayRange(long now) {
        long chinaNow = now + CHINA_OFFSET_MILLIS;
        long chinaStart = Math.floorDiv(chinaNow, DAY_MILLIS) * DAY_MILLIS;
        long start = chinaStart - CHINA_OFFSET_MILLIS;
        return new long[]{start, start + DAY_MILLIS};
    }

    private boolean submitTooFast(String userId) {
        long now = System.currentTimeMillis();
        Deque<Long> hits = submitHits.computeIfAbsent(
                userId,
                ignored -> new ArrayDeque<>()
        );
        synchronized (hits) {
            while (!hits.isEmpty() && now - hits.peekFirst() >= 60_000) {
                hits.removeFirst();
            }
            hits.addLast(now);
            boolean tooFast = hits.size() > perMinute;
            if (submitHits.size() > 5_000) {
                submitHits.clear();
            }
            return tooFast;
        }
    }

    private List<JsonNode> parseImages(String images) {
        try {
            JsonNode node = objectMapper.readTree(images == null ? "[]" : images);
            if (!node.isArray()) {
                return List.of();
            }
            List<JsonNode> result = new ArrayList<>();
            node.forEach(result::add);
            return result;
        } catch (JsonProcessingException exception) {
            return List.of();
        }
    }

    private int normalizedLimit(int limit) {
        return Math.max(1, Math.min(50, limit));
    }

    private String text(JsonNode body, String field) {
        return body == null ? "" : body.path(field).asText("");
    }

    private String limit(String value, int maxLength) {
        if (value == null) {
            return null;
        }
        return value.length() <= maxLength ? value : value.substring(0, maxLength);
    }

    private String nullToEmpty(String value) {
        return value == null ? "" : value;
    }
}
