package org.example.fanfan.service;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.example.fanfan.pojo.AgentRequest;
import org.example.fanfan.pojo.CravingIntent;
import org.example.fanfan.pojo.LoginUser;
import org.example.fanfan.service.AgentToolService.AgentContext;
import org.springframework.stereotype.Service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

@Service
public class AgentRunService {

    private static final int MAX_STEPS = 14;

    private final LlmProxyService llmProxyService;
    private final AgentToolService toolService;
    private final CravingIntentService cravingIntentService;
    private final ObjectMapper objectMapper;

    public AgentRunService(
            LlmProxyService llmProxyService,
            AgentToolService toolService,
            CravingIntentService cravingIntentService,
            ObjectMapper objectMapper
    ) {
        this.llmProxyService = llmProxyService;
        this.toolService = toolService;
        this.cravingIntentService = cravingIntentService;
        this.objectMapper = objectMapper;
    }

    public Map<String, Object> run(LoginUser user, AgentRequest request) {
        CravingIntent cravingIntent = cravingIntentService.resolve(
                request.getCravingText()
        );
        AgentContext context = toolService.newContext(
                user,
                request,
                cravingIntent
        );
        if (!llmProxyService.isConfigured()) {
            return fallbackResult(
                    context,
                    "后端未配置 DEEPSEEK_API_KEY，已使用本地算法"
            );
        }

        ArrayNode tools = toolService.tools();
        ArrayNode messages = objectMapper.createArrayNode();
        messages.addObject()
                .put("role", "system")
                .put("content", systemPrompt(request, tools, cravingIntent));
        messages.addObject()
                .put("role", "user")
                .put("content", objectMapper.valueToTree(request).toString());

        try {
            for (int step = 1; step <= MAX_STEPS; step++) {
                ObjectNode payload = objectMapper.createObjectNode();
                payload.put("model", "deepseek-chat");
                payload.put("temperature", 0.25);
                payload.put("max_tokens", 2048);
                payload.set("messages", messages);
                payload.set("tools", tools);
                payload.put("tool_choice", "auto");

                Map<String, Object> response = llmProxyService.chat(payload);
                String text = String.valueOf(response.getOrDefault("text", ""));
                JsonNode toolCallsNode = objectMapper.valueToTree(
                        response.getOrDefault("tool_calls", List.of())
                );

                if (!toolCallsNode.isArray() || toolCallsNode.isEmpty()) {
                    ToolCall parsed = parseTextToolCall(text);
                    if (parsed == null) {
                        if (!text.isBlank()) {
                            messages.addObject()
                                    .put("role", "assistant")
                                    .put("content", text);
                        }
                        messages.addObject()
                                .put("role", "user")
                                .put("content",
                                        "请继续调用工具；最终必须调用 finalize，"
                                                + "且店铺和菜品 ID 必须来自工具结果。");
                        continue;
                    }
                    Map<String, Object> output = executeTool(
                            parsed.name(),
                            parsed.arguments(),
                            context,
                            step
                    );
                    if (context.finalized() != null) {
                        return successResult(
                                context,
                                context.finalized(),
                                context.trace(),
                                "agent"
                        );
                    }
                    messages.addObject()
                            .put("role", "assistant")
                            .put("content", text);
                    messages.addObject()
                            .put("role", "user")
                            .put("content",
                                    "工具 " + parsed.name() + " 返回："
                                            + objectMapper.writeValueAsString(output));
                    continue;
                }

                ObjectNode assistant = messages.addObject();
                assistant.put("role", "assistant");
                assistant.put("content", text);
                assistant.set("tool_calls", toolCallsNode);

                for (JsonNode toolCall : toolCallsNode) {
                    String id = toolCall.path("id").asText("call_" + UUID.randomUUID());
                    String name = toolCall.path("function").path("name").asText("");
                    JsonNode arguments = parseArguments(
                            toolCall.path("function").path("arguments")
                    );
                    Map<String, Object> output = executeTool(
                            name,
                            arguments,
                            context,
                            step
                    );

                    ObjectNode toolMessage = messages.addObject();
                    toolMessage.put("role", "tool");
                    toolMessage.put("tool_call_id", id);
                    toolMessage.put("name", name);
                    toolMessage.put(
                            "content",
                            objectMapper.writeValueAsString(output)
                    );

                    if (context.finalized() != null) {
                        return successResult(
                                context,
                                context.finalized(),
                                context.trace(),
                                "agent"
                        );
                    }
                }
            }
        } catch (Exception exception) {
            return fallbackResult(
                    context,
                    "Agent 执行失败，已回退本地算法：" + exception.getMessage()
            );
        }

        return fallbackResult(context, "Agent 达到步数上限，已回退本地算法");
    }

    private Map<String, Object> executeTool(
            String name,
            JsonNode args,
            AgentContext context,
            int step
    ) {
        Map<String, Object> output = toolService.execute(name, args, context);
        Map<String, Object> trace = new LinkedHashMap<>();
        trace.put("step", step);
        trace.put("tool", name);
        trace.put(
                "summary",
                summarizeToolOutput(name, output)
        );
        context.trace().add(trace);
        return output;
    }

    private String summarizeToolOutput(
            String name,
            Map<String, Object> output
    ) {
        if (output.containsKey("error")) {
            return "失败：" + output.get("error");
        }
        if (output.containsKey("errors")) {
            return "校验失败：" + output.get("errors");
        }
        Object count = output.get("count");
        if (count != null) {
            return "返回 " + count + " 条结果";
        }
        if (Boolean.TRUE.equals(output.get("ok"))) {
            return "执行成功";
        }
        return name + " 执行完成";
    }

    private Map<String, Object> fallbackResult(
            AgentContext context,
            String notice
    ) {
        Map<String, Object> plan = toolService.fallback(context);
        if (plan.containsKey("error")) {
            Map<String, Object> error = new LinkedHashMap<>();
            error.put("ok", false);
            error.put("error", plan.get("error"));
            error.put("notice", notice);
            error.put("cravingIntent", context.cravingIntent().toMap());
            error.put("trace", context.trace());
            return error;
        }
        Map<String, Object> response = successResult(
                context,
                plan,
                context.trace(),
                "algorithm"
        );
        response.put("notice", notice);
        return response;
    }

    private Map<String, Object> successResult(
            AgentContext context,
            Map<String, Object> plan,
            List<Map<String, Object>> trace,
            String source
    ) {
        Map<String, Object> response = new LinkedHashMap<>();
        response.put("ok", true);
        response.put("source", source);
        response.put("restaurant", plan.get("shop"));
        response.put("items", plan.get("items"));
        response.put("total", plan.get("total"));
        response.put("perPerson", plan.get("perPerson"));
        response.put("reason", plan.getOrDefault("reason", ""));
        response.put("anchorDishId", plan.getOrDefault("anchorDishId", ""));
        response.put(
                "menuEvidence",
                plan.getOrDefault("menuEvidence", "collected")
        );
        response.put(
                "availabilityConfidence",
                plan.getOrDefault("availabilityConfidence", "confirmed")
        );
        response.put("caveat", plan.getOrDefault("caveat", ""));
        response.put("cravingIntent", context.cravingIntent().toMap());
        response.put("ranking", toolService.ranking(context, plan));
        response.put("trace", trace);
        return response;
    }

    private String systemPrompt(
            AgentRequest request,
            ArrayNode tools,
            CravingIntent cravingIntent
    ) {
        return """
                你是饭饭的餐饮决策 Agent。你必须通过工具获取事实，不能编造店铺或菜品。
                工作顺序必须是：
                1. 先读取用户画像。
                2. 调用 find_candidate_shops，先按已选坐标的搜索范围找真实店铺。
                   这一步会返回距离、高德评分、人均、菜系和 menuCollected。
                3. 对菜单已采集的店，调用 plan_tables_for_shops 并传 shop_id；
                   后端会只用该店真实菜单配桌。
                4. 对未采集菜单的店，可以结合店名、菜系、高德类型、距离、评分
                   和用户需求，先从 search_dishes 返回的真实菜品中挑选 3～8 个
                   该店大概率提供的菜，再把 dish_id 放进 plan_tables_for_shops
                   的 inferred_dish_ids，并传对应 shop_id。
                5. 优先处理排名靠前的 3～4 家候选店。plan_tables_for_shops
                   会按需求、距离、高德评分、荤素完整度、预算和个人偏好排序。
                6. 选择排名最优的一套完整桌型，调用 finalize；必须携带该桌型的
                   plan_id，并原样提交全部 dishes。不能删成一道菜。

                如果请求带有 targetShopId，或用户明确说出了某家已采集店名：
                - 只能推荐该店，不得换到附近其他店铺。
                - 必须从该店真实菜单配一桌完整菜。

                吃饭必须有主菜/肉菜和蔬菜配菜；吃面必须有面类主食和配菜/汤。
                人数较多时要增加荤菜和蔬菜数量；整桌金额不得超过
                budgetPerPerson × people。

                校外高德店铺通常没有采集到真实菜单。
                当工具结果里 menuEvidence=uncollected 时：
                - 不要把 menu 为空或菜单少当成店铺不提供这些菜，也不要因此淘汰该店。
                - 可以结合店名、cuisine/type、距离、评分，以及用户想吃的内容，
                  判断这家店大概率能不能做候选菜。
                - 只提交工具真实返回过的 dish_id；不要把推测说成已核实。
                - 推荐理由要明确体现“菜单未采集，按店铺类型推测，价格仅供参考”。
                - 只有当店铺类型与需求明显冲突时才淘汰。

                当请求包含 avoidShopIds 或 avoidDishIds 时，这是用户点击
                “重新推荐”后形成的排除名单：
                - 不得再次推荐名单里的店铺或菜品。
                - 新工具已经会排除这些内容，不能自行恢复旧店、旧主菜或旧桌型。

                当前请求：
                city=%s
                place=%s
                school=%s
                category=%s
                budgetPerPerson=%s
                people=%s
                targetShopId=%s
                用户勾选标签=%s
                原始今日想吃=%s

                后端已解析的今日想吃意图：
                query=%s
                tagsAny=%s
                excludeTags=%s
                调用 search_dishes 时优先使用这套结构化意图；
                不要把原始整句口语直接放进 query。

                可用工具数量：%d。
                工具调用失败时换条件重试，但总步数最多 14 步。
                不要输出 Markdown，不要虚构 ID。
                """.formatted(
                request.getCity(),
                request.getPlace(),
                request.getSchool(),
                request.getCategory(),
                request.getBudgetPerPerson(),
                request.getPeople(),
                request.getTargetShopId(),
                request.getCravingTags(),
                request.getCravingText(),
                cravingIntent.query(),
                cravingIntent.tagsAny(),
                cravingIntent.excludeTags(),
                tools.size()
        );
    }

    private ToolCall parseTextToolCall(String text) {
        if (text == null || text.isBlank()) {
            return null;
        }
        int start = text.indexOf('{');
        int end = text.lastIndexOf('}');
        if (start < 0 || end <= start) {
            return null;
        }
        try {
            JsonNode node = objectMapper.readTree(text.substring(start, end + 1));
            String name = node.path("tool").asText(
                    node.path("name").asText("")
            );
            if (name.isBlank()) {
                return null;
            }
            return new ToolCall(name, node.path("args"));
        } catch (Exception exception) {
            return null;
        }
    }

    private JsonNode parseArguments(JsonNode node) {
        if (node == null) {
            return objectMapper.createObjectNode();
        }
        if (node.isObject()) {
            return node;
        }
        String text = node.asText("");
        try {
            return text.isBlank()
                    ? objectMapper.createObjectNode()
                    : objectMapper.readTree(text);
        } catch (Exception exception) {
            return objectMapper.createObjectNode();
        }
    }

    private record ToolCall(String name, JsonNode arguments) {
    }
}
