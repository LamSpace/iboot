# 18 Internationalization Development Guide

> Language: [English](./18-i18n-development-guide.md) · [中文](../zh/18-国际化开发指南.md)

## 1. Overview

This guide describes i18n development in iBoot: adding translations, using translation functions and
best practices.

## 2. Adding Translation Keys

### 2.1 Translation File Naming

The frontend language packs use a modular JSON structure:

```
iboot-portal/src/locales/
├── zh-CN/                    # Simplified Chinese
│   ├── common.json           # Common vocabulary
│   ├── login.json            # Login module
│   ├── system/               # System management module
│   │   └── user.json
│   └── ...
└── en-US/                    # English
    └── (same structure)
```

### 2.2 Key Naming

Use a `.`-separated hierarchy:

```
module.function.key
```

**Example**:
```
login.title                  # Login page title
login.username_placeholder   # Username input placeholder
system.user.add_success      # System user module - add success message
message.notice.popup.title   # Message announcements - dialog title
```

### 2.3 Steps to Add a Translation

**Step 1**: Decide where the translation key belongs

Choose the JSON file by feature module:

| Module | File path |
|------|---------|
| Common vocabulary | `common.json` |
| Login/registration | `login.json`, `register.json` |
| System management | `system/user.json`, `system/role.json` and more |
| Messages and notifications | `message/message-center.json`, `message/notice.json` |
| Monitoring | `monitor/online-user.json`, `monitor/server.json` and more |

**Step 2**: Add the key to the Chinese language pack

Edit `iboot-portal/src/locales/zh-CN/xxx.json`:

```json
{
  "login": {
    "title": "用户登录",
    "username_placeholder": "请输入用户名",
    "password_placeholder": "请输入密码",
    "remember_me": "记住我",
    "forgot_password": "忘记密码？"
  }
}
```

**Step 3**: Add the corresponding translation to the English language pack

Edit `iboot-portal/src/locales/en-US/xxx.json`:

```json
{
  "login": {
    "title": "User Login",
    "username_placeholder": "Enter username",
    "password_placeholder": "Enter password",
    "remember_me": "Remember me",
    "forgot_password": "Forgot password?"
  }
}
```

**Step 4**: Use the translation in a component

```vue
<template>
  <h2>{{ t('login.title') }}</h2>
  <el-input :placeholder="t('login.username_placeholder')" />
</template>

<script setup lang="ts">
import { useI18n } from 'vue-i18n'

const { t } = useI18n()
</script>
```

### 2.4 Translation Checklist

Before adding a translation, confirm:

- [ ] The key follows the `module.function.key` convention
- [ ] The key is added to both `zh-CN` and `en-US` files
- [ ] The Chinese and English translations are semantically accurate
- [ ] No Chinese text is hard-coded
- [ ] Parameterized translations use placeholders such as `{0}` and `{name}`

## 3. Using Translations in Frontend Components

### 3.1 Basic Usage

```typescript
<script setup lang="ts">
import { useI18n } from 'vue-i18n'

const { t } = useI18n()

// Use in script
const title = t('login.title')
</script>

<template>
  <!-- Text content -->
  <div>{{ t('login.title') }}</div>

  <!-- Attribute binding -->
  <el-input :placeholder="t('login.username_placeholder')" />

  <!-- Button text -->
  <el-button type="primary">
    {{ t('common.submit') }}
  </el-button>
</template>
```

### 3.2 Parameterized Translation

```json
// common.json
{
  "welcome": "欢迎，{0}！",
  "item_count": "共 {total} 项",
  "delete_confirm": "确定要删除 {name} 吗？"
}
```

```typescript
// Single parameter
t('welcome', '张三')
// Output: 欢迎，张三！

// Named parameter
t('item_count', { total: 100 })
// Output: 共 100 项

// Multiple parameters
t('delete_confirm', { name: '该用户' })
// Output: 确定要删除该用户吗？
```

### 3.3 Using in Computed Properties

```typescript
const currentLabel = computed(() => {
  return locales.value.find(l => l.value === currentLocale.value)?.label
    || t('common.locale.zh-CN')
})
```

### 3.4 Using in Functions

```typescript
const handleDelete = () => {
  ElMessage.warning(t('common.messages.not_permitted'))
}

const handleSubmit = async () => {
  try {
    await api.submit()
    ElMessage.success(t('common.operation.success'))
  } catch (error) {
    ElMessage.error(t('common.operation.failed'))
  }
}
```

### 3.5 Locale Handling in Time Formatting

```typescript
const formatTime = (timeString: string) => {
  if (!timeString) return ''

  const date = new Date(timeString)
  const now = new Date()
  const diff = now.getTime() - date.getTime()

  // Use t() for relative-time text in the current language
  if (diff < 60 * 1000) {
    return t('message.messageCenter.notification.time.just_now')
  }

  if (diff < 60 * 60 * 1000) {
    const minutes = Math.floor(diff / (60 * 1000))
    return t('message.messageCenter.notification.time.minutes_ago')
      .replace('{0}', String(minutes))
  }

  // Use the dynamic locale for date formatting
  const locale = document.documentElement.lang || 'zh-CN'
  return date.toLocaleDateString(locale, {
    month: 'short',
    day: 'numeric',
    hour: '2-digit',
    minute: '2-digit'
  })
}
```

### 3.6 Integration with Element Plus Components

```vue
<template>
  <!-- Table -->
  <el-table
    :data="tableData"
    :empty-text="t('common.table.no_data')"
  >
    <el-table-column :label="t('system.user.name')" prop="name" />
  </el-table>

  <!-- Pagination -->
  <el-pagination
    :total="total"
    :page-sizes="[10, 20, 50]"
    :pagination-text="t('common.pagination.total')"
  />

  <!-- DatePicker -->
  <el-date-picker
    :placeholder="t('common.select_date')"
    v-model="selectedDate"
  />

  <!-- MessageBox -->
  <el-button @click="handleDelete">
    {{ t('common.delete') }}
  </el-button>
</template>

<script setup lang="ts">
const handleDelete = () => {
  ElMessageBox.confirm(
    t('common.confirm_delete'),
    t('common.warning'),
    {
      confirmButtonText: t('common.confirm'),
      cancelButtonText: t('common.cancel')
    }
  )
}
</script>
```

## 4. Using Translations on the Backend

### 4.1 Using the I18nUtil Utility

```java
// I18nUtil is a static utility class in iboot-kernel; no injection is needed

// Get a basic message
String message = I18nUtil.getMessage("user.login.success");
// Output (Chinese): 登录成功
// Output (English): Login successful

// Get a message with parameters
String welcome = I18nUtil.getMessage("user.welcome", "张三");
// Output (Chinese): 欢迎，张三！
// Output (English): Welcome, Zhang San!
```

### 4.2 Using in a Service

```java
@Service
public class UserService {

    @Autowired
    private I18nUtil i18nUtil;

    public UserDTO login(String username, String password) {
        User user = userRepository.findByUsername(username);
        if (user == null) {
            throw new BusinessException("user.not_found");
        }
        if (!passwordEncoder.matches(password, user.getPassword())) {
            throw new BusinessException("user.password_error");
        }

        // Return a success response with a message code
        return Result.successWithCode("user.login.success", convertToDTO(user));
    }
}
```

### 4.3 Using in a Controller

```java
@RestController
@RequestMapping("/api/user")
public class UserController {

    @PostMapping
    public Result<UserDTO> create(@RequestBody UserCreateRequest request) {
        UserDTO user = userService.create(request);
        // Return a success response with a message code
        return Result.successWithCode("user.create.success", user);
    }

    @DeleteMapping("/{id}")
    public Result<Void> delete(@PathVariable Long id) {
        userService.delete(id);
        return Result.successWithCode("user.delete.success", null);
    }
}
```

### 4.4 Using in Exception Handling

```java
@Service
public class OrderService {

    public void createOrder(OrderCreateRequest request) {
        if (request.getQuantity() > stockService.getStock(request.getProductId())) {
            // Throw a business exception with a message code
            throw new BusinessException("order.insufficient_stock");
        }
    }
}
```

### 4.5 Automatic Global Exception Handling

`GlobalExceptionHandler` handles exception internationalization automatically:

```java
@ExceptionHandler(BusinessException.class)
public Result<Void> handleBusinessException(BusinessException e) {
    return Result.error(e.getCode(), e.getMessage());
}
```

`BusinessException` has no `getMessageCode()`; to internationalize an exception message, build it with
`I18nUtil.getMessage(...)` before throwing, or call `Result.errorWithCode(...)` explicitly.

## 5. Backend Message Resource Bundles

### 5.1 Message File Format

**Common messages** (`i18n/messages.properties`):
```properties
# User related
user.login.success = 登录成功
user.login.failed = 登录失败
user.not_found = 用户不存在
user.password_error = 密码错误
user.create.success = 用户创建成功
user.delete.success = 用户删除成功

# Common operations
operation.success = 操作成功
operation.failed = 操作失败
```

**English translations** (`i18n/messages_en_US.properties`):
```properties
# User related
user.login.success = Login successful
user.login.failed = Login failed
user.not_found = User not found
user.password_error = Password error
user.create.success = User created successfully
user.delete.success = User deleted successfully

# Common operations
operation.success = Operation successful
operation.failed = Operation failed
```

**Exception messages** (`i18n/exception/exceptions.properties`):
```properties
exception.business = 业务异常
exception.unauthorized = 未授权访问
exception.forbidden = 禁止访问
exception.not_found = 资源不存在
exception.internal_error = 服务器内部错误
```

**Business messages** (`i18n/business/business.properties`):
```properties
# Order related
order.insufficient_stock = 库存不足
order.payment_failed = 支付失败
order.expired = 订单已过期

# Stock related
stock.not_enough = 库存不足
stock.update_failed = 库存更新失败
```

### 5.2 Messages with Parameters

Use placeholders such as `{0}`, `{1}` and `{2}`:

```properties
user.welcome = 欢迎，{0}！
order.total = 订单总金额：{0} 元
file.size_limit = 文件大小不能超过 {0}MB
```

```java
// Single parameter
I18nUtil.getMessage("user.welcome", "张三");

// Multiple parameters
I18nUtil.getMessage("file.size_limit", "10");
```

## 6. Code Examples

### 6.1 Complete Login Page Example

```vue
<template>
  <div class="login-container">
    <h2>{{ t('login.title') }}</h2>

    <el-form :model="form" :rules="rules" ref="formRef">
      <el-form-item prop="username">
        <el-input
          v-model="form.username"
          :placeholder="t('login.username_placeholder')"
          prefix-icon="User"
        />
      </el-form-item>

      <el-form-item prop="password">
        <el-input
          v-model="form.password"
          type="password"
          :placeholder="t('login.password_placeholder')"
          prefix-icon="Lock"
          show-password
          @keyup.enter="handleLogin"
        />
      </el-form-item>

      <el-form-item>
        <el-checkbox v-model="form.remember">
          {{ t('login.remember_me') }}
        </el-checkbox>
      </el-form-item>

      <el-form-item>
        <el-button
          type="primary"
          :loading="loading"
          @click="handleLogin"
          style="width: 100%"
        >
          {{ t('login.submit') }}
        </el-button>
      </el-form-item>

      <div class="links">
        <router-link to="/forgot-password">
          {{ t('login.forgot_password') }}
        </router-link>
      </div>
    </el-form>
  </div>
</template>

<script setup lang="ts">
import { ref, reactive } from 'vue'
import { useI18n } from 'vue-i18n'
import { useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { useUserStore } from '@/stores/user'

const { t } = useI18n()
const router = useRouter()
const userStore = useUserStore()

const formRef = ref()
const loading = ref(false)

const form = reactive({
  username: '',
  password: '',
  remember: false
})

const rules = {
  username: [
    { required: true, message: t('login.rules.username_required'), trigger: 'blur' }
  ],
  password: [
    { required: true, message: t('login.rules.password_required'), trigger: 'blur' }
  ]
}

const handleLogin = async () => {
  await formRef.value.validate(async (valid: boolean) => {
    if (!valid) return

    loading.value = true
    try {
      await userStore.login({
        username: form.username,
        password: form.password
      })
      ElMessage.success(t('login.messages.login_success'))
      router.push('/')
    } catch (error) {
      ElMessage.error(t('login.messages.login_failed'))
    } finally {
      loading.value = false
    }
  })
}
</script>
```

### 6.2 Slider Captcha Example

```vue
<template>
  <div class="slider-captcha">
    <div class="slider-container">
      <div class="slider-mask" :style="{ width: sliderWidth + 'px' }"></div>
      <div class="slider-button" @mousedown="handleMousedown">
        <el-icon><Right /></el-icon>
      </div>
      <span class="slider-text">{{ tipText }}</span>
    </div>
  </div>
</template>

<script setup lang="ts">
import { computed, ref } from 'vue'
import { useI18n } from 'vue-i18n'
import { Right } from '@element-plus/icons-vue'

const { t } = useI18n()

const sliderWidth = ref(0)
const isSuccess = ref(false)
const isError = ref(false)

const tipText = computed(() => {
  if (isSuccess.value) return t('login.captcha.tip_success')
  if (isError.value) return t('login.captcha.tip_error')
  return t('login.captcha.tip_default')
})
</script>
```

```json
// zh-CN/login.json
{
  "captcha": {
    "tip_default": "请拖动滑块到指定位置",
    "tip_success": "验证成功",
    "tip_error": "验证失败，请重试"
  }
}

// en-US/login.json
{
  "captcha": {
    "tip_default": "Drag the slider to complete verification",
    "tip_success": "Verification successful",
    "tip_error": "Verification failed, please try again"
  }
}
```

## 7. Checklist

Before committing code, check the following:

### 7.1 Frontend Checks

- [ ] All user-visible text uses the `t()` function
- [ ] No Chinese is hard-coded in templates
- [ ] No Chinese is hard-coded in scripts (ElMessage and similar)
- [ ] Placeholders, buttons, labels and prompts are internationalized
- [ ] Both Chinese and English language packs have the corresponding translation
- [ ] Translation key names follow the convention

### 7.2 Backend Checks

- [ ] Result responses use message codes instead of hard-coded text
- [ ] Exception messages use message codes
- [ ] Business messages are added to the resource bundle files
- [ ] Both Chinese and English resource files have the corresponding translation

### 7.3 Common Misses

| Location | Easily missed text |
|------|---------------|
| Table column headers | `:label="t('system.user.name')"` |
| Form validation rules | `message: t('login.rules.required')` |
| ElMessage | `ElMessage.success(t('common.success'))` |
| ElMessageBox | `title: t('common.confirm')` |
| Pagination | Element Plus translates automatically |
| DatePicker | Element Plus translates automatically |
| Time formatting | Use `document.documentElement.lang` |

## 8. Debugging Tips

### 8.1 Checking Missing Translations

If a translation key does not exist, vue-i18n falls back to displaying the key itself:

```typescript
// If 'common.nonexistent' does not exist
t('common.nonexistent')
// Output: common.nonexistent
```

Check in the browser console:

```javascript
// Check the current language
console.log(document.documentElement.lang)

// Check the loaded language packs
console.log(window.$i18n?.messages)
```

### 8.2 Forcing a Language Refresh

To test language switching during development:

```typescript
// Switch to English
document.documentElement.lang = 'en-US'
localStorage.setItem('locale', 'en-US')
location.reload()
```
