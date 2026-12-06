/*
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 *
 * SPDX-License-Identifier: Apache-2.0
 */

package com.iboot.ai.application.service.agent;

import com.iboot.ai.application.service.QuotaExceededException;
import com.iboot.ai.domain.agent.AgentContext;
import com.iboot.ai.domain.agent.AgentDefinition;
import com.iboot.ai.domain.agent.AgentRunStatus;
import com.iboot.ai.domain.agent.AgentTool;
import com.iboot.ai.domain.agent.AgentTriggerRecord;
import com.iboot.ai.domain.agent.AgentTriggerStatus;
import com.iboot.ai.infrastructure.config.AiProperties;
import com.iboot.ai.infrastructure.metrics.AiMetrics;
import com.iboot.ai.infrastructure.persistence.AgentRepository;
import com.iboot.ai.infrastructure.persistence.AgentTriggerRepository;
import com.iboot.ai.infrastructure.tool.AgentToolRegistry;
import com.iboot.ai.interfaces.dto.AgentTriggerView;
import com.iboot.kernel.agent.AgentTriggerEvent;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.core.task.TaskExecutor;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import tools.jackson.databind.json.JsonMapper;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 声明式触发应用服务。
 *
 * <p>把业务服务上报的事件映射为服务端固定配置的智能体与 Prompt，以发起用户身份异步执行
 * 只读运行；触发记录以 {@code eventId} 幂等，触发失败不影响调用方业务事务。
 *
 * @author iBoot Team
 * @since 1.0.0
 */
@Service
@ConditionalOnProperty(prefix = "iboot.ai.agent", name = {"enabled", "triggers.enabled"}, havingValue = "true")
public class AgentTriggerApplicationService {

    private static final JsonMapper MAPPER = JsonMapper.builder().build();

    private static final Pattern PLACEHOLDER = Pattern.compile("\\{\\{([A-Za-z0-9_]+)\\}\\}");

    private static final int MAX_SOURCE_REF = 128;

    private static final int MAX_EVENT_ID = 128;

    private static final int MAX_VARIABLE_KEY = 64;

    private static final int MAX_VARIABLE_VALUE = 2_000;

    private static final int MAX_PROMPT_CHARS = 20_000;

    private final AiProperties properties;

    private final AgentTriggerRepository triggerRepository;

    private final AgentRepository agentRepository;

    private final AgentToolRegistry tools;

    private final AgentRunService runService;

    private final AiMetrics metrics;

    private final TaskExecutor taskExecutor;

    /**
     * 创建触发应用服务。
     *
     * @param properties         AI 配置
     * @param triggerRepository  触发记录仓储
     * @param agentRepository    智能体仓储
     * @param tools              工具注册表
     * @param runService         运行服务
     * @param metrics            指标
     * @param taskExecutor       触发运行执行器
     */
    public AgentTriggerApplicationService(AiProperties properties,
                                          AgentTriggerRepository triggerRepository,
                                          AgentRepository agentRepository,
                                          AgentToolRegistry tools,
                                          AgentRunService runService,
                                          AiMetrics metrics,
                                          @Qualifier("agentTriggerTaskExecutor") TaskExecutor taskExecutor) {
        this.properties = properties;
        this.triggerRepository = triggerRepository;
        this.agentRepository = agentRepository;
        this.tools = tools;
        this.runService = runService;
        this.metrics = metrics;
        this.taskExecutor = taskExecutor;
    }

    /**
     * 处理一次声明式触发。
     *
     * @param context 调用者身份与权限
     * @param caller  令牌 {@code act} 中的调用方标识
     * @param request 触发请求
     * @return 触发结果；没有可执行定义时返回无操作
     * @throws AgentTriggerException 请求非法、调用方不允许、目标智能体不可用或含写工具时抛出
     */
    public AgentTriggerResult trigger(AgentContext context, String caller, AgentTriggerRequest request) {
        String source = sourceOf(caller);
        String event = requireText(request.event(), "event_required", "触发事件不能为空", 64);
        AgentTriggerEvent parsed = parseEvent(event);
        if (!parsed.source().equals(source)) {
            throw new AgentTriggerException(400, "event_source_mismatch", "事件来源不匹配");
        }
        String principalType = context.userId() != null && context.userId() == 0L ? "service" : "user";
        String principalId = "service".equals(principalType)
                ? caller : String.valueOf(context.userId());
        if ("service".equals(principalType) && parsed != AgentTriggerEvent.JOB_FAILED) {
            throw new AgentTriggerException(403, "service_event_not_allowed",
                    "服务主体只能上报任务失败事件");
        }
        String sourceRef = requireText(request.sourceRef(), "source_ref_required", "业务引用不能为空",
                MAX_SOURCE_REF);
        String eventId = requireText(request.eventId(), "event_id_required", "幂等键不能为空", MAX_EVENT_ID);
        Map<String, String> variables = validateVariables(request.variables());
        if (!properties.getAgent().getTriggers().isEnabled()) {
            metrics.agentTrigger(source, event, "no_definition");
            return AgentTriggerResult.none();
        }
        AiProperties.Agent.TriggerDefinition definition = findDefinition(source, event);
        if (definition == null || !definition.isEnabled()) {
            metrics.agentTrigger(source, event, "no_definition");
            return AgentTriggerResult.none();
        }
        if (definition.getRequiredPermission() != null && !definition.getRequiredPermission().isBlank()
                && !context.hasPermission(definition.getRequiredPermission())) {
            metrics.agentTrigger(source, event, "rejected");
            return AgentTriggerResult.none();
        }
        AgentTriggerRecord existing = triggerRepository.findByEventId(eventId).orElse(null);
        if (existing != null) {
            metrics.agentTrigger(source, event, "duplicate");
            return AgentTriggerResult.of(existing);
        }
        AgentDefinition agent = agentRepository.findEnabledAgent(definition.getAgentId())
                .orElseThrow(() -> new AgentTriggerException(409, "agent_not_found", "目标智能体不存在或已停用"));
        requireReadOnly(agent);
        String prompt = render(definition.getPromptTemplate(), variables);
        long triggerId;
        try {
            triggerId = triggerRepository.insert(new AgentTriggerRecord(null, eventId, source, event, sourceRef,
                    definition.getAgentId(), context.userId(), principalType, principalId, null,
                    AgentTriggerStatus.RECEIVED, null, null, null, null));
        } catch (DuplicateKeyException e) {
            metrics.agentTrigger(source, event, "duplicate");
            return triggerRepository.findByEventId(eventId)
                    .map(AgentTriggerResult::of)
                    .orElseThrow(() -> new AgentTriggerException(409, "trigger_conflict", "触发记录冲突"));
        }
        metrics.agentTrigger(source, event, "accepted");
        AgentRunService.StartedRun started;
        try {
            started = runService.start(context, agent, "trigger-" + triggerId, prompt);
        } catch (RuntimeException e) {
            finish(triggerId, AgentTriggerStatus.FAILED, null, errorCode(e), source, event);
            throw new AgentTriggerException(503, "trigger_unavailable", "触发运行启动失败");
        }
        triggerRepository.markRunning(triggerId, started.runId());
        try {
            taskExecutor.execute(() -> subscribe(triggerId, started, source, event));
        } catch (RuntimeException e) {
            finish(triggerId, AgentTriggerStatus.FAILED, null, "trigger_unavailable", source, event);
            throw new AgentTriggerException(503, "trigger_unavailable", "触发执行器不可用");
        }
        return new AgentTriggerResult(triggerId, started.runId(), AgentTriggerStatus.RECEIVED, false);
    }

    /**
     * 查询一条触发记录，按用户隔离。
     *
     * @param context 调用者身份
     * @param id      触发 ID
     * @return 触发视图
     * @throws AgentTriggerException 记录不存在或不属于当前用户时抛出 404
     */
    public AgentTriggerView find(AgentContext context, long id) {
        AgentTriggerRecord record = triggerRepository.findById(id)
                .filter(item -> visible(item, context))
                .orElseThrow(() -> new AgentTriggerException(404, "trigger_not_found", "触发记录不存在"));
        return AgentTriggerView.from(record);
    }

    /**
     * 按来源与业务引用查询触发记录，按用户隔离。
     *
     * @param context   调用者身份
     * @param source    来源
     * @param sourceRef 业务引用
     * @return 触发视图列表
     * @throws AgentTriggerException 参数非法时抛出 400
     */
    public List<AgentTriggerView> list(AgentContext context, String source, String sourceRef) {
        String normalizedSource = requireText(source, "source_required", "来源不能为空", 32);
        if (!"workflow".equals(normalizedSource) && !"job".equals(normalizedSource)) {
            throw new AgentTriggerException(400, "source_invalid", "未知来源：" + normalizedSource);
        }
        String normalizedRef = requireText(sourceRef, "source_ref_required", "业务引用不能为空", MAX_SOURCE_REF);
        boolean includeService = "job".equals(normalizedSource) && context.hasPermission("job:log");
        return triggerRepository.findBySourceRef(normalizedSource, normalizedRef, context.userId(), includeService)
                .stream()
                .map(AgentTriggerView::from)
                .toList();
    }

    private boolean visible(AgentTriggerRecord record, AgentContext context) {
        if (record.userId().equals(context.userId())) {
            return true;
        }
        return "service".equals(record.principalType()) && "job".equals(record.source())
                && context.hasPermission("job:log");
    }

    private String sourceOf(String caller) {
        if ("iboot-workflow".equals(caller)) {
            return "workflow";
        }
        if ("iboot-job".equals(caller)) {
            return "job";
        }
        throw new AgentTriggerException(403, "caller_not_allowed", "调用方无权触发智能体");
    }

    private AgentTriggerEvent parseEvent(String event) {
        try {
            return AgentTriggerEvent.parse(event);
        } catch (IllegalArgumentException e) {
            throw new AgentTriggerException(400, "unknown_event", "未知触发事件：" + event);
        }
    }

    private String requireText(String value, String code, String message, int max) {
        if (value == null || value.isBlank()) {
            throw new AgentTriggerException(400, code, message);
        }
        String trimmed = value.trim();
        if (trimmed.length() > max) {
            throw new AgentTriggerException(400, code, message + "（超长）");
        }
        return trimmed;
    }

    private Map<String, String> validateVariables(Map<String, String> variables) {
        if (variables == null || variables.isEmpty()) {
            return Map.of();
        }
        int total = 0;
        Map<String, String> normalized = new LinkedHashMap<>();
        for (Map.Entry<String, String> entry : variables.entrySet()) {
            String key = entry.getKey();
            String value = entry.getValue();
            if (key == null || key.isBlank() || key.length() > MAX_VARIABLE_KEY
                    || "variablesJson".equals(key) || value == null || value.length() > MAX_VARIABLE_VALUE) {
                throw new AgentTriggerException(400, "variables_invalid", "触发变量非法");
            }
            total += key.length() + value.length();
            normalized.put(key, value);
        }
        int maxChars = Math.max(1, properties.getAgent().getTriggers().getMaxVariablesChars());
        if (total > maxChars) {
            throw new AgentTriggerException(400, "variables_too_large", "触发变量超过长度上限");
        }
        return normalized;
    }

    private AiProperties.Agent.TriggerDefinition findDefinition(String source, String event) {
        for (AiProperties.Agent.TriggerDefinition definition
                : properties.getAgent().getTriggers().getDefinitions()) {
            if (source.equals(definition.getSource()) && event.equals(definition.getEvent())) {
                return definition;
            }
        }
        return null;
    }

    private void requireReadOnly(AgentDefinition agent) {
        List<AgentTool> allowed = tools.allowed(agent.toolAllowlist());
        for (AgentTool tool : allowed) {
            if (!tool.readOnly()) {
                throw new AgentTriggerException(409, "agent_trigger_requires_read_only",
                        "触发运行只允许只读工具：" + tool.name());
            }
        }
    }

    private String render(String template, Map<String, String> variables) {
        Map<String, String> values = new LinkedHashMap<>(variables);
        try {
            values.put("variablesJson", MAPPER.writeValueAsString(variables));
        } catch (RuntimeException e) {
            throw new AgentTriggerException(400, "variables_invalid", "触发变量序列化失败");
        }
        Matcher matcher = PLACEHOLDER.matcher(template);
        StringBuilder rendered = new StringBuilder();
        while (matcher.find()) {
            String value = values.getOrDefault(matcher.group(1), "");
            matcher.appendReplacement(rendered, Matcher.quoteReplacement(value));
        }
        matcher.appendTail(rendered);
        if (rendered.length() > MAX_PROMPT_CHARS) {
            throw new AgentTriggerException(400, "prompt_too_long", "渲染后的 Prompt 过长");
        }
        return rendered.toString();
    }

    private void subscribe(long triggerId, AgentRunService.StartedRun started, String source, String event) {
        StringBuilder result = new StringBuilder();
        AtomicReference<AgentTriggerStatus> status = new AtomicReference<>();
        AtomicReference<String> errorCode = new AtomicReference<>();
        started.events()
                .doOnNext(runEvent -> handle(runEvent, result, status, errorCode))
                .doOnError(error -> {
                    status.set(AgentTriggerStatus.FAILED);
                    errorCode.set(errorCode(error));
                })
                .doOnComplete(() -> {
                    AgentTriggerStatus finalStatus = status.get();
                    if (finalStatus == null) {
                        finalStatus = AgentTriggerStatus.FAILED;
                        errorCode.set("agent_error");
                    }
                    finish(triggerId, finalStatus, result.toString(), errorCode.get(), source, event);
                })
                .subscribe();
    }

    private void handle(AgentRunEvent runEvent, StringBuilder result,
                        AtomicReference<AgentTriggerStatus> status, AtomicReference<String> errorCode) {
        switch (runEvent.name()) {
            case "token" -> append(result, String.valueOf(runEvent.data().get("delta")));
            case "done" -> {
                String runStatus = String.valueOf(runEvent.data().get("status"));
                if (AgentRunStatus.COMPLETED.name().equals(runStatus)) {
                    status.set(AgentTriggerStatus.COMPLETED);
                } else {
                    status.set(AgentTriggerStatus.FAILED);
                    errorCode.set(AgentRunStatus.PENDING_APPROVAL.name().equals(runStatus)
                            ? "pending_not_allowed"
                            : "agent_not_completed");
                }
            }
            case "error" -> {
                status.set(AgentTriggerStatus.FAILED);
                errorCode.set(String.valueOf(runEvent.data().get("code")));
            }
            default -> {
                // meta / step / tool_result 不进入结果文本
            }
        }
    }

    private void append(StringBuilder result, String delta) {
        if (delta == null || "null".equals(delta)) {
            return;
        }
        int max = Math.max(1, properties.getAgent().getMaxResultChars());
        if (result.length() >= max) {
            return;
        }
        int remaining = max - result.length();
        result.append(delta, 0, Math.min(delta.length(), remaining));
    }

    private void finish(long triggerId, AgentTriggerStatus status, String result, String errorCode,
                        String source, String event) {
        AgentTriggerStatus finalStatus = status == null ? AgentTriggerStatus.FAILED : status;
        String resultText = result == null || result.isBlank() ? null : result;
        triggerRepository.markFinished(triggerId, finalStatus, resultText, errorCode);
        metrics.agentTriggerRun(source, event, finalStatus.name().toLowerCase());
    }

    private String errorCode(Throwable error) {
        return error instanceof QuotaExceededException ? "quota_exceeded" : "agent_error";
    }
}
