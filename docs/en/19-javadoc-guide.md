# JavaDoc Standard

> Language: [English](./19-javadoc-guide.md) · [中文](../zh/19-JavaDoc 规范.md)

This document is the comment standard for iBoot backend Java code. `CLAUDE.md` keeps only a summary of
the hard rules; for the detailed guidance, good/bad examples and review checklist, this document is authoritative.

> The Java examples below keep their Chinese comment text on purpose: this standard governs Chinese
> Javadoc, so the examples show the language as it is actually written. The rules themselves are
> translated.

## 1. Goal

Let a reader answer three questions accurately without reading the implementation:

1. What responsibility does this type/method/field have in the system?
2. What preconditions must the caller satisfy? What side effects occur?
3. How does failure manifest?

Comments describe the **contract**, not the line-by-line implementation. Do not use comments to
replace clear naming and code structure.

## 2. Scope

- Applies to new or modified Java code in all backend Java modules (`iboot-kernel`, `iboot-system`, `iboot-ai`, `iboot-file`, `iboot-auth`, `iboot-notify`, `iboot-job`, `iboot-workflow`, `iboot-monitor`, `iboot-gateway`, `iboot-ops` and others).
- Bulk rewrites of existing code are separate tasks and are not done casually during daily changes.
- Comment language: explanatory text is in Chinese; tag names such as `@param`, `@return` and `@throws` stay in English.
- Keep one space between Chinese and English words or digits, for example "根据用户 ID 查询" and "返回 10 条记录".
- Use Chinese punctuation; code inside `{@code ...}` stays unchanged.

## 3. Class-Level Comments

Every `class`, `interface`, `enum`, `record` and `@interface` must have class-level Javadoc.

### 3.1 Template

```java
/**
 * 一句话摘要，以句号结尾。
 *
 * <p>职责与边界：这个类负责什么、不负责什么。
 *
 * <p>关键约束：事务边界、线程安全、缓存、异步、幂等性、权限要求等。
 *
 * @author iBoot Team
 * @since 1.0.0
 * @see RelatedType
 */
```

### 3.2 Requirements

- The first sentence is a standalone summary that can appear in the Javadoc index, ending with a period.
- Leave one blank line after the summary, then separate paragraphs with `<p>`. Do not use bare blank lines for paragraphs.
- At minimum describe: **responsibility**, **position in the layers**, and **key collaborators**.
- State constraints such as transactions, thread safety, caching, async, permissions and idempotency when present.
- `@author` is always `iBoot Team`; `@since` is always `1.0.0`.
- Add `@see` only for a real relationship; do not pile up links.

### 3.3 Example

```java
/**
 * 用户应用服务。
 *
 * <p>负责用户聚合根的用例编排：创建、查询、更新、状态切换、密码修改与重置，
 * 以及用户与角色、岗位、部门的关联维护。本类不直接访问数据库，
 * 持久化操作统一通过 {@link UserRepository} 完成。
 *
 * <p>所有写操作在 {@link org.springframework.transaction.annotation.Transactional}
 * 事务中执行；用户密码在写入前由 {@link PasswordEncoder} 加密。
 *
 * @author iBoot Team
 * @since 1.0.0
 * @see UserRepository
 * @see com.iboot.system.interfaces.controller.UserController
 */
```

Counterexample:

```java
/**
 * 用户应用服务
 *
 * @author iBoot
 */
```

Problems: no responsibility boundary, collaborators or transaction constraints; `@author` does not
match the project convention.

## 4. Method-Level Comments

All hand-written `public` / `protected` methods (including interface methods) must have Javadoc.

### 4.1 Template

```java
/**
 * 一句话摘要，以句号结尾。
 *
 * <p>行为细节、前置条件、副作用；复杂逻辑再分段说明。
 *
 * @param name 语义与约束，而不是复述参数名
 * @return 返回值语义，包括 null、空集合、分页边界的含义
 * @throws XxxException 抛出条件
 */
```

### 4.2 Requirements

- The first sentence is a standalone summary of "what it does"; do not start with "This method is used to...".
- `<p>` paragraphs describe preconditions, side effects, transactions, caching, auditing, async behavior and similar.
- `@param` must give semantics and constraints (value range, whether `null` is allowed, units, defaults); tautology is forbidden.
- `@return` must describe the return value semantics; for collections, state whether they may be empty; when a lookup finds nothing, state whether it returns `null` or throws.
- `@throws` covers only exceptions the caller must handle, with their trigger conditions; do not list every possible runtime exception.
- When overriding a superclass/interface method with identical behavior, `{@inheritDoc}` is acceptable, but new semantics must still be added.
- Simple getters/setters, `equals`, `hashCode` and `toString` must not have Javadoc.
- Simple constructors must not have Javadoc; constructors with validation, side effects or non-default semantics (such as setting a default status code or registering a static reference) should describe their behavior.

### 4.3 Example

```java
/**
 * 创建新用户。
 *
 * <p>依次校验用户名、邮箱、手机号的唯一性；若存在同名逻辑删除记录，先清理再创建。
 * 密码在持久化前使用 {@link PasswordEncoder} 加密。任一唯一性校验失败时事务回滚。
 *
 * @param user 待创建的用户，用户名与密码不能为 {@code null}
 * @return 已持久化的用户，包含数据库生成的主键
 * @throws BusinessException 用户名、邮箱或手机号已存在时抛出
 */
```

Counterexample:

```java
/**
 * 创建新用户
 *
 * @param user 用户实体
 * @return 创建后的用户实体
 */
```

Problems: no mention of uniqueness checks, logical-delete cleanup, password encryption or exception
conditions; the parameter description adds no information.

## 5. Field-Level Comments

The following fields must have Javadoc:

- All DTO fields (`request`, `response`, `export`).
- All enum constants.
- Non-obvious private fields: state flags, caches, timeouts, retries, concurrency control, values with non-obvious units and similar.
- Fields in configuration classes that correspond to configuration items.

Simple, self-explanatory private fields may have a one-line comment; do not write Javadoc for local
variables.

### 5.1 Example

```java
/**
 * 用户 ID，数据库主键。
 */
private Long id;

/**
 * 状态：0-停用，1-启用。
 */
private Integer status;

/**
 * 令牌有效期，单位秒。
 */
private long expireSeconds;
```

DTO fields keep their OpenAPI annotations as well:

```java
/**
 * 用户名，登录时使用，长度 3～20 个字符。
 */
@Schema(description = "用户名")
@NotBlank(message = "用户名不能为空")
@Size(min = 3, max = 20, message = "用户名长度必须在 3 到 20 个字符之间")
private String username;
```

Javadoc serves IDE and source readers, while `@Schema` serves OpenAPI documentation consumers; keep
both and ensure they do not contradict each other.

## 6. Generated Member Exclusions

The following generated members **must not have Javadoc**:

- `getXxx` / `setXxx`
- `equals` / `hashCode` / `toString` / `canEqual`
- Constructors (hand-written or generated)
- Builder methods generated by `@Builder`

Recognition: the member is preceded by `@SuppressWarnings("all")`. Do not modify these members during
bulk rewrites, and do not insert comments above them.

Field comments are inherited and shown through the IDE and generated methods, so they do not need to
be repeated.

## 7. Depth Budget

Do not write a document as long as the JDK's `java.util.concurrent.locks.Lock` on every class. Control
the length by type:

| Type | Class comment | Method comment | Field comment |
|------|--------|----------|----------|
| Core domain, security, concurrency, application services | 8~20 lines | 3~10 lines | 1~3 lines |
| Controllers, Mappers, Repositories | 4~10 lines | 2~5 lines | 1~2 lines |
| DTOs, POs, Config, Enums | 2~6 lines | No comments on generated members | 1~3 lines |

Test: does the comment provide information beyond the name and type? If deleting the comment loses no
semantics, do not write it.

## 8. Tags and HTML

| Form | Purpose |
|------|------|
| `{@code text}` | Types, keywords, literals, `null`, short code snippets |
| `{@link Type}` | Related types, methods, fields |
| `{@linkplain Type 文本}` | Links that need custom display text |
| `<p>` | Paragraph separation |
| `<ul>` / `<li>` | Lists |
| `<pre>{@code ...}</pre>` | Multi-line examples |
| `@param` | Parameter semantics and constraints |
| `@return` | Return value semantics |
| `@throws` | Exception trigger conditions |
| `@see` | Related types or methods |
| `@since` | Introduction version, always `1.0.0` |
| `@author` | Always `iBoot Team` |
| `@deprecated` | Must also give the replacement |

Notes:

- `<` and `>` in Javadoc must be escaped as `&lt;` and `&gt;`, or placed inside `{@code ...}`.
- Do not use `<br>` for paragraphs; use `<p>`.
- For generic parameters, use `@param <T> 类型参数的语义`.
- Do not write `@version`, change history, personal names or dates.

## 9. Common Counterexamples

```java
// 反例 1：同义反复
/** 获取用户名 */
public String getUsername() { ... }

// 反例 2：只重复类型
/** 用户 ID */
private Long id;   // 可以接受，但补充“数据库主键”更好

// 反例 3：注释与代码不一致
/** 返回 null 表示用户不存在 */
public User getUserById(Long id) {
    return userRepository.findById(id).orElseThrow(...);
}

// 反例 4：未转义泛型
/** 返回 List<String> */
public List<String> list() { ... }   // 应写作 {@code List<String>}

// 反例 5：给生成成员写注释
/** 获取 ID */
@SuppressWarnings("all")
public Long getId() { ... }
```

## 10. Verification and Review

Run before committing:

```bash
mvn -q -DskipTests compile
mvn javadoc:javadoc
```

Review checklist:

- [ ] Every type has class-level Javadoc, and the first sentence can be read independently.
- [ ] Every hand-written public/protected method has method-level Javadoc.
- [ ] `@param` / `@return` / `@throws` describe semantics and constraints, not a restatement of parameter names.
- [ ] DTO fields, enum constants and non-obvious private fields have field comments.
- [ ] Generated members have not been commented or modified.
- [ ] No unescaped `<` / `>`; no `@return` on `void` methods.
- [ ] `git diff` contains only comment-line changes.
