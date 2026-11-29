# Spec Delta

## MODIFIED Requirements

### Requirement: Console entry page

Console entry pages SHALL use the shared page wrapper and present the console name, purpose, address, credential hint, and a primary new-tab action; they MUST NOT render third-party content inside an iframe. When a console spans multiple backend modules, the entry page SHALL provide a module selector and the primary action MUST open the selected module's address; a console marked instance-scoped SHALL show an instance-range notice.

#### Scenario: Console entry in dark mode

- **WHEN** a console entry page is opened in dark mode
- **THEN** its wrapper and cards use the dark palette
- **AND** no third-party iframe content is rendered by the portal

#### Scenario: Narrow viewport

- **WHEN** a console entry page is rendered at 768px width
- **THEN** the address and credential rows wrap without horizontal page overflow
- **AND** the primary action remains visible

#### Scenario: Module selection

- **WHEN** a console entry page lists multiple backend modules
- **THEN** the page shows a module selector
- **AND** the primary action opens the selected module's address
- **AND** an instance-scoped console shows the instance-range notice
