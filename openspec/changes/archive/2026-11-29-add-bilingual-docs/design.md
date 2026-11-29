> 本设计是 `docs/superpowers/specs/2026-11-29-docs-bilingual-design.md` 的归档副本；实施完成后临时副本删除，本文件保留。

# 项目文档双语化设计

- 日期：2026-11-29
- 状态：待批准
- 范围：除 `ROADMAP.md` 外的全部项目文档

## 1. 意图与背景

iBoot 代码托管在 GitHub，主要面向国际用户。当前只有根 `README.md`（英文）与
`README.zh-CN.md`（中文）是双语的；`docs/` 下 28 篇正文、文档索引、`docs/spike/`
历史报告，以及 `docker/README.md`、`scripts/README.md` 都只有中文版。英文 `README.md`
引用这些文档时只能逐条标注 “(Chinese)”，国际读者无法继续阅读。

目标是把除 `ROADMAP.md` 外的全部项目文档做双语化：中文版 README 引用中文文档，
英文版 README 引用英文文档，并且两种语言的内容**可验证地保持一致**，而不是靠约定。

中文版始终是内容的事实源；英文版是其镜像翻译。

## 2. 范围

### 2.1 纳入

| 范围 | 文件数 | 约字节数 | 说明 |
|---|---|---|---|
| `docs/01`–`docs/28` | 28 | 946 KB | 主体文档 |
| `docs/README.md` | 1 | 10 KB | 中文文档索引 |
| `docs/spike/README.md` + 9 篇报告 | 10 | 75 KB | 历史选型证据 |
| `docker/README.md` | 1 | 27 KB | 容器与编排说明 |
| `scripts/README.md` | 1 | 10 KB | 脚本索引 |
| 根 `README.md` / `README.zh-CN.md` | 2 | — | 已有双语，仅调整导航链接；不纳入翻译锁定 |
| **合计** | **43** | **约 1.02 MB** | |

### 2.2 排除

- `ROADMAP.md`（60 KB）：按决定保持中文；英文文档中引用时标注 “(Chinese)”。
- `CLAUDE.md`：面向 AI 助手的工程约定，不属于对外文档。
- `openspec/**`：变更记录与规格快照，按 OpenSpec 约定保持原样。
- 代码注释、Javadoc、`.env` 注释、提交信息：不在本次范围。
- `LICENSE`、`docs/superpowers/**`：非项目文档。

## 3. 目标与非目标

### 目标

1. 每个纳入范围的文档都有可预测路径的英文版。
2. 英文 `README.md` 的文档链接全部指向英文文档；中文 `README.zh-CN.md` 指向中文文档。
3. 每一对中英文档通过机器检查和人工复核两种方式验证一致。
4. CI 能阻止“中文改了、英文没跟上”的静默漂移。
5. 现有中文文档路径保持不变，不产生死链。

### 非目标

- 不翻译 `ROADMAP.md`。
- 不借机重写、精简或“改进”中文文档内容；只增加语言切换入口和必要的过时说明修正。
- 不引入文档站点生成器（MkDocs/Docusaurus）或翻译流水线。
- 不做基于浏览器语言的自动跳转。
- 不翻译代码、命令、配置键、版本号、API 路径、日志与错误信息。

### 反目标（即使技术上完成也算失败）

- 英文文档静默滞后，却仍显得权威。
- 出现第二份事实源：英文版增删内容、改变结论或弱化限制条件。
- 为维持双语而要求每次文档改动都手工重跑一整套流程，最终被绕过。

## 4. 约束

- GitHub 渲染 Markdown，标题锚点由标题文本生成；翻译标题会改变锚点，所有文档内锚点链接必须同步改写。
- 仓库没有文档构建步骤；检查必须是静态脚本 + CI，不依赖服务启动。
- 现有中文路径被 199 处文档内链、`ROADMAP.md` 和仓库外链接引用，不能重命名。
- 现有 CI（`.github/workflows/regress.yml`）面向回归，不适合承载文档检查；文档检查应独立且一分钟内完成。
- 仓库脚本以 bash 为主，CI 已使用 `python3`，两者都可作为检查工具。

## 5. 方案选择

| 方案 | 内容 | 取舍 | 结论 |
|---|---|---|---|
| A | 除 `ROADMAP.md` 外全部文档双语 | 翻译与维护成本最高，但国际读者可完整自查 | **已选定** |
| B | 只译核心起步文档，深度手册保留中文并标注 | 成本低，但国际用户仍需读中文操作手册 | 未采纳 |
| C | 不译正文，只做英文导读页 | 成本最低，不满足“完整面向国际用户” | 未采纳 |

选定 A 后，设计的重点从“译哪些”转为“**如何让一致性可验证、可维护**”。

## 6. 设计

### 6.1 目录结构与命名

英文文档放在 `docs/en/` 镜像目录，文件名用数字前缀 + 英文 slug；中文文档路径不动。
三个辅助 README 使用同目录 `README.en.md`。

```text
docs/
├── README.md                     # 中文索引（路径不变）
├── 01-项目概述.md … 28-….md       # 中文正文（路径不变）
├── en/
│   ├── README.md                 # 英文索引
│   ├── 01-project-overview.md
│   ├── 02-tech-stack.md
│   ├── …（对应 28 篇）
│   └── spike/
│       ├── README.md
│       └── ai-1.1-spike-report.md …（沿用现有英文文件名）
docker/README.en.md
scripts/README.en.md
```

中文到英文的文件名映射：

| 中文 | 英文 |
|---|---|
| 01-项目概述 | 01-project-overview |
| 02-技术栈 | 02-tech-stack |
| 03-架构设计 | 03-architecture |
| 04-功能模块 | 04-feature-modules |
| 05-快速开始 | 05-quick-start |
| 06-API 集成 | 06-api-integration |
| 07-数据库设计 | 07-database-design |
| 08-部署指南 | 08-deployment |
| 09-后端技术架构详解 | 09-backend-architecture |
| 10-后端配置详解 | 10-backend-configuration |
| 11-可观测性设计 | 11-observability |
| 12-二级缓存设计 | 12-two-level-cache |
| 13-CloudEvents 集成 | 13-cloudevents |
| 14-MapStruct 集成 | 14-mapstruct |
| 15-SSE 推送集成 | 15-sse-push |
| 16-虚拟线程指南 | 16-virtual-threads |
| 17-国际化设计 | 17-i18n-design |
| 18-国际化开发指南 | 18-i18n-development-guide |
| 19-JavaDoc 规范 | 19-javadoc-guide |
| 20-多渠道通知操作指南 | 20-notification-guide |
| 21-数据备份与恢复操作指南 | 21-backup-restore-guide |
| 22-AI 工作台操作指南 | 22-ai-workbench-guide |
| 23-微服务底座操作指南 | 23-microservice-foundation-guide |
| 24-SkyWalking 与 Tempo 对比实验 | 24-skywalking-tempo-comparison |
| 25-开发者 CLI 操作指南 | 25-developer-cli-guide |
| 26-CI 与个人访问令牌 | 26-ci-and-pat |
| 27-TLS 与零信任操作指南 | 27-tls-zero-trust-guide |
| 28-TLS 与零信任当前基线与例外 | 28-tls-zero-trust-baseline |

不采用 `docs/01-项目概述.en.md` 这类同目录后缀，原因：中文文件名在 URL 中会被百分号编码，
对国际读者不可读；`ls docs/` 也会变成中英混排。也不把中文文件改名为 `*.zh-CN.md`，
因为会破坏 199 处内链和外部链接。

### 6.2 语言路由

- 根 `README.md`（英文）：文档表中的链接改指 `docs/en/` 下对应文件；`ROADMAP` 链接保留并标注 “(Chinese)”。
- 根 `README.zh-CN.md`（中文）：链接保持指向中文文档；删除“`docs/` 下详细文档目前以中文维护”的说明。
- `docs/README.md`（中文索引）：顶部语言行增加 `[English](./en/README.md)`，正文链接保持中文。
- `docs/en/README.md`（英文索引）：沿用中文索引的章节结构，链接指向英文文档，`ROADMAP` 标注
  “(Chinese)”；分批期间只列已翻译文档，最终批次补齐全部条目。
- `docs/spike/README.md` 与 `docs/en/spike/README.md` 同理。
- 每篇正文标题下增加语言切换行：

```markdown
# 01 项目概述

> 语言：[中文](./01-项目概述.md) · [English](./en/01-project-overview.md)
```

```markdown
# 01 Project Overview

> Language: [English](./01-project-overview.md) · [中文](../01-项目概述.md)
```

### 6.3 翻译规则

翻译必须是对中文原文的逐段镜像，不是改写成“更适合英文读者”的新文档。

1. 章节、表格、代码块、列表项一一对应；不增、不删、不合并、不调序。
2. 结论、限制条件、例外、版本号、端口、路径、数量必须与中文一致，不得弱化或省略。
3. 代码块、行内代码、命令、环境变量、配置键、API 路径、URL、日志原文逐字保留。
4. 代码块内的中文注释按行翻译，并保持行数不变（便于结构校验）。
5. 科技名词使用固定译法，统一登记在 `docs/en/GLOSSARY.md`。
6. 标题使用句首大写（sentence case），不加句号。
7. 文档内链全部改指 `docs/en/` 下英文对应文件；锚点按英文标题重新计算。
8. 指向 `ROADMAP.md` 的链接改为 `../../ROADMAP.md` 或 `../ROADMAP.md` 并标注 “(Chinese)”。
9. 外部链接、徽章、图片地址保持原样。
10. 不添加“本文由中文翻译”的免责声明；同步状态由锁文件与 CI 表达。

### 6.4 一致性验证

机器检查是门槛，人工复核是语义层的把关。两者都通过后，才允许更新锁文件。

#### 6.4.1 清单与锁文件

新增 `docs/en/i18n-lock.json`，记录每一对文档及两侧内容指纹，并显式登记尚未翻译的文档：

```json
{
  "version": 1,
  "pairs": [
    {
      "source": "docs/01-项目概述.md",
      "en": "docs/en/01-project-overview.md",
      "sourceSha256": "<sha256 of Chinese source when last reviewed>",
      "enSha256": "<sha256 of English file when last reviewed>"
    }
  ],
  "pending": [
    "docs/23-微服务底座操作指南.md"
  ],
  "planned": {
    "docs/23-微服务底座操作指南.md": "docs/en/23-microservice-foundation-guide.md"
  }
}
```

规则：

- 每个纳入范围的中文文档必须出现在 `pairs` 或 `pending` 中；缺项、多项、重复项都报错。
- `pairs` 中中文或英文任一文件的哈希与锁文件不一致 → 失败，提示“内容已变更，需重新翻译/复核并更新锁”。
- 只有完成翻译、机器检查与独立复核后，才能更新 `sourceSha256` 与 `enSha256`；英文单边改动同样需要更新锁。
- `pending` 只允许出现在过渡期：文件必须存在且属于纳入范围。每完成一批，就把对应条目从 `pending` 移入 `pairs`。
- `planned` 为每个源文件登记最终英文路径。过渡期英文文档可以链接尚未生成的 `planned` 目标，避免跨文档链接误报；`--final` 模式下这些目标必须已存在。
- `--final` 模式下 `pending` 必须为空；最终批次合并前以此作为验收条件。
- `ROADMAP.md` 与根 README 对不在清单内。

#### 6.4.2 结构校验

对每一对文档比较：

- 标题层级序列一致（h1/h2/h3 数量与顺序）。
- 表格数量与每张表的数据行数一致。
- 围栏代码块数量、语言标记顺序一致，且对应代码块行数一致。
- 文档顶部语言切换行存在，且双向链接正确。

`docs/README.md` 与 `docs/spike/README.md` 是导航对：参与哈希与链接校验，跳过结构与令牌校验；
分批期间英文索引只列已翻译文档，最终批次补齐全部条目。

#### 6.4.3 技术令牌校验

从每篇文档提取并比较多重集合：

- 行内代码片段（反引号内容）。
- 外部 URL。
- 形如 `x.y.z` 的版本号、端口号与纯数字计数。
- 代码块语言标记。

翻译不得改变这些令牌；代码注释里的自然语言不在比较范围内。URL 比较前去掉行尾 ASCII 标点，
并在中文标点或反引号处截断。中文源中若存在含中文的行内代码
（多为占位符，如 `日志/<应用名>.log`），该文档对跳过行内代码比较，由人工复核覆盖。为避免与
列表编号、小计数误报，纯数字只比较 3 位及以上整数。相对链接目标必然随语言改写，不参与令牌
比较，由 §6.4.4 校验。

#### 6.4.4 链接校验

- 中英文文档中的所有相对链接必须指向存在的文件。
- 英文文档中的文档间链接必须落在 `docs/en/`；以下目标除外：`docker/README.en.md`、
  `scripts/README.en.md`、根 `README.md`、`ROADMAP.md`、`LICENSE`。
- 语言切换行是唯一允许英文文档链接中文文档的位置，检查器按行内容识别并豁免。
- 英文文档引用 `ROADMAP.md` 时不带锚点（存量中文锚点存在断链），在正文以章节号引用并标注 “(Chinese)”。
- 带锚点的链接，锚点必须存在于目标英文文档的标题中；`ROADMAP.md` 的锚点不校验。

#### 6.4.5 人工语义复核

机器检查发现不了漏译、错译和语气偏差。每批文档翻译完成后：

- 由未参与该批翻译的评审者逐节对照中文原文复核英文版。
- 复核重点是结论、限制条件、例外、数字与命令。
- 通过后由复核者确认更新锁文件中的中文与英文哈希。
- 评审者由未参与该批翻译的独立 AI 代理担任；项目维护者按 PR 抽查，重点看结论、限制条件与例外。

#### 6.4.6 工具与 CI

- 新增 `scripts/check-docs-i18n.sh` 作为唯一入口，内部调用 `python3` 完成解析与比较。
- 新增 `.github/workflows/docs-i18n.yml`。`pull_request` 触发**不设路径过滤**：该检查是
  `master` 的必过状态检查，路径过滤会让无关 PR 的检查停在 “Expected” 而永远无法合并。
  `push` 可只在文档路径命中时运行。
- 检查为纯静态，目标一分钟内完成，不需要启动任何服务；无关 PR 上同样能快速通过。
- 本地可执行同一脚本；脚本同时提供 `--report` 模式，只报告不失败，便于增量清理。
- 将 `docs-i18n` 设为 `master` 的必过状态检查。配置顺序：先让工作流在 `master` 上成功运行
  至少一次，再在分支保护中登记该检查名，避免检查上下文不存在导致所有 PR 被阻塞。
  该分支保护变更是仓库对外可见配置，实施前需再次征得确认。

### 6.5 分批实施与验收

先做试点批次，验证格式、术语和检查器，再按阅读路径推进。

| 批次 | 内容 | 目的 |
|---|---|---|
| P（试点） | `docs/README`、`docs/en/README`、01、05 | 固化索引结构、语言行、术语表与检查器 |
| B1 入门 | 02、03、04 | 核心认知路径 |
| B2 开发 | 06、07、09、10、12–19 | 开发与集成 |
| B3 运维与能力 | 08、11、20–28 | 部署、可观测性、TLS、AI、CLI |
| B4 辅助 | `docs/spike/**`、`docker/README.en.md`、`scripts/README.en.md` | 历史证据与脚本索引 |

每批流程：

1. 翻译 → 本地机器检查通过。
2. 独立复核 → 修正。
3. 更新锁文件（`pairs` / `pending`）、英文索引与根 README 链接。
4. 单独 PR；CI 通过后合并。

分批期间，`docs/en/i18n-lock.json` 的 `pending` 列出尚未翻译的中文文档，检查器允许它们存在；
每完成一批就把对应条目从 `pending` 移入 `pairs`。最终批次合并前以 `--final` 模式确认
`pending` 为空。

验收标准：

- 清单覆盖范围内全部文档，无缺项；最终批次后 `pending` 为空。
- `scripts/check-docs-i18n.sh` 全量通过。
- `docs/en/` 下无死链、无指向中文文档的文档间链接。
- 抽查任意 3 篇，人工对照无漏译、无内容增删。
- 从英文 `README.md` 出发，可仅用英文读完所有纳入范围的文档。
- 中文 README 路径与现有中文文档链接不受影响。

### 6.6 术语表

新增 `docs/en/GLOSSARY.md`，登记固定译法，例如：

| 中文 | English |
|---|---|
| 微服务底座 | microservice foundation |
| 零信任 | zero trust |
| 最小权限 | least privilege |
| 二级缓存 | two-level cache |
| 可观测性 | observability |
| 数据权限 | data scope |
| 运维控制台 | operations console |
| 知识图谱 | knowledge graph |
| 工作负载身份 | workload identity |
| 熔断降级 | circuit breaking and degradation |

术语表本身只维护一份，不翻译。

## 7. 对现有中文文档的改动

- 28 篇正文 + `docs/README.md` + `docs/spike/README.md` + 9 篇 spike 报告：标题下增加一行语言切换链接。
- `docs/README.md`：顶部语言行增加英文索引链接；删除“详细文档目前以中文维护”的过时说明。
- `docker/README.md`、`scripts/README.md`：标题下增加语言切换链接。
- `docs/spike/README.md` 与英文索引：补上缺失的 `log-search-tls-spike-report.md` 条目
  （中文索引目前漏列，该报告未被任何索引引用）。
- 根 `README.zh-CN.md`：更新过时说明；链接不变。
- 根 `README.md`：文档链接改指英文版；移除已不成立的 “(Chinese)” 标注（`ROADMAP` 除外）。
- 除上述导航性改动外，不改中文正文内容。

## 8. 留给实现者的决定

- 检查器用 Python 单文件还是 bash 包装 Python；遵循仓库脚本风格即可。
- 代码块内注释的逐行翻译在个别块（如 ASCII 目录树）中如何排版，以可读性优先、行数一致为准。
- 英文 slug 如与既有外部链接冲突，可在实现时微调，但必须同步锁文件与所有引用。
- CI 工作流的并发与路径过滤细节。

## 9. 风险与对策

| 风险 | 对策 |
|---|---|
| 英文版滞后 | 锁文件 + CI 强制；中文改动未同步即失败 |
| 翻译引入事实偏差 | 技术令牌校验 + 独立语义复核 + 锁文件签署 |
| 工作量被低估 | 试点先行；按批 PR；每批可独立验收 |
| 英文沦为第二事实源 | 明确中文为唯一事实源；英文只镜像 |
| 检查器误报导致被绕过 | `--report` 模式先跑增量；规则保持确定性，不做语义判断 |

## 10. 成功度量

- 英文入口到全部纳入范围文档的阅读闭环成立。
- 全部文档对通过锁文件与结构/令牌/链接检查。
- 任意一次中文文档 PR 若未同步英文，CI 明确失败并指出文件对。

## 11. 已确定的关键决定

1. `docs-i18n` 设为 `master` 必过状态检查；`pull_request` 不设路径过滤，保证检查始终有结果。
2. 语义复核由未参与翻译的独立 AI 代理执行，项目维护者按 PR 抽查。
