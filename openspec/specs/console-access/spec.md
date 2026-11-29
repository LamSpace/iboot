# console-access Specification

## Purpose

定义门户中所有第三方控制台的统一入口行为：以新标签页跳转代替 iframe，按环境展示登录凭据，并在受 mTLS 保护时通过门户同源代理访问。

## Requirements

### Requirement: 控制台入口使用新标签页跳转

门户 SHALL 为每个控制台提供入口页，展示名称、用途说明、访问地址和“在新标签页打开”操作；门户 MUST NOT 通过 iframe 或等价的内嵌方式渲染第三方控制台。

#### Scenario: 打开控制台入口

- **WHEN** 用户进入任一控制台菜单
- **THEN** 页面展示该控制台的入口卡和在新标签页打开的按钮
- **AND** 页面不包含用于加载第三方控制台的 iframe

#### Scenario: 新标签页打开

- **WHEN** 用户点击“在新标签页打开”
- **THEN** 浏览器在新标签页打开配置的地址
- **AND** 门户不代填或自动提交控制台凭据，控制台登录态由控制台自身管理

### Requirement: 控制台链接区分直连与门户代理

门户 SHALL 区分浏览器可直连的控制台与受 mTLS 或服务间授权保护的控制台；后者 MUST 使用门户同源代理路径打开，MUST NOT 让浏览器直连后端端口。

#### Scenario: 浏览器可直连的控制台

- **WHEN** 控制台地址是浏览器可达的绝对地址
- **THEN** 入口页直接在新标签页打开该地址

#### Scenario: 受 mTLS 保护的控制台

- **WHEN** 控制台由需要客户端证书的业务服务提供
- **THEN** 入口页打开门户同源代理路径
- **AND** 由门户的 Vite 或 Nginx 代理出示客户端证书
- **AND** 入口页不给出直连后端端口的链接

### Requirement: 凭据展示模式

门户 SHALL 支持 full 与 hint 两种凭据展示模式：full 用于开发调试，展示账号和密码并给出明显提示；hint 用于生产，只展示账号和密码来源，不返回明文密码。

#### Scenario: 开发模式展示密码

- **WHEN** 凭据展示模式为 full
- **THEN** 入口页展示控制台账号和密码
- **AND** 页面明确提示该密码仅用于本地调试，生产环境应切换为 hint

#### Scenario: 生产模式只展示来源

- **WHEN** 凭据展示模式为 hint
- **THEN** 入口页展示账号和密码来源（例如环境变量名）
- **AND** 响应与页面均不包含明文密码

#### Scenario: 无需登录的控制台

- **WHEN** 控制台本身不需要登录
- **THEN** 入口页显示“无需登录”而不是空白凭据区域

### Requirement: 凭据读取受控制台权限约束

门户 SHALL 仅向拥有对应控制台权限的用户返回凭据；未授权用户 MUST 收到拒绝响应，且响应不得包含账号或密码。

#### Scenario: 有权限读取凭据

- **WHEN** 用户拥有该控制台对应的权限并打开入口页
- **THEN** 凭据接口返回该控制台的展示数据

#### Scenario: 无权限读取凭据

- **WHEN** 用户没有该控制台权限却调用凭据接口
- **THEN** 服务返回无权限
- **AND** 响应不包含账号或密码

### Requirement: 控制台地址与展示模式可配置

门户 SHALL 从系统配置读取每个控制台的地址、链接模式和凭据展示模式；同名环境变量 MUST 优先于数据库配置；配置缺失或读取失败时 MUST 回退到开发默认值并保持入口页可用。

#### Scenario: 环境变量覆盖地址

- **WHEN** 部署方设置了对应控制台的 `SYS_*` 环境变量
- **THEN** 入口页使用环境变量中的地址或模式
- **AND** 不需要重新构建前端

#### Scenario: 配置缺失回退

- **WHEN** 某控制台的地址或模式配置不存在或读取失败
- **THEN** 入口页使用开发默认值
- **AND** 页面不白屏

### Requirement: 统一覆盖所有原 iframe 控制台

门户 SHALL 让所有原 iframe 控制台菜单使用统一入口页；迁移完成后 MUST NOT 残留加载第三方页面的 iframe、刷新 iframe 的控件或“在新窗口中打开”的重复按钮。

#### Scenario: 菜单遍历

- **WHEN** 用户依次打开 Nacos、Sentinel、Kibana、Grafana、Prometheus、Alertmanager、Thanos、Tempo、Druid、Swagger、SBA 页面
- **THEN** 每个页面都展示统一的入口卡
- **AND** 页面中没有 iframe 或重复的打开与刷新工具栏按钮
