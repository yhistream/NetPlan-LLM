package com.guet.netplanllm.service.llm;

import com.guet.netplanllm.algorithm.addressing.SubnetAllocation;
import com.guet.netplanllm.algorithm.plan.PlanSkeleton;
import com.guet.netplanllm.algorithm.requirement.RequirementSpec;
import com.guet.netplanllm.common.LlmStage;
import com.guet.netplanllm.config.NetplanProperties;
import com.guet.netplanllm.service.LlmClient;
import com.guet.netplanllm.service.llm.dto.PlanSkeletonDto;
import com.guet.netplanllm.service.llm.dto.RequirementSpecDto;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.client.ResponseEntity;
import org.springframework.ai.chat.metadata.ChatResponseMetadata;
import org.springframework.ai.chat.metadata.Usage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.converter.BeanOutputConverter;
import org.springframework.ai.converter.StructuredOutputConverter;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

@Component
public class SpringAiLlmClient implements LlmClient {

    private static final Logger log = LoggerFactory.getLogger(SpringAiLlmClient.class);

    private static final String REQUIREMENT_SYSTEM_TEMPLATE = "requirement-parse-system.md";

    private static final String REQUIREMENT_USER_TEMPLATE = "requirement-parse-user.md";

    private static final String PLAN_SYSTEM_TEMPLATE = "plan-generate-system.md";

    private static final String PLAN_USER_TEMPLATE = "plan-generate-user.md";

    private static final String USER_REQUIREMENT_VARIABLE = "userRequirement";

    private static final String REQUIREMENT_SUMMARY_VARIABLE = "requirementSummary";

    private static final String SUBNET_TABLE_VARIABLE = "subnetTable";

    private static final String RETRY_HINT = "\n\n上一次输出未能按约定解析，错误为：";

    private final ObjectProvider<ChatModel> chatModelProvider;

    private final PromptLoader promptLoader;

    private final int maxRetries;

    private final StructuredOutputConverter<RequirementSpecDto> requirementConverter;

    private final StructuredOutputConverter<PlanSkeletonDto> planConverter;

    private volatile ChatClient chatClient;

    public SpringAiLlmClient(ObjectProvider<ChatModel> chatModelProvider, PromptLoader promptLoader,
                             NetplanProperties properties) {
        this.chatModelProvider = chatModelProvider;
        this.promptLoader = promptLoader;
        this.maxRetries = properties.llm().maxRetries();
        this.requirementConverter = new BeanOutputConverter<>(RequirementSpecDto.class);
        this.planConverter = new BeanOutputConverter<>(PlanSkeletonDto.class);
    }

    @Override
    public LlmResult<RequirementSpec> parseRequirement(String rawText) {
        if (rawText == null || rawText.isBlank()) {
            throw new IllegalArgumentException("用户需求原文不能为空");
        }
        return invoke(LlmStage.PARSING, REQUIREMENT_SYSTEM_TEMPLATE, REQUIREMENT_USER_TEMPLATE,
                Map.of(USER_REQUIREMENT_VARIABLE, rawText.trim()), requirementConverter,
                dto -> LlmOutputMapper.toRequirementSpec(rawText, dto));
    }

    @Override
    public LlmResult<PlanSkeleton> generatePlan(RequirementSpec requirement, List<SubnetAllocation> subnets) {
        return invoke(LlmStage.PLANNING, PLAN_SYSTEM_TEMPLATE, PLAN_USER_TEMPLATE,
                Map.of(REQUIREMENT_SUMMARY_VARIABLE, PromptFormatter.requirementSummary(requirement),
                        SUBNET_TABLE_VARIABLE, PromptFormatter.subnetTable(subnets)),
                planConverter, dto -> LlmOutputMapper.toPlanSkeleton(dto, subnets));
    }

    private <D, R> LlmResult<R> invoke(LlmStage stage, String systemTemplate, String userTemplate,
                                       Map<String, String> variables, StructuredOutputConverter<D> converter,
                                       Function<D, R> mapper) {
        String systemPrompt = promptLoader.load(systemTemplate);
        String userPrompt = promptLoader.render(userTemplate, variables);
        String promptDigest = digest(systemPrompt + userPrompt);
        ChatClient client = chatClient(stage, promptDigest);
        RuntimeException lastFailure = null;
        for (int attempt = 0; attempt <= maxRetries; attempt++) {
            String user = attempt == 0 ? userPrompt : userPrompt + RETRY_HINT + message(lastFailure);
            long startedAt = System.nanoTime();
            try {
                ResponseEntity<ChatResponse, D> response = client.prompt()
                        .system(systemPrompt)
                        .user(user)
                        .call()
                        .responseEntity(converter);
                R mapped = mapper.apply(response.entity());
                LlmCallMeta meta = meta(stage, response.response(), elapsedMillis(startedAt), promptDigest);
                log.info("LLM 调用成功（阶段 {}，模型 {}，耗时 {} ms，tokens {}+{}）",
                        stage, meta.model(), meta.latencyMs(), meta.promptTokens(), meta.completionTokens());
                return new LlmResult<>(mapped, meta);
            } catch (RuntimeException e) {
                lastFailure = e;
                log.warn("LLM 输出第 {} 次解析失败（阶段 {}）：{}", attempt + 1, stage, message(e));
            }
        }
        log.error("LLM 输出在重试 {} 次后仍不可解析（阶段 {}）", maxRetries, stage);
        throw new LlmCallException("LLM 输出无法解析（阶段 " + stage + "，已重试 " + maxRetries + " 次）",
                lastFailure, stage, promptDigest);
    }

    private ChatClient chatClient(LlmStage stage, String promptDigest) {
        ChatClient current = chatClient;
        if (current != null) {
            return current;
        }
        synchronized (this) {
            if (chatClient == null) {
                ChatModel chatModel = chatModelProvider.getIfAvailable();
                if (chatModel == null) {
                    throw new LlmCallException("未检测到 ChatModel Bean，请检查 spring.ai.openai.api-key 配置",
                            null, stage, promptDigest);
                }
                chatClient = ChatClient.create(chatModel);
            }
            return chatClient;
        }
    }

    private static LlmCallMeta meta(LlmStage stage, ChatResponse response, long latencyMs, String promptDigest) {
        ChatResponseMetadata metadata = response == null ? null : response.getMetadata();
        Usage usage = metadata == null ? null : metadata.getUsage();
        int promptTokens = intValue(usage == null ? null : usage.getPromptTokens());
        int completionTokens = intValue(usage == null ? null : usage.getCompletionTokens());
        return new LlmCallMeta(stage,
                metadata == null ? null : metadata.getModel(),
                promptTokens,
                completionTokens,
                promptTokens + completionTokens,
                latencyMs,
                promptDigest,
                digest(responseText(response)));
    }

    private static String responseText(ChatResponse response) {
        if (response == null || response.getResult() == null || response.getResult().getOutput() == null) {
            return "";
        }
        String text = response.getResult().getOutput().getText();
        return text == null ? "" : text;
    }

    private static int intValue(Integer value) {
        return value == null ? 0 : value;
    }

    private static String message(RuntimeException failure) {
        String message = failure.getMessage();
        return message == null || message.isBlank() ? failure.getClass().getSimpleName() : message;
    }

    private static long elapsedMillis(long startedAtNanos) {
        return (System.nanoTime() - startedAtNanos) / 1_000_000L;
    }

    private static String digest(String text) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(text.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("当前 JVM 不支持 SHA-256", e);
        }
    }
}