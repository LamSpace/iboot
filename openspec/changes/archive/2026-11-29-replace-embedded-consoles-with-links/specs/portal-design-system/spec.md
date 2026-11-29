# Spec Delta

## MODIFIED Requirements

### Requirement: Consistent page archetypes and feedback states

List, form, dashboard, authentication, and console-entry pages SHALL share defined page archetypes, and every data-driven page SHALL expose loading, empty, error, and confirmation feedback states.

#### Scenario: Empty list

- **WHEN** a data-driven page receives an empty result set
- **THEN** it displays the shared empty state rather than an unexplained blank region

#### Scenario: Embedded monitor failure

- **WHEN** a console-entry page cannot load its configured address or credential mode
- **THEN** it displays the documented fallback entry inside the shared page wrapper
- **AND** it does not render an iframe or a blank region

## REMOVED Requirements

### Requirement: Embedded monitor boundary

**Reason**: 门户不再内嵌第三方监控页面，iframe 主题边界不再适用。

**Migration**: 使用 `console-access` 的控制台入口页；入口页沿用门户暗色包装，第三方控制台在新标签页中按自身主题渲染。

## ADDED Requirements

### Requirement: Console entry page

Console entry pages SHALL use the shared page wrapper and present the console name, purpose, address, credential hint, and a primary new-tab action; they MUST NOT render third-party content inside an iframe.

#### Scenario: Console entry in dark mode

- **WHEN** a console entry page is opened in dark mode
- **THEN** its wrapper and cards use the dark palette
- **AND** no third-party iframe content is rendered by the portal

#### Scenario: Narrow viewport

- **WHEN** a console entry page is rendered at 768px width
- **THEN** the address and credential rows wrap without horizontal page overflow
- **AND** the primary action remains visible
