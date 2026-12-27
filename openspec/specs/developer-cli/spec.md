# developer-cli Specification

## Purpose

为开发者与本地自动化提供一个非浏览器的命令行调用面：复用现有 OAuth2 身份、RBAC 数据权限与审计，在终端完成登录、查询与排障，不引入新的权限模型或旁路接口。

## Requirements

### Requirement: CLI 使用标准授权码登录

CLI SHALL 通过系统浏览器完成 OAuth2 授权码 + PKCE 登录；CLI MUST NOT 接收或保存用户密码，令牌 MUST 以仅当前用户可读的权限保存。

#### Scenario: 浏览器登录

- **WHEN** 用户执行 `iboot login`
- **THEN** CLI 打开系统浏览器并完成授权码 + PKCE 流程
- **AND** 密码只在认证服务的登录页输入

#### Scenario: 凭据落盘权限

- **WHEN** 登录成功
- **THEN** 访问令牌与身份令牌写入凭据文件
- **AND** 服务端返回刷新令牌时一并写入，当前公共客户端不会返回刷新令牌
- **AND** 文件权限为 0600，日志与终端输出不含令牌原文

### Requirement: 令牌到期与撤销有确定行为

CLI SHALL 依赖服务端共享会话的滑动续期；会话有效期内 MUST NOT 因 JWT `exp` 接近到期而主动重新登录。仅当服务端确实返回刷新令牌时，CLI 才单飞续期一次；否则 401 表示会话已失效，MUST 以认证失效退出码结束并提示重新登录。

#### Scenario: 会话有效期内持续成功

- **WHEN** 用户持续操作超过 JWT 的 `exp`
- **THEN** 请求继续成功
- **AND** CLI 不提示重新登录

#### Scenario: 无刷新令牌时会话失效

- **WHEN** 请求返回 401 且凭据中没有刷新令牌
- **THEN** CLI 以认证失效退出码结束
- **AND** 提示用户重新登录

#### Scenario: 有刷新令牌时单飞续期

- **WHEN** 请求返回 401 且凭据中存在刷新令牌
- **THEN** CLI 只续期一次并重放请求
- **AND** 新的刷新令牌被持久化

#### Scenario: 并发刷新

- **WHEN** 多个 CLI 进程同时持有同一刷新令牌
- **THEN** 刷新在文件锁内完成
- **AND** 不会因 refresh token 轮换互相作废

### Requirement: CLI 提供只读查询命令

CLI SHALL 提供按资源分组的只读查询命令，至少覆盖用户、角色、部门、字典、参数、任务、备份、登录/操作日志与在线会话；默认输出人类可读表格。

#### Scenario: 查询用户

- **WHEN** 用户执行 `iboot user list`
- **THEN** 输出用户列表表格
- **AND** 数据与门户同页一致

#### Scenario: 受限数据范围

- **WHEN** 数据范围被限制为“本人”的用户执行同一查询
- **THEN** 输出只包含该用户可见的数据

### Requirement: JSON 输出是解包后的业务数据

CLI SHALL 在 `--json` 时输出解包后的业务 `data`；无论后端返回 CloudEvents 信封还是直接 DTO，输出结构 MUST 一致。

#### Scenario: CloudEvents 服务

- **WHEN** 查询返回 CloudEvents 信封
- **THEN** `--json` 输出内部的 `Result.data`
- **AND** 不输出信封字段

#### Scenario: 直接 DTO 服务

- **WHEN** 查询 `iboot-ai` 等直接返回 DTO 的服务
- **THEN** `--json` 原样输出 DTO

### Requirement: 逃生口不绕过写保护

CLI SHALL 提供 `iboot api` 调用任意已存在接口；非幂等方法 MUST 要求 `--yes`，`--dry-run` MUST 只打印请求而不发送。

#### Scenario: 只读逃生口

- **WHEN** 执行 `iboot api GET /api/user/list`
- **THEN** 请求被发送并按默认规则解包输出

#### Scenario: 写操作缺少确认

- **WHEN** 执行 `iboot api DELETE /api/user/1` 且未提供 `--yes`
- **THEN** CLI 拒绝发送请求
- **AND** 以缺少确认的退出码结束

#### Scenario: 演练模式

- **WHEN** 执行写操作并带上 `--dry-run`
- **THEN** CLI 打印方法、路径与请求体
- **AND** 不产生任何写请求，操作日志无新增

### Requirement: 权限判定只在服务端进行

CLI MUST NOT 在本地复刻功能权限或数据权限；越权请求 MUST 原样得到服务端的 403，并以越权退出码结束。

#### Scenario: 无功能权限

- **WHEN** 用户没有 `user:list` 权限却执行 `iboot user list`
- **THEN** 服务端返回 403
- **AND** CLI 以越权退出码结束，不重试

### Requirement: CLI 会话参与在线名单且不驱逐门户会话

CLI 授权码登录 SHALL 写入 `cli` 类型的在线映射并出现在在线名单，同时不得驱逐门户会话。

- CLI 授权码登录 MUST 写入 `online_token:<userId>:cli` 与包含 `clientType=cli` 的共享会话，MUST NOT 驱逐 `web` 会话。
- CLI 会话 MUST 出现在在线列表，客户端类型为 `cli`，并 MUST 可被管理员按会话强制下线。
- CLI 登出 MUST 只清理自身会话及 `cli` 在线映射，MUST NOT 影响门户或其他类型会话。
- PAT 语义不变：PAT MUST NOT 写入在线映射或出现在在线列表。

#### Scenario: 门户会话保持

- **WHEN** 用户在门户已登录的情况下执行 `iboot login`
- **THEN** 门户的现有会话不被删除
- **AND** 门户下一次请求不因 CLI 登录而重新登录

#### Scenario: 在线列表显示 CLI 会话

- **WHEN** 管理员打开在线用户页面
- **THEN** 列表包含该用户的 CLI 会话且客户端类型为 `cli`
- **AND** 管理员强退该 CLI 会话后门户会话仍可用

#### Scenario: CLI 登出不影响门户

- **WHEN** 用户在 CLI 执行登出
- **THEN** CLI 会话与 `online_token:<userId>:cli` 被删除
- **AND** 门户会话与 `online_token:<userId>:web` 保持有效

### Requirement: 多上下文隔离

CLI SHALL 支持命名 context（至少包含 base URL 与 issuer），凭据 MUST 按 context 隔离；切换 context 不得复用其他环境的令牌。

#### Scenario: 切换环境

- **WHEN** 用户执行 `iboot config use dev`
- **THEN** 后续请求使用 dev 的 base URL 与凭据
- **AND** 其他 context 的凭据不受影响

### Requirement: 错误以可区分的退出码表达

CLI SHALL 用退出码区分成功、用法错误、认证失效、越权、网络/5xx、业务错误与缺少确认；错误信息 MUST 不包含令牌或凭据内容。

#### Scenario: 网络失败

- **WHEN** 网关不可达
- **THEN** CLI 以网络错误退出码结束
- **AND** 输出可读的连接失败原因

#### Scenario: 业务错误

- **WHEN** 服务返回业务码非 200
- **THEN** CLI 以业务错误退出码结束
- **AND** 输出业务消息

### Requirement: CLI 提供受控运维写命令

CLI SHALL 提供任务立即执行、备份触发与在线会话强制下线命令；这些命令默认拒绝执行，必须带 `--yes`，`--dry-run` MUST 只打印请求而不发送。

#### Scenario: 立即执行任务

- **WHEN** 用户执行 `iboot job run <id> --yes`
- **THEN** CLI 调用任务立即执行接口并输出成功结果
- **AND** 执行记录可通过 `iboot job logs --job-id <id>` 查看

#### Scenario: 触发备份

- **WHEN** 用户执行 `iboot backup trigger --yes`
- **THEN** CLI 调用手动备份接口并输出备份记录 ID 与状态

#### Scenario: 强制下线在线会话

- **WHEN** 用户执行 `iboot online kick <tokenId> --yes`
- **THEN** CLI 调用在线会话强制下线接口
- **AND** 该 tokenId 来自 `iboot online list` 的输出

#### Scenario: 写操作缺少确认

- **WHEN** 用户执行任一运维写命令但未提供 `--yes`
- **THEN** CLI 拒绝发送请求
- **AND** 以缺少确认的退出码结束

#### Scenario: 演练模式

- **WHEN** 用户执行运维写命令并带上 `--dry-run`
- **THEN** CLI 打印方法、路径与请求体
- **AND** 不产生写请求，操作日志无新增

#### Scenario: 无写权限

- **WHEN** 用户缺少对应权限却执行运维写命令
- **THEN** 服务端返回 403
- **AND** CLI 以越权退出码结束，不重试

### Requirement: 备份触发可等待终态

CLI SHALL 支持 `backup trigger --wait`：触发后轮询备份记录，直到状态为 `SUCCESS` 或 `FAILED`；等待 MUST 通过轮询实现，不得用单个长请求挂起。

#### Scenario: 备份成功

- **WHEN** 用户执行 `iboot backup trigger --wait --yes` 且备份完成
- **THEN** CLI 输出最终状态 `SUCCESS` 与备份记录 ID
- **AND** 退出码为成功

#### Scenario: 备份失败

- **WHEN** 等待的备份记录进入 `FAILED`
- **THEN** CLI 输出最终状态 `FAILED` 与可读错误信息
- **AND** 使用可区分的业务错误退出码

#### Scenario: 等待超时

- **WHEN** 备份在配置的等待时限内未进入终态
- **THEN** CLI 停止轮询并提示当前状态
- **AND** 不删除或修改该备份记录

### Requirement: 任务执行日志可按任务过滤

CLI SHALL 支持 `job logs --job-id <id>`，把任务 ID 作为查询条件传给日志接口，只返回该任务的执行记录。

#### Scenario: 按任务过滤

- **WHEN** 用户执行 `iboot job logs --job-id <id>`
- **THEN** 输出只包含该任务的执行日志
- **AND** 结果字段与门户任务日志页一致

### Requirement: CLI 可管理 context

CLI SHALL 支持新增与删除命名 context；新增时至少保存 base URL 与 issuer，删除当前 context 时 MUST 拒绝并提示先切换。

#### Scenario: 新增 context

- **WHEN** 用户执行 `iboot config add prod --base-url https://iboot.example.com`
- **THEN** 新 context 写入配置文件
- **AND** 可通过 `iboot config use prod` 切换

#### Scenario: 删除非当前 context

- **WHEN** 用户执行 `iboot config remove <name>` 且该 context 不是当前 context
- **THEN** 该 context 被移除
- **AND** 其他 context 与凭据不受影响

#### Scenario: 拒绝删除当前 context

- **WHEN** 用户尝试删除当前 context
- **THEN** CLI 拒绝操作
- **AND** 提示先切换到其他 context

### Requirement: CLI 可管理个人访问令牌

CLI SHALL 提供 `iboot token create|list|revoke`，使用交互式登录会话管理当前用户自己的 PAT。签发 MUST 支持名称、有效期与可重复的 `--scope` 参数，明文 MUST 只在签发时输出一次；撤销 MUST 按令牌 ID 操作；使用 PAT 调用管理命令 MUST 被服务端拒绝。签发与撤销属于写操作，MUST 遵守 `--yes` 与 `--dry-run`。

#### Scenario: 签发令牌

- **WHEN** 用户执行 `iboot token create ci --expires-days 30 --yes`
- **THEN** CLI 输出令牌明文、ID 与过期时间
- **AND** 后续 `iboot token list` 不再显示明文

#### Scenario: 指定权限范围

- **WHEN** 用户执行 `iboot token create ci --scope job:run --scope backup:record:create --yes`
- **THEN** 创建响应包含这两个 scope
- **AND** 服务端拒绝用户不具备的权限码

#### Scenario: 列出令牌

- **WHEN** 用户执行 `iboot token list --json`
- **THEN** 输出当前用户的令牌元数据（ID、名称、状态、scope、过期时间、最近使用时间）
- **AND** 不包含任何令牌明文

#### Scenario: 撤销令牌

- **WHEN** 用户执行 `iboot token revoke <id> --yes`
- **THEN** 服务端撤销该令牌
- **AND** 使用该令牌的请求随后以认证失效退出码结束

#### Scenario: 演练模式

- **WHEN** 用户执行 `iboot token revoke <id> --dry-run`
- **THEN** CLI 打印方法与路径
- **AND** 不发送写请求

#### Scenario: 缺少确认

- **WHEN** 用户执行签发或撤销但未提供 `--yes`
- **THEN** CLI 拒绝发送请求
- **AND** 以缺少确认的退出码结束

#### Scenario: PAT 不能管理 PAT

- **WHEN** 使用 PAT 作为凭据执行 `iboot token create`
- **THEN** 服务端返回 403
- **AND** CLI 以越权退出码结束

### Requirement: CI 可从标准输入注入令牌

CLI SHALL 支持从标准输入读取访问令牌（`--token-stdin`），其优先级高于 `IBOOT_TOKEN` 与本地凭据。读取后 MUST NOT 回显令牌、写入日志或持久化到凭据文件。

#### Scenario: 标准输入注入

- **WHEN** 用户执行 `iboot user list --token-stdin < token.txt`
- **THEN** CLI 使用标准输入中的令牌发起请求
- **AND** 不读取本地凭据

#### Scenario: 不回显令牌

- **WHEN** 通过标准输入使用令牌执行命令
- **THEN** 终端输出不包含令牌原文
- **AND** 凭据文件保持不变

#### Scenario: 优先级

- **WHEN** 同时设置 `IBOOT_TOKEN` 与 `--token-stdin`
- **THEN** CLI 使用标准输入中的令牌

### Requirement: CLI 列表可自动翻页

分页列表命令 SHALL 支持 `--all`：忽略 `--page`，按固定页大小拉取全部页并合并为一个结果；`--json` 输出 MUST 保持 `total` 与数据数组的结构。总记录数超过 10,000 时 MUST 拒绝并提示缩小筛选范围；未指定 `--all` 时 MUST 保持既有分页行为。

#### Scenario: 拉取全部页

- **WHEN** 用户执行 `iboot user list --all --json`
- **THEN** CLI 合并所有页的数据
- **AND** 输出的 `total` 与完整记录数一致

#### Scenario: 安全上限

- **WHEN** 符合筛选条件的记录数超过 10,000
- **THEN** CLI 拒绝执行并提示增加筛选条件
- **AND** 不输出不完整的结果冒充全部数据

#### Scenario: 保持 JSON 结构

- **WHEN** 用户使用 `--all --json`
- **THEN** 输出仍包含 `total` 与 `data` 数组
- **AND** 与单页输出结构一致

#### Scenario: 默认行为不变

- **WHEN** 用户未指定 `--all`
- **THEN** CLI 只请求 `--page` 指定的一页
- **AND** `--page` 与 `--size` 的语义保持不变

### Requirement: CLI 可等待任务执行结果

`iboot job run <id> --wait` SHALL 在触发前记录该任务最新执行日志，触发后轮询直到出现新的终态日志。成功 MUST 输出该日志并以成功退出码结束；失败 MUST 输出异常信息并以业务错误退出码结束；超时 MUST 停止轮询并提示当前状态。轮询 MUST 使用短请求，不得用单次长请求挂起；`--interval` 与 `--timeout` MUST 可配置。

#### Scenario: 等待执行成功

- **WHEN** 用户执行 `iboot job run 12 --wait --yes`
- **THEN** CLI 触发任务并等待本次执行日志
- **AND** 执行成功时输出日志并以 0 退出

#### Scenario: 等待执行失败

- **WHEN** 本次执行日志的状态为失败
- **THEN** CLI 输出异常信息
- **AND** 以业务错误退出码结束

#### Scenario: 等待超时

- **WHEN** 在配置的时限内没有出现新的终态日志
- **THEN** CLI 停止轮询并提示当前状态
- **AND** 不修改任务或日志

#### Scenario: 只匹配本次触发

- **WHEN** 该任务此前已有失败日志
- **THEN** `--wait` MUST NOT 把旧日志当作本次执行结果
- **AND** 只接受触发后新产生的日志

### Requirement: CLI 输出操作日志认证方式

`iboot log operate` SHALL 输出服务端返回的认证方式字段（`SESSION` / `PAT`），不得丢弃或改写该值。

#### Scenario: JSON 输出包含认证方式

- **WHEN** 用户执行 `iboot log operate --json`
- **THEN** 每条记录包含认证方式
- **AND** 取值与服务端一致

#### Scenario: 表格输出可见

- **WHEN** 用户执行 `iboot log operate`
- **THEN** 表格包含认证方式列
- **AND** 不因缺少该字段而失败

### Requirement: CLI 默认通过 HTTPS 访问公开入口

CLI 的默认 context 与所有登录、发现、令牌与业务请求 SHALL 使用 HTTPS 公开入口。

- 默认 context 的 base URL 与 issuer MUST 为 HTTPS 地址。
- 新增 context 时，非 loopback 的 `http://` base URL MUST 被拒绝，并给出可操作的错误提示。
- CLI MUST 能通过显式配置的信任库信任本地 CA；未提供信任库时 MUST 以可读错误结束，不得静默降级为明文。
- 宿主机开发与 Docker 部署使用不同的公开来源时，MUST 通过不同 context 隔离，凭据不得跨 context 复用。

#### Scenario: 默认 context 使用 HTTPS

- **WHEN** 用户首次执行 `iboot login`
- **THEN** 登录与令牌交换都访问 HTTPS 公开入口

#### Scenario: 拒绝明文 base URL

- **WHEN** 用户新增 context 时把 base URL 设为非 loopback 的 `http://` 地址
- **THEN** CLI 拒绝该 context 并提示改用 HTTPS
- **AND** 不发起任何请求

#### Scenario: 本地 CA 信任

- **WHEN** 用户通过 CLI 配置或环境变量指定本地 PKCS12 信任库
- **THEN** CLI 能完成 HTTPS 登录与查询
- **AND** 未指定信任库时以证书校验失败结束，而不是改用明文

#### Scenario: 两套公开来源隔离

- **WHEN** 用户分别创建宿主机开发与 Docker 部署两个 context
- **THEN** 两个 context 的 base URL 与 issuer 分别指向各自的 HTTPS 来源
- **AND** 在一个 context 登录不会复用另一个 context 的凭据
