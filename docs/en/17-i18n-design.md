# 17 Internationalization Design

> Language: [English](./17-i18n-design.md) · [中文](../zh/17-国际化设计.md)

## 1. Overview

iBoot supports full multilingual internationalization (i18n), including Simplified Chinese (zh-CN)
and English (en-US). The system uses a frontend/backend separation approach:

- **Frontend**: vue-i18n v9+ for multilingual management
- **Backend**: Spring MessageSource for message internationalization

## 2. Frontend Internationalization Architecture

### 2.1 vue-i18n Configuration

The frontend uses vue-i18n v9+ with the Composition API.

**Configuration file**: `iboot-portal/src/locales/index.ts`

**Core configuration:**
- `legacy: false` - disable the legacy API and use the Composition API
- `locale` - read the user's language preference from localStorage, defaulting to `zh-CN`
- `fallbackLocale` - fallback language set to `zh-CN`
- `messages` - modular language packs

### 2.2 Language Pack Directory Structure

```
iboot-portal/src/locales/
├── zh-CN/                        # Simplified Chinese
│   ├── common.json               # Common vocabulary (confirm, cancel, save and more)
│   ├── login.json                # Login page translations
│   ├── register.json             # Registration page translations
│   ├── dashboard.json            # Dashboard translations
│   ├── home.json                 # Home page translations
│   ├── system/                   # System management module
│   │   ├── user.json
│   │   ├── role.json
│   │   ├── menu.json
│   │   ├── dict.json
│   │   └── config.json
│   ├── organization/             # Organization module
│   │   ├── dept.json
│   │   ├── post.json
│   │   └── org-chart.json
│   ├── security/                 # Security management module
│   │   ├── login-log.json
│   │   ├── operate-log.json
│   │   └── audit-log.json
│   ├── monitor/                  # Monitoring module
│   │   ├── online-user.json
│   │   ├── server.json
│   │   ├── redis.json
│   │   ├── sql.json
│   │   └── job.json
│   ├── message/                  # Message management module
│   │   ├── message-center.json
│   │   └── notice.json
│   ├── file/                     # File management module
│   │   └── file-manage.json
│   └── analysis/                 # Analysis and reporting module
│       ├── report.json
│       └── usage.json
├── en-US/                        # English
│   └── (same structure as zh-CN)
└── index.ts                      # i18n configuration entry
```

### 2.3 Language Pack Loading

1. **Initial load**: all modules of the default language are loaded at startup
2. **Lazy loading**: route-level modules can be loaded on demand (optional optimization)
3. **Caching**: loaded language packs are cached in memory to avoid repeated requests

### 2.4 Using Translations in Components

```typescript
<script setup lang="ts">
import { useI18n } from 'vue-i18n'

const { t } = useI18n()

// Basic usage
const title = t('login.title')

// Parameterized translation
const welcome = t('common.welcome', { username: 'John' })

// Plural forms
const items = t('common.item_count', { count: 5 })
</script>

<template>
  <!-- Use in the template -->
  <div>{{ t('login.title') }}</div>

  <!-- Attribute binding -->
  <el-input :placeholder="t('login.username_placeholder')" />

  <!-- Directive-style call -->
  <el-button @click="handleClick">{{ t('common.submit') }}</el-button>
</template>
```

### 2.5 Locale Picker Component

The system provides a `LocalePicker` component for switching languages:

```vue
<template>
  <el-dropdown @command="handleLocaleChange">
    <span class="locale-trigger">
      <el-icon><Switch /></el-icon>
      {{ currentLabel }}
    </span>
    <template #dropdown>
      <el-dropdown-menu>
        <el-dropdown-item
          v-for="item in locales"
          :key="item.value"
          :command="item.value"
        >
          {{ item.label }}
        </el-dropdown-item>
      </el-dropdown-menu>
    </template>
  </el-dropdown>
</template>

<script setup lang="ts">
import { useI18n } from 'vue-i18n'
import { useLocale } from '@/composables/useLocale'

const { t } = useI18n()
const { currentLocale, changeLocale } = useLocale()

const locales = computed(() => [
  { label: t('common.locale.zh-CN'), value: 'zh-CN' },
  { label: t('common.locale.en-US'), value: 'en-US' },
])

const handleLocaleChange = (locale: string) => {
  changeLocale(locale)
}
</script>
```

### 2.6 Element Plus Integration

The system automatically synchronizes the Element Plus locale:

- DatePicker: weekday and month names translated automatically
- Table: "no data" and pagination text translated automatically
- Pagination: pagination text translated automatically
- MessageBox: confirm/cancel button text translated automatically

## 3. Backend Internationalization Architecture

### 3.1 MessageSource Configuration

The backend uses Spring's `ResourceBundleMessageSource` for message internationalization.

**Configuration class**: `com.iboot.system.infrastructure.config.I18nConfig`

```java
@Configuration
public class I18nConfig {

    @Bean
    public MessageSource messageSource() {
        ResourceBundleMessageSource source = new ResourceBundleMessageSource();
        source.setBasenames(
            "i18n/messages",           // Common messages
            "i18n/exception/exceptions", // Exception messages
            "i18n/business/business"    // Business messages
        );
        source.setDefaultEncoding("UTF-8");
        source.setCacheSeconds(3600);
        return source;
    }

    @Bean
    public LocaleResolver localeResolver() {
        AcceptHeaderLocaleResolver resolver = new AcceptHeaderLocaleResolver();
        resolver.setDefaultLocale(Locale.SIMPLIFIED_CHINESE);
        return resolver;
    }
}
```

### 3.2 Resource Bundle Structure

```
iboot-system/src/main/resources/i18n/
├── messages.properties            # Default messages (Chinese)
├── messages_zh_CN.properties      # Chinese messages
├── messages_en_US.properties      # English messages
├── exception/
│   ├── exceptions.properties      # Default exception messages
│   ├── exceptions_zh_CN.properties
│   └── exceptions_en_US.properties
└── business/
    ├── business.properties        # Default business messages
    ├── business_zh_CN.properties
    └── business_en_US.properties
```

### 3.3 Message Key Naming Conventions

```
# Common messages
user.login.success = 登录成功
user.login.failed = 登录失败
user.not_found = 用户不存在

# Exception messages
exception.business = 业务异常
exception.unauthorized = 未授权访问

# Business messages
order.insufficient_stock = 库存不足
order.payment_failed = 支付失败
```

### 3.4 I18nUtil Utility

Provides convenient message retrieval:

```java
public final class I18nUtil {

    private static MessageSource messageSource;

    public I18nUtil(MessageSource messageSource) {
        I18nUtil.messageSource = messageSource;
    }

    /**
     * Get a message in the current request locale
     */
    public static String getMessage(String code, Object... args) {
        Locale locale = LocaleContextHolder.getLocale();
        return getMessage(code, locale, args);
    }

    /**
     * Get a message in the specified locale; fall back to the message code when it does not exist
     */
    public static String getMessage(String code, Locale locale, Object... args) {
        try {
            return messageSource.getMessage(code, args, code, locale);
        } catch (Exception e) {
            return code;
        }
    }
}
```

### 3.5 How LocaleResolver Works

1. **Request arrives**: the Spring Security filter chain handles the request
2. **Resolve the locale**: `LocaleResolver` resolves the locale from the `Accept-Language` header
3. **Set the context**: the resolved Locale is stored in `LocaleContextHolder`
4. **Message lookup**: business code calls `I18nUtil.getMessage()` for the appropriate language
5. **Default fallback**: Simplified Chinese (zh-CN) is used when no locale is specified

## 4. Language Switching Flow

### 4.1 Frontend/Backend Interaction

```
┌─────────────┐     ┌─────────────┐     ┌─────────────┐
│  Frontend UI│     │ Backend API │     │ Persistence │
└──────┬──────┘     └──────┬──────┘     └──────┬──────┘
       │                   │                   │
       │ 1. User selects a language │          │
       ├──────────────────►│                   │
       │                   │                   │
       │                   │ 2. Set the Cookie │
       │                   ├──────────────────►│
       │                   │                   │
       │ 3. Return success │                   │
       │◄──────────────────┤                   │
       │                   │                   │
       │ 4. Update localStorage               │
       ├──────────────────────────────────────►│
       │                   │                   │
       │ 5. Update the vue-i18n locale        │
       │ 6. Update the Element Plus locale    │
       │ 7. Re-render the page                │
       ▼                   ▼                   ▼
```

### 4.2 API Endpoints

**Switch language**:
```http
POST /api/i18n/locale?locale=en-US
```

**Response example**:
```json
{
  "code": 200,
  "message": "Language changed successfully",
  "data": {
    "locale": "en-US"
  }
}
```

**Get the current language**:
```http
GET /api/i18n/locale
```

**Response example**:
```json
{
  "code": 200,
  "message": "操作成功",
  "data": "zh-CN"
}
```

### 4.3 Persistence

| Storage | Purpose | Expiration |
|---------|------|---------|
| localStorage | Frontend stores the user's language preference | Permanent |
| Cookie | Language preference written by the frontend; the backend currently resolves from `Accept-Language` (`AcceptHeaderLocaleResolver`) and does not read the cookie | 1 year |
| document.documentElement.lang | Current page language state | Session |

## 5. Message-Code Response Format

### 5.1 Result Internationalization

The backend `Result` class supports message-code responses:

```java
// Success response (internationalized by message code)
public static <T> Result<T> successWithCode(String code, T data) {
    return new Result<>(200, I18nUtil.getMessage(code), data);
}

// Failure response (internationalized by message code)
public static Result<Void> errorWithCode(String code) {
    return new Result<>(500, I18nUtil.getMessage(code));
}
```

### 5.2 Global Exception Handling

`GlobalExceptionHandler` handles exception message internationalization automatically:

```java
@ExceptionHandler(BusinessException.class)
public Result<Void> handleBusinessException(BusinessException e) {
    return Result.error(e.getCode(), e.getMessage());
}
```

`BusinessException` carries only `code` and `message`, with no `getMessageCode()`; to internationalize
an exception message, build it with `I18nUtil.getMessage(...)` before throwing, or call
`Result.errorWithCode(...)` explicitly.

## 6. Best Practices

### 6.1 Translation Key Naming

- Use a `module.function.key` hierarchy
- Use lowercase letters and underscores in key names
- Avoid Chinese characters or special characters in key names

**Good examples**:
```
login.title
login.username_placeholder
system.user.add_success
```

**Bad examples**:
```
登录标题
userAddSuccess
temp1
```

### 6.2 Parameterized Translation

Use placeholders instead of string concatenation:

```json
// Recommended
{
  "welcome": "Welcome, {0}!",
  "item_count": "{total} items"
}
```

```typescript
// Usage
t('welcome', username)
t('item_count', { total: 100 })
```

### 6.3 Avoid Hard Coding

**Recommended**:
```vue
<el-button>{{ t('common.submit') }}</el-button>
```

**Not recommended**:
```vue
<el-button>提交</el-button>
```

### 6.4 Dynamic Language Switching

When the current language must be read dynamically (such as time formatting):

```typescript
const formatTime = (timeString: string) => {
  const locale = document.documentElement.lang || 'zh-CN'
  return new Date(timeString).toLocaleDateString(locale, {
    month: 'short',
    day: 'numeric',
    hour: '2-digit',
    minute: '2-digit'
  })
}
```

## 7. Troubleshooting

### Q: What steps are needed to add a new language?

1. Create a new language directory under `iboot-portal/src/locales/` (such as `ja-JP/`)
2. Copy the existing language pack structure
3. Translate all JSON file contents
4. Register the language in `index.ts`
5. Add the corresponding `.properties` files on the backend
6. Test language switching

### Q: How can translation completeness be ensured?

- Use a script to compare key counts across language packs
- Add a translation-completeness check to CI/CD
- Review untranslated keys regularly (cases that fall back to the message code itself)

### Q: Some text does not update after switching languages?

Check the following:
1. Whether `t()` is used instead of hard-coded text
2. Whether the component reactively listens for locale changes
3. Whether the Element Plus locale is synchronized
4. Whether dynamically rendered content uses the correct language pack
