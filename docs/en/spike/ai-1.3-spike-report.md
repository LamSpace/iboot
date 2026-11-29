# AI 1.3 Spike Report (AgentScope Java 2.0.1)

> Language: [English](./ai-1.3-spike-report.md) · [中文](../../zh/spike/ai-1.3-spike-report.md)

> Related change: `openspec/changes/add-agent-orchestration`
> Execution date: 2026-10-28
> Method: temporary verification classes under `iboot-ai`'s test directory, deleted after the conclusion; only this report is kept in the repository.

## 1. Conclusion

**Go (with conditions).**

AgentScope Java 2.0.1 can complete a real "model → tool → model" round trip on Spring Boot 4.0.3 + JDK 25,
and streaming events, runtime context and token usage are all usable. Three conditions must be satisfied
before adoption:

1. **Do not register tools with the `@Tool` annotation**; implement `AgentTool` and register it with `registerAgentTool`. The cause is the victools / Spring AI version conflict (see §5).
2. **Do not rely on `PermissionEngine`'s `ASK` behavior for write confirmation**. `ASK` only applies to `ToolBase`; `AgentTool` is executed directly (see §6). The authorization gate must be carried by our own tool implementation + run state machine.
3. **Tool schemas must be hand-written JSON Schema**, not reflection-generated.

Conditions 1 and 2 do not change `design.md`'s overall design (D4 already says "authorization facts do not
come from the engine"), but "use only `AgentTool`" must become a hard constraint.

## 2. Version Facts (Maven Central / settings.xml Measured)

| Fact | Conclusion |
|---|---|
| Coordinates | `io.agentscope:agentscope-bom:2.0.1` + `agentscope-openai-spring-boot-starter` |
| Mirror | Alibaba Cloud `maven.aliyun.com/repository/public` resolves; POM returns 200 |
| Starter build baseline | Spring Boot **4.0.3** (both openai / dashscope starters) |
| `agentscope-core` bytecode | Java 17 (major 61); no class-version issue on JDK 25 |
| Model configuration | `agentscope.openai.api-key` / `base-url` / `endpoint-path` / `model-name` / `stream` |
| Auto-configuration conditions | A model bean is created only when `agentscope.model.provider=openai` and `agentscope.openai.enabled`; agent beans only when `agentscope.agent.enabled=true` |
| Available version lines | 2.0.1 / 2.0.2 / 2.0.3 / 2.0.4 / 2.1.0-BETA1; all 2.0.x use victools 4.38.0 |
| Dependency arbitration result | Jackson 2 from 2.21.1 down to **2.20.2**; OkHttp from 5.3.2 down to **4.12.0** (both Boot-managed) |

## 3. Verification Environment

- JDK 25, Maven 3.9, `iboot-ai` module; real Bailian `qwen3.8-flash`.
- `enable_thinking=false` is passed through `GenerateOptions.additionalBodyParam`.
- Endpoint: `https://dashscope.aliyuncs.com/compatible-mode/v1`.
- Test group `cloud`, run with `-Dsurefire.excludedGroups=disabled`.

## 4. Hard Gate Results

| # | Gate | Result | Evidence |
|---|---|---|---|
| **S1** | JDK 25 + Boot 4.0.3 start and assemble the model bean | **Passed** | `ApplicationContextRunner` assembles `OpenAIAutoConfiguration`, the `Model` bean exists; full `AiContextTest` starts in 4.6s |
| **S2** | Jackson 2/3 coexist and existing tests stay green | **Passed (with reservation)** | Jackson 2 and 3 serialize in both directions; `mvn -pl iboot-ai test` runs **109** tests, all pass; but the victools conflict is in §5 |
| **S3** | One real tool round trip | **Passed** | The tool is called and the answer is "杭州当前天气：晴，气温 25℃" |
| **S4** | `ASK` can halt rather than hang | **Not established (design changed)** | With an ASK rule configured the tool is still executed (`toolCalled=true`), and `REQUIRE_USER_CONFIRM` does not appear; see §6 |
| **S5** | `RuntimeContext` passes identity to tools | **Passed** | The tool reads `probe=MARKER-9527`, `userId=u-42` |
| **S6** | Model usage is available | **Passed** | `ChatUsage{input=351, output=12, total=363}` |
| **S7** | Streaming events map to SSE | **Passed** | The event sequence includes `AGENT_START / MODEL_CALL_START / TOOL_CALL_START/DELTA/END / TOOL_RESULT_* / TEXT_BLOCK_DELTA / AGENT_RESULT / AGENT_END` |
| **S8** | Tool loop works with thinking off | **Passed** | No `THINKING_BLOCK_*` events; tool round trip and final answer are normal |

## 5. Key Finding: victools Dual-Version Conflict

This is the spike's most important finding, and it is **not a Jackson problem**.

| Component | victools version | `SchemaGenerator.generateSchema` return type |
|---|---|---|
| Spring AI 2.0.1 (`spring-ai-model`) | **5.0.0** | `tools.jackson.databind.node.ObjectNode` (Jackson 3) |
| AgentScope 2.0.1 (`agentscope-core`) | **4.38.0** | `com.fasterxml.jackson.databind.node.ObjectNode` (Jackson 2) |

Maven nearest-wins arbitration picks 5.0.0, so AgentScope's reflective tool registration throws at
runtime:

```
java.lang.NoSuchMethodError: 'com.fasterxml.jackson.databind.node.ObjectNode
com.github.victools.jsonschema.generator.SchemaGenerator.generateSchema(java.lang.reflect.Type, java.lang.reflect.Type[])'
  at io.agentscope.core.util.JsonSchemaUtils.generateSchemaFromType(JsonSchemaUtils.java:133)
  at io.agentscope.core.tool.ToolSchemaGenerator.extractParameterInfo(ToolSchemaGenerator.java:129)
  at io.agentscope.core.tool.ReflectiveFunctionTool.create(ReflectiveFunctionTool.java:129)
```

**Impact**: only the reflective path of `Toolkit.registerTool(object)` (the `@Tool` annotation). After
switching to `registerAgentTool(AgentTool)`, the same scenario passes.

**Handling**: do not change dependency arbitration. AgentScope 2.0.1's `ReActAgent` also references
`JsonSchemaUtils` (the structured-output path), so **structured-output overloads are forbidden**
(`call(..., Class<?>)`); use only plain-text `call/stream`. Both rules are written into `design.md`'s
decision constraints.

**Why not force a single victools version**: downgrading to 4.38.0 breaks Spring AI's structured
output/tool-schema path in the other direction; upgrading to 5.0.0 breaks AgentScope's reflective path.
Both sides use it, and they cannot both be satisfied in one JVM. Avoiding the conflicting path is the
cheapest option.

## 6. Confirmation Mechanism: Built-in ASK Does Not Apply to AgentTool

The signature `PermissionEngine.checkPermission(ToolBase, Map)` means rule matching covers only `ToolBase`.
`AgentTool` bypasses the check and is executed directly:

- With `addAskRule("get_weather", PermissionRule(..., ASK, ...))` configured, a real call still has `toolCalled=true`;
- The event sequence has no `REQUIRE_USER_CONFIRM`;
- The events include the full `TOOL_RESULT_START/TEXT_DELTA/END`.

Conclusion: **write confirmation must be implemented by us**:

1. The write tool's `callAsync` first checks the one-time authorization record in `RuntimeContext`; without authorization it **does not make a downstream request** and returns `ToolResultBlock.text("awaiting_confirmation")` or `ToolResultBlock.suspended(...)`;
2. Upon observing the pending-confirmation result, the run service ends the current stream and moves to `PENDING_APPROVAL`;
3. The second phase is executed by the server with recorded original arguments, without the model.

This matches `design.md` D4; this section just nails down "why not use the engine".

## 7. Events and Usage

`ReActAgent.streamEvents(List<Msg>, RuntimeContext)` returns `Flux<AgentEvent>`, and event names map
one-to-one to the 1.3 SSE design:

| AgentScope event | Corresponding 1.3 SSE |
|---|---|
| `AGENT_START` | `meta` |
| `TOOL_CALL_END` | `step` |
| `TOOL_RESULT_END` | `tool_result` |
| `REQUIRE_USER_CONFIRM` | `pending_approval` (not triggered here; produced by our own gate) |
| `TEXT_BLOCK_DELTA` | `token` |
| `AGENT_RESULT` / `AGENT_END` | `done` |
| `EXCEED_MAX_ITERS` | `error{code=step_limit}` |

Usage: `Msg.getUsage()` returns `ChatUsage{inputTokens, outputTokens, cachedTokens, totalTokens}`. Here it
is the aggregate of the last model call; **per-call metering must accumulate from `MODEL_CALL_END`
events**, verified when implementing quota.

## 8. Risks and Follow-Up

| Risk | Handling |
|---|---|
| Team members misuse `@Tool` / structured output and trigger `NoSuchMethodError` | Add comments and a startup self-check at the `AgentTool` registry; block in code review; this report is the evidence |
| Spring AI later upgrades to a victools version other than 5.x | Rerun the minimal reproduction in §5 after each Spring AI upgrade |
| OkHttp downgraded to 4.12.0 | This tool round trip does not use OkHttp 5-only APIs; if `NoSuchMethodError` appears, explicitly raise okhttp to 5.3.2 and regress MinIO first |
| Per-call usage must be accumulated | Subscribe to `MODEL_CALL_END` in the `AgentRuntime` adapter and lock it with a unit test |
| `@Tool` reflective path unusable | Hand-write tool schemas; same handling as §5 |

## 9. Reproduction Highlights

```xml
<dependency>
  <groupId>io.agentscope</groupId>
  <artifactId>agentscope-openai-spring-boot-starter</artifactId>
</dependency>
```

```yaml
agentscope:
  model:
    provider: openai
  openai:
    api-key: ${DASHSCOPE_CHAT_API_KEY}
    base-url: ${DASHSCOPE_BASE_URL}/v1
    model-name: qwen3.8-flash
    stream: true
```

```java
GenerateOptions options = GenerateOptions.builder()
        .additionalBodyParam("enable_thinking", false)
        .build();
OpenAIChatModel model = OpenAIChatModel.builder()
        .apiKey(key).baseUrl(base + "/v1").modelName("qwen3.8-flash")
        .stream(true).generateOptions(options).build();

Toolkit toolkit = new Toolkit();
toolkit.registerAgentTool(new WeatherTool());   // Do not use registerTool(Object)

ReActAgent agent = ReActAgent.builder()
        .name("spike-agent")
        .sysPrompt("需要数据时必须调用工具，不得臆造。")
        .model(model).toolkit(toolkit).maxIters(3).build();

agent.streamEvents(List.of(userMsg), runtimeContext)
     .subscribe(event -> { /* map to SSE */ });
```

Run command (real call):

```bash
set -a; source .env; set +a
mvn -pl iboot-ai test \
  -Dtest='AgentScopeRealCallSpikeTest' -Dsurefire.excludedGroups=disabled
```

## 10. Impact on the Change

1. `design.md` D1 adds two hard constraints: use only `AgentTool`, and disable structured-output overloads.
2. `tasks.md` 4.1 must implement the adapter with `AgentTool`; 4.3 must accumulate usage from `MODEL_CALL_END`.
3. Replay's fake model must simulate AgentScope's event stream (or test `AgentTool` and the run service directly), and cannot rely on Spring AI's `ChatClient` fixtures.
