# governance-console Specification

## Purpose

提供门户内的微服务治理控制台入口，使运维人员可以从统一导航访问 Nacos 注册/配置中心与 Sentinel 治理控制台，并在开发与生产环境采用与鉴权状态匹配的访问方式。

## Requirements

### Requirement: 微服务治理菜单入口

门户 SHALL 提供顶级“微服务治理”导航，包含“Nacos 控制台”和“Sentinel 控制台”两个入口；入口可见性与访问 MUST 受权限控制。

#### Scenario: 有权限用户进入控制台

- **WHEN** 用户拥有 `governance:nacos` 或 `governance:sentinel` 权限并打开门户
- **THEN** 导航中显示“微服务治理”及其下有权限的控制台入口
- **AND** 点击入口可直接打开对应页面

#### Scenario: 无权限用户不可见也不可访问

- **WHEN** 用户没有对应控制台权限
- **THEN** 菜单中不显示该入口
- **AND** 直接访问其路由不会渲染控制台页面

### Requirement: 生产环境跳转模式

门户 MUST 对所有环境使用链接式控制台入口：页面只展示说明、访问地址与凭据提示，MUST NOT 内嵌控制台。开发调试期 MAY 展示明文凭据，生产环境 MUST 只展示账号与凭据来源；门户 MUST NOT 自动提交控制台凭据或保存控制台登录态。

#### Scenario: 开发调试期链接入口

- **WHEN** 本地开发环境打开 Nacos 或 Sentinel 入口
- **THEN** 页面展示入口卡、访问地址和明文凭据提示
- **AND** 用户在新标签页中登录控制台

#### Scenario: 生产环境 Nacos 只跳转

- **WHEN** 非本地环境打开 Nacos 入口
- **THEN** 页面展示入口卡、账号与凭据来源
- **AND** 页面不展示明文密码
- **AND** 门户不渲染 iframe、不代填凭据

#### Scenario: 生产环境 Sentinel 只跳转

- **WHEN** 非本地环境打开 Sentinel 入口
- **THEN** 页面展示入口卡、账号与凭据来源
- **AND** 页面不展示明文密码
- **AND** 门户不渲染 iframe、不代填凭据

#### Scenario: 门户不保存控制台凭据

- **WHEN** 用户通过门户打开控制台
- **THEN** 控制台登录只能由用户在控制台自己的页面完成
- **AND** 门户不保存控制台会话、不代填凭据

### Requirement: 控制台地址可配置

门户 SHALL 从系统配置读取 Nacos 与 Sentinel 的访问地址；配置缺失或读取失败时 MUST 使用开发默认地址并保持页面可用。

#### Scenario: 配置覆盖默认地址

- **WHEN** 管理员修改 `sys.nacos.console.url` 或 `sys.sentinel.dashboard.url`
- **THEN** 对应页面使用新的地址打开控制台
- **AND** 不需要重新构建前端

#### Scenario: 配置缺失回退默认值

- **WHEN** 地址配置不存在或读取失败
- **THEN** 页面使用开发默认地址
- **AND** 页面不因配置读取失败而白屏

### Requirement: 控制台鉴权边界

本地开发环境 MAY 按既有编排关闭 Nacos 控制台登录；非本地环境 MUST 保持控制台鉴权开启，门户 MUST NOT 通过关闭鉴权来换取入口可用性。

#### Scenario: 开发环境关闭 Nacos 控制台鉴权

- **WHEN** 本地开发编排启动 Nacos
- **THEN** Nacos 控制台按既有配置运行
- **AND** Nacos 客户端与管理端鉴权仍按既有配置运行

#### Scenario: 生产环境保持鉴权

- **WHEN** 以非本地环境部署 Nacos 或 Sentinel
- **THEN** 控制台登录保持开启，账号密码由环境变量或密钥管理注入
- **AND** 门户只提供链接入口，不内嵌控制台

### Requirement: 控制台不可用不影响门户

控制台停机或不可达时，门户 MUST 保持可用；入口页 MUST NOT 因控制台不可达而白屏、持续转圈或阻止跳转。控制台恢复后用户可通过新标签页直接访问。

#### Scenario: 控制台停机

- **WHEN** Nacos 或 Sentinel 控制台停止运行
- **THEN** 门户其他页面正常可用
- **AND** 对应入口页仍展示地址与打开按钮

#### Scenario: 控制台恢复

- **WHEN** 控制台恢复运行
- **THEN** 用户在新标签页打开入口即可访问
- **AND** 不需要重启门户或刷新入口配置
