# AI 1.1 Spike Report

> Language: [English](./ai-1.1-spike-report.md) · [中文](../../zh/spike/ai-1.1-spike-report.md)

> Related change: `openspec/changes/ai-1-1-spike`
> Execution date: 2026-10-25
> Method: a temporary project outside the repository at `/tmp/iboot-ai-spike`, deleted after the conclusion; only this report is kept in the repository.

## 1. Conclusion

**Go (with conditions).**

Spring AI 2.0.1 can connect to Bailian's OpenAI-compatible endpoint on Spring Boot 4.0.3 + JDK 25:
non-streaming, streaming, Embedding, configuration switching and the main error shapes have all passed in
testing.

Three conditions must be satisfied before adoption:

1. **`base-url` must include `/v1`**. The OpenAI starter appends `/chat/completions` to base-url; `.../compatible-mode` yields 404, and `.../compatible-mode/v1` is correct.
2. **A global `spring.ai.openai.api-key` must be provided**, or unused audio / image auto-configuration must be explicitly disabled. Otherwise `OpenAiAudioSpeechModel` lacks credentials and the whole context fails to start.
3. **The default chat must explicitly set `enable_thinking=false`**. Thinking is on by default for this model; when not disabled, first-token p95 reaches 3.0–4.4 s, failing ROADMAP's "< 3 s", and completion tokens are about 5× higher.

## 2. Version Facts

| Fact | Conclusion |
|---|---|
| Spring Boot | 4.0.3 |
| Spring AI | 2.0.1 (BOM resolves, starter assembles) |
| JDK / Maven | 25.0.3 / 3.9.16 |
| Chat model | `qwen3.8-flash`, 1M context, OpenAI-protocol compatible |
| thinking default | **On**; must be explicitly disabled with `enable_thinking=false` |
| Embedding | `text-embedding-v4`, 1024 dimensions by default, at most 10 inputs per request |
| Endpoint | `https://dashscope.aliyuncs.com/compatible-mode/v1` |
| Key shape | `sk-ws-` prefix (new pay-as-you-go, business-space isolated) |

## 3. Verification Environment

- Linux, 8 cores / 30 GB memory; no Docker, MySQL, Redis, ES or Testcontainers.
- Two `sk-ws-` keys for chat and Embedding respectively, injected through environment variables and never written to any committed file.
- Measurement window: 2026-10-25 13:52–14:20 (Beijing time).
- First-token definition: request sent → first non-empty `delta.content`; 10 runs per group, discarding the first and taking p50 / p95.

## 4. Hard Gate Results

| # | Gate | Result | Key evidence |
|---|---|---|---|
| **H1** | Spring AI 2.0.1 assembles on Boot 4.0.3 | **Passed (with conditions)** | Dependency tree contains `spring-ai-starter-model-openai:2.0.1`, no deepseek starter; context starts; the first failure was the audio model missing credentials |
| **H2** | Non-streaming chat | **Passed** | `model=qwen3.8-flash`, content "收到", `usage = 30 prompt / 1 completion` |
| **H3** | Streaming and first token | **Passed** | Spring AI (thinking off) p50 **650 ms** / p95 **741 ms**; raw curl p50 559 / p95 982 ms |
| **H4** | thinking switch works | **Passed** | The default group shows `reasoning_content`; completion rises from 16 to 75 (50 reasoning) |
| **H5** | Embedding | **Passed** | 1024 dimensions; a batch of 10 succeeds; 11 returns 400 |
| **H6** | Errors are identifiable | **Partially passed** | 401 and client timeout measured; 429 could not be triggered because free quota was sufficient; deferred (see 6.6) |
| **H7** | Configuration switching | **Passed** | Model switch changes only 1 configuration line; with base-url pointing at a local mock the request path is `/v1/chat/completions` |

## 5. thinking Comparison (Core Data)

Prompt: `请用一句话介绍杭州。`

| Group | p50 | p95 | reasoning | completion tokens |
|---|---|---|---|---|
| Raw curl + `enable_thinking=false` | 559 ms | 982 ms | No | 16 |
| Spring AI + `extra-body.enable_thinking=false` | **650 ms** | **741 ms** | Not exposed by the framework | 16 |
| Raw curl + not passed | 1313 ms | 4403 ms | **Yes** | 75 (50 reasoning) |
| Spring AI + not passed (extra-body removed) | 1487 ms | 3017 ms | Same source | 75 |

Conclusion: with thinking disabled, p95 drops from 3.0–4.4 s to 0.74–0.98 s, and output tokens drop to
about 1/5. **The 1.1 default path must disable it**, with deep thinking as a per-conversation option.

## 6. Other Measured Details

### 6.1 Streaming usage

Streaming responses **carry usage**, and it appears in the last chunk with empty `choices`:

```json
{"choices":[],"model":"qwen3.8-flash","usage":{"completion_tokens":43,
"completion_tokens_details":{"reasoning_tokens":25,"text_tokens":43},
"prompt_tokens":66,"total_tokens":109}}
```

The 1.1 SSE parser must: use `[DONE]` or stream close as the termination condition, **not treat
`choices: []` as completion**; take token usage from that chunk.

### 6.2 401

```json
{"error":{"message":"Incorrect API key provided.","type":"invalid_request_error",
"code":"invalid_api_key"}}
```

### 6.3 Embedding Over-Batch

```json
{"error":{"message":"<400> InternalError.Algo.InvalidParameter: Value error,
batch size is invalid, it should not be larger than 10.: input.contents",
"type":"InvalidParameter","code":"InvalidParameter"}}
```

The 1.2 ingestion pipeline must split by **≤10 per batch**.

### 6.4 Client Read Timeout

A local mock accepts the connection but does not respond; `curl --max-time 1`:

```
curl: (28) Operation timed out after 1001 milliseconds with 0 bytes received
```

### 6.5 Configuration Switching

- Model: `qwen3.8-flash` → `qwen3.7-flash`; `git diff --stat` shows only 1 configuration-line change; the call succeeds and the response `model` changes accordingly.
- base-url: after switching to a local mock, startup succeeds and the mock receives `/v1/chat/completions`, with no code changes.

### 6.6 Why the 429 Drill Produced No Result

On 2026-10-25 the Beijing chat key's monthly budget was temporarily set to **¥0.01** with "stop immediately
when budget is reached" enabled. After it took effect, a minimal request still returned **HTTP 200**.

Reason: `qwen3.8-flash` still had **995.11K** of free quota. Bailian's budget counts **actual cost**; free
quota consumption incurs no cost and generates no bill, so the budget circuit breaker cannot trigger. This
is a separate mechanism from the 403 `AllocationQuota.FreeTierOnly` returned when free quota is exhausted.

Handling:

1. The budget was restored to its original value, avoiding a false full 429 after free quota runs out;
2. The item is listed as a pre-acceptance retest for 1.1;
3. Retest conditions: free quota exhausted, or switching to a model / region without free quota (such as Singapore);
4. 1.1 still handles 429 as standard (exponential backoff + retryable hint + `rate_limited` metric), independent of the exact error body.

## 7. Evidence Index

The following files were collected in the temporary spike project, which was deleted as planned; key
excerpts are inlined in this document.

| File | Contents |
|---|---|
| `h1-dependency-tree.txt` | Dependency tree, Spring AI 2.0.1, no deepseek |
| `h1-config-binding.json` | Model and extra-body binding results |
| `h2-nonstream.json` / `h2-nonstream-framework.json` | Raw HTTP and framework non-streaming responses |
| `h3-stream-thinking-off.json` | Spring AI streaming, thinking off |
| `h3-stream-default.json` | Spring AI streaming, default thinking |
| `h3-curl-thinking-off.json` / `h3-curl-default.json` | Raw curl baselines |
| `h3-stream-usage.md` | Streaming usage conclusions |
| `h4-thinking-comparison.md` / `h4-token-comparison.jsonl` | thinking comparison |
| `h5-embedding.json` / `h5-embedding-batch10.json` | Embedding single and batch of 10 |
| `h5-embedding-batch11-error.json` | Over-batch error |
| `h6-401.json` / `h6-timeout.txt` / `h6-429.json` | Error shapes |
| `h6-error-mapping.md` | Error-to-degradation design mapping |
| `h7-model-switch.json` / `h7-config-diff.txt` / `h7-baseurl-mock.log` | Configuration switching |

## 8. Risks and Follow-Up Conditions

| Risk | Handling |
|---|---|
| **429 not measured** | Free quota 995.11K prevents the budget breaker from triggering (see 6.6); listed as a pre-1.1-acceptance retest, conditioned on free quota exhaustion or a model/region without free quota |
| **Model alias drift** | `qwen3.8-flash` is an alias and the vendor may upgrade it silently; 1.1 needs a prompt regression set and must rerun after model changes |
| **Starter over-assembly** | The OpenAI starter assembles audio / image models by default; 1.1 should explicitly disable unused items to avoid unrelated credential requirements |
| **base-url path difference** | The configuration value must include `/v1`; add comments and a startup check in `iboot-ai`'s configuration class to avoid the 404 again |
| **Streaming end semantics** | Usage is in the empty `choices` chunk; the parser must use `[DONE]` as the termination condition |
| **Single vendor** | Chat and Embedding both belong to Bailian, so failure radii overlap; keep base-url / model configurable as the precondition for switching |

## 9. Follow-Up ROADMAP Corrections (Outside This Change)

1. Change the DeepSeek wording in §2.1, §4.1, §6.1 and §7.2 to Bailian `qwen3.8-flash` (fallback `qwen3.7-flash`), keeping Embedding as `text-embedding-v4`.
2. Change the reason in §4.1 "multi-vendor abstraction is an architectural precondition" from "DeepSeek has no embedding" to "single-vendor failure switching".
3. Update R1 to "Bailian OpenAI-compatible layer" verified by the spike; add the "model alias drift" risk.

## 10. Reproduction Highlights

```xml
<dependencyManagement>
  <dependencies>
    <dependency>
      <groupId>org.springframework.ai</groupId>
      <artifactId>spring-ai-bom</artifactId>
      <version>2.0.1</version>
      <type>pom</type>
      <scope>import</scope>
    </dependency>
  </dependencies>
</dependencyManagement>
```

```yaml
spring:
  ai:
    openai:
      api-key: ${DASHSCOPE_CHAT_API_KEY}          # Global fallback, avoiding audio/image assembly failure
      base-url: ${DASHSCOPE_BASE_URL}/v1          # Must include /v1
      chat:
        api-key: ${DASHSCOPE_CHAT_API_KEY}
        options:
          model: qwen3.8-flash
          max-tokens: 4096
          extra-body:
            enable_thinking: false
      embedding:
        api-key: ${DASHSCOPE_EMBEDDING_API_KEY}
        options:
          model: text-embedding-v4
          dimensions: 1024
```

Run command (keys injected from environment variables, never written to disk):

```bash
set -a; source .env; set +a
mvn test -Dtest='NonStreamingTest,EmbeddingTest,StreamingTest'
```
