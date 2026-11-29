# 20 Multi-Channel Notification Guide

> Language: [English](./20-notification-guide.md) · [中文](../zh/20-多渠道通知操作指南.md)

> Related capability: messages and notifications; reliable approval → notification delivery is in
> [23 Microservice Foundation Guide §14](./23-microservice-foundation-guide.md).
> Applies to: iBoot 1.0.0 release.
> This guide is for developers, testers and operators: channel configuration, usage, acceptance and
> troubleshooting.
>
> **Service ownership (phase 2)**: notification capabilities moved to the independent `iboot-notify`
> service (8084), which exposes `/api/notification/**` and `/api/message/**` through the gateway.
> Migration and rollback steps are in §11.7 of `docs/zh/23`.

---

## 1. Capability Overview

Four notification channels are supported:

| Channel | Implementation | Default state | Description |
|---|---|---|---|
| In-app | `sys_message` + `sys_message_receiver` + SSE | Enabled | Unread messages appear in the top-right bell and open the "My Messages" dialog |
| Email | Spring Mail + QQ/163 SMTP | Enabled (SMTP required) | The recipient comes from `sys_user.email` |
| DingTalk | Group custom robot Webhook + signature | Enabled (Webhook required) | One robot is limited to 20 messages/minute |
| SMS | Alibaba Cloud Dysmsapi | **Disabled** | An individual real-name qualification cannot complete domestic SMS signature filing; code is kept, but registration and sending are off by default |

The first business event is the **approval task**: after an applicant submits leave, the approver is
notified through the in-app, email and DingTalk channels.

Approval submission runs in `iboot-workflow`, notification orchestration in `iboot-notify`, and the two
are connected through RocketMQ:

1. Within the approval transaction, the notification event is written to `biz_notification_outbox`; after commit, a relay delivers it asynchronously to RocketMQ (topic `iboot-notification`, message key is the event ID).
2. The `iboot-notify` push consumer consumes events and registers delivery records. The `/internal/notifications` endpoint remains for one release cycle as a compatibility layer for rolling upgrades of old workflow instances.
3. A disabled template, a missing recipient, or an unavailable notification service or broker **does not** fail the approval submission: events remain in the outbox or broker for retry, failed consumption eventually goes to the dead-letter queue, and manual retry is available on the "Notification Delivery" page. See "Notification triggering decoupled from the business main flow" in `openspec/specs/notification/spec.md`.

Core data:

- `sys_message`: in-app message main table, with `business_type` identifying the business jump type (such as `APPROVAL_TODO`).
- `sys_message_receiver`: user inbox records and read state.
- `sys_notification_delivery`: delivery records split by "event × channel × recipient", including status, attempt count, next retry time and last error.
- `sys_message_template`: notification templates; approval tasks use `APPROVAL_TODO`; placeholders use `${variable}` form, and the renderer replaces only this form; writing `$${variable}` leaves a `$` in the body.
- Delivery retry: scheduled inside the `iboot-notify` process (`NotifyTaskScheduler`), which scans due deliveries every minute and retries; with multiple instances, a Redis key is claimed in a time window so only one instance runs per window. It no longer appears in the admin side's "Scheduled Jobs" list.

---

## 2. Quick Start

### 2.1 Requirements

- JDK 25
- Maven 3.9+
- MySQL 8.4, Redis 8.x
- Frontend Node.js 18+ and `cnpm`
- Optional: Docker (for middleware and Testcontainers tests)

### 2.2 Configure Local Environment Variables

The repository root provides `.env.example`. Copy it to `.env` and fill in real values:

```bash
cp .env.example .env
chmod 600 .env
```

`.env` is already ignored by `.gitignore`; do not commit it.

Spring Boot **does not read `.env` automatically**; load it before startup:

```bash
set -a
source .env
set +a
mvn -pl iboot-system spring-boot:run
```

You can also configure the same environment variables in the IDE Run Configuration.

### 2.3 Main Configuration Items

| Variable | Purpose | Example |
|---|---|---|
| `MAIL_HOST` | SMTP host | `smtp.qq.com` |
| `MAIL_PORT` | SMTP port | `465` |
| `MAIL_USERNAME` | Sender mailbox | `xxx@qq.com` |
| `MAIL_PASSWORD` | Mailbox authorization code, not the login password | `********` |
| `MAIL_FROM` | Sender address | `xxx@qq.com` |
| `MAIL_SSL_ENABLED` | Whether to use SSL | `true` |
| `MAIL_STARTTLS_ENABLED` | Whether to use STARTTLS | `false` |
| `IBOOT_DINGTALK_ENABLED` | Whether DingTalk is enabled | `true` |
| `IBOOT_DINGTALK_WEBHOOK` | DingTalk robot Webhook | `https://oapi.dingtalk.com/robot/send?access_token=...` |
| `IBOOT_DINGTALK_SECRET` | DingTalk signature secret | `SEC...` |
| `IBOOT_SMS_ENABLED` | Whether SMS is enabled | keep `false` |
| `IBOOT_NOTIFICATION_RETRY_MAX` | Maximum attempts | `5` |
| `IBOOT_NOTIFICATION_RETRY_BACKOFF_SECONDS` | Base backoff seconds | `60` |

All secrets are injected only through environment variables and are never written to
`application.yml`, the database or logs.

---

## 3. Email Channel Configuration

### 3.1 QQ Mail

1. Log in to `https://mail.qq.com`.
2. **Settings → Account**.
3. Find **POP3/IMAP/SMTP/Exchange/CardDAV/CalDAV Service**.
4. Enable **IMAP/SMTP Service** and complete phone verification.
5. Generate an **authorization code** and save it to `MAIL_PASSWORD` in `.env`.

SMTP parameters:

```text
MAIL_HOST=smtp.qq.com
MAIL_PORT=465
MAIL_SSL_ENABLED=true
MAIL_STARTTLS_ENABLED=false
```

### 3.2 163 Mail

1. Log in to `https://mail.163.com`.
2. **Settings → POP3/SMTP/IMAP**.
3. Enable **SMTP Service** and complete phone verification.
4. Obtain the **authorization code** (called "client authorization password" in some versions).

SMTP parameters:

```text
MAIL_HOST=smtp.163.com
MAIL_PORT=465
MAIL_SSL_ENABLED=true
MAIL_STARTTLS_ENABLED=false
```

### 3.3 Connectivity Check

```bash
printf '' | openssl s_client -connect smtp.qq.com:465 -servername smtp.qq.com 2>/dev/null | head -3
```

Seeing a line starting with `220 ...` means it is working.

### 3.4 Notes

- Use the authorization code, not the mailbox login password.
- Personal mailboxes have daily sending limits and are suitable only for development and testing.
- Personal mailboxes cannot control SPF/DKIM, so external mail may land in spam; send to yourself first when testing.
- When the recipient email is empty, the in-app message is still created, the email delivery record becomes `SKIPPED`, and no retry occurs.

---

## 4. DingTalk Channel Configuration

1. Create or enter a DingTalk group.
2. **Group Settings → Smart Group Assistant → Add Robot → Custom**.
3. Set the robot name to `iBoot Notification`.
4. Choose **Signature** for security and save the Secret.
5. Copy the Webhook address into `.env`:

```text
IBOOT_DINGTALK_ENABLED=true
IBOOT_DINGTALK_WEBHOOK=https://oapi.dingtalk.com/robot/send?access_token=...
IBOOT_DINGTALK_SECRET=SEC...
```

Limits and notes:

- Each robot is limited to 20 messages per minute; exceeding it triggers a 10-minute rate limit. The system uses Guava rate limiting and enters retry when exceeded.
- The signature timestamp must be within 1 hour of DingTalk server time, so servers must have NTP enabled.
- Message bodies carry an `【iBoot】` prefix by default, compatible with robots that also enable "custom keywords".
- Manage the Webhook and Secret as secrets; do not commit them.

---

## 5. SMS Channel

### 5.1 Current State

The SMS adapter is implemented but disabled by default:

```yaml
iboot:
  notification:
    sms:
      enabled: false
```

When disabled, **no SMS delivery record is created** and no Alibaba Cloud API is called.

Reason: since 2025-06-06, Alibaba Cloud no longer accepts individual real-name accounts applying for
domestic SMS self-use qualification; domestic SMS signatures require an enterprise or sole-proprietor
qualification and carrier real-name filing.

### 5.2 Future Enablement Steps

1. Complete enterprise or sole-proprietor real-name verification.
2. Apply for self-use qualification (or another compliant path available to individuals).
3. Apply for a signature and complete carrier real-name filing (usually 5–10 business days).
4. Apply for a notification SMS template.
5. Create a RAM user with minimal SMS permissions and obtain the AccessKey.
6. Configure `IBOOT_SMS_*` and set `IBOOT_SMS_ENABLED` to `true`.

Switching the SMS channel requires no code changes, only configuration and template data.

### 5.3 What Not to Do

- Do not use third-party SMS APIs advertised as "no filing, no qualification, individual-friendly".
- Do not use the primary account AccessKey.
- Do not write the AccessKey, signature or template Code into the repository.
- Do not fake a successful SMS delivery conclusion.

---

## 6. Using In-App Notifications

### 6.1 Generate an Approval Task

1. Log in to the admin portal.
2. Go to **Approval Center → Submit Leave**.
3. Choose an approver and submit.
4. The approver receives in-app, email and DingTalk notifications; SMS is disabled by default.

### 6.2 Top-Right Bell

The bell is a **preview of the current user's unread inbox**:

- After login, up to 10 unread messages are loaded from the server.
- While online, new messages are inserted in real time through SSE.
- It shows title, content, relative time and priority tag.
- Clicking an approval task message opens the **Approval Center**.
- Clicking other messages opens the **"My Messages" dialog**.
- "View all messages" opens the personal inbox with all/unread/read filters, paging, mark-as-read and delete.

### 6.3 Messages vs. Delivery Records

| Page | Location | Purpose |
|---|---|---|
| My Messages | Bell dialog | Current user's message content, read state and deletion |
| Message Center → Message Management | Message Management menu | Administrators manage global messages and recall |
| Notification Delivery | Message Management menu | Inspect per-channel success/failure, attempt counts, last error and retry |

---

## 7. Notification Delivery Management

### 7.1 Entry

**Message Management → Notification Delivery**, at `/dashboard/delivery`.

### 7.2 List Fields

- Record ID
- Event ID / event type
- Channel: `IN_APP`, `EMAIL`, `DINGTALK`, `SMS`
- Recipient (email/phone masked)
- Message title
- Status
- Attempt count / maximum attempts
- Next retry time
- Last error (sanitized)
- Creation time

### 7.3 Status Values

| Status | Meaning |
|---|---|
| `PENDING` | Registered, waiting to send or retry |
| `SENDING` | Claimed by an executor, being sent |
| `SUCCESS` | Sent successfully |
| `FAILED` | This attempt failed; automatic retries remain |
| `DEAD` | Maximum attempts reached, waiting for manual handling |
| `SKIPPED` | Missing recipient address or channel disabled; no retry |

### 7.4 Filtering

Filter by status, channel, recipient and event type, with paging.

### 7.5 Failed Retries

- Automatic retry: `NotifyTaskScheduler` scans due records with `@Scheduled` (60 seconds by default), uses a Redis time-window lock to avoid duplicate work across instances, and retries with exponential backoff, up to 5 times by default.
- Manual retry: `FAILED` / `DEAD` records can be retried from the list; after confirmation they are redelivered immediately.
- Failure reasons are stored sanitized, for example `access_token=***`.

---

## 8. Acceptance and Troubleshooting

### 8.1 Happy-Path Acceptance

1. Configure a real email for the approver and make the DingTalk robot available.
2. Submit a leave request.
3. On the notification delivery page, confirm the same event produced three records: in-app, email and DingTalk are all `SUCCESS`, with no SMS record.
4. After the approver logs in, the bell shows the unread approval task, and clicking it opens the Approval Center.
5. Check that the mailbox and DingTalk group actually received the messages.

### 8.2 Failure-Path Acceptance

1. Temporarily set `IBOOT_DINGTALK_SECRET` to a wrong value and restart the backend.
2. Submit a leave request; the DingTalk record should be `FAILED` with a sanitized last error.
3. Restore the Secret and restart, then click "Retry" on the notification delivery page; the status should become `SUCCESS`.

### 8.3 Missing Email

When the approver's `sys_user.email` is empty:

- In-app and DingTalk delivery proceed normally.
- The email record is `SKIPPED` and does not enter retry.

### 8.4 Common Problems

**Q: Quartz jobs throw `ClassCastException` under `mvn spring-boot:run`?**

This is an existing issue with the devtools restart classloader and affects all Quartz jobs. Use the
packaged jar to verify scheduled jobs:

```bash
mvn -pl iboot-system -am -DskipTests package
java -jar iboot-system/target/iboot-system-1.0.0.jar
```

**Q: Testcontainers cannot pull `testcontainers/ryuk`?**

When Docker Hub pulls are restricted on this machine, specify an existing local image:

```bash
TESTCONTAINERS_RYUK_CONTAINER_IMAGE=testcontainers/ryuk:0.12.0 \
  mvn verify
```

**Q: The page shows `Invalid Date`?**

`LocalDateTime` in CloudEvents responses may be serialized as a `[year,month,day,hour,minute,second]`
array. The frontend `formatDateTime` handles both ISO strings and arrays.

**Q: The page is blank after clicking a menu?**

The sidebar uses only the last path segment as the route. For example, the menu path
`/notification/delivery` maps to `/dashboard/delivery`, so the frontend child route must be `delivery`.

**Q: `mvn spring-boot:run` cannot read `.env`?**

Spring Boot does not read `.env` automatically; use `set -a; source .env; set +a` or configure
environment variables in the IDE.

**Q: Does Actuator `/env` leak secrets?**

Spring Boot masks configuration containing `password`, `secret`, `key` and `token` by default. It is
still recommended to remove the `env` endpoint locally or change the default Basic Auth password, and
never log secrets or full email addresses/phone numbers.

---

## 9. Database Migration

Notification tables and seed data are in `V1__baseline.sql` in `iboot-db-init`:

- `sys_notification_delivery`, `sys_message.business_type`, the delivery menu and the `APPROVAL_TODO` template;
- Approval tasks are delivered through `biz_notification_outbox` (`V4`) and RocketMQ;
- The current migration version is V1–V17; `iboot-notify` does not maintain a separate migration directory.

---

## 10. Related Code

The following code lives in `iboot-notify` (moved in phase 2; the admin-side copy was removed with
`remove-notify-from-admin`):

- Channel SPI: `com.iboot.notify.domain.notification.service.NotificationChannel`
- Notification orchestration: `com.iboot.notify.application.service.notification.NotificationApplicationService`
- In-app channel: `InAppNotificationChannel`
- Email channel: `MailNotificationChannel`
- DingTalk channel: `DingTalkNotificationChannel`, `HttpDingTalkClient`, `DingTalkSigner`
- SMS channel: `SmsNotificationChannel`, `AliyunSmsClient`
- Delivery retry: `NotificationRetryTask`, driven by `NotifyTaskScheduler` with `@Scheduled` + a Redis time-window lock
- Management API: `NotificationDeliveryController`
- Internal registration endpoint: `com.iboot.notify.interfaces.controller.InternalNotificationController`
- Frontend page: `iboot-portal/src/views/message/NotificationDeliveryView.vue`

Cross-service trigger (workflow):

- Port: `com.iboot.workflow.application.service.notification.NotificationPort`
- Outbox adapter: `com.iboot.workflow.infrastructure.notification.OutboxNotificationPort`
- Publisher and relay: `RocketMqNotificationPublisher`, `OutboxRelay`

OpenSpec changes: `openspec/changes/archive/2026-10-24-add-multi-channel-notification/` (capability
contract) and `openspec/changes/archive/2026-11-01-add-notify-service/` (service split).

---

## 11. References

- [Alibaba Cloud: announcement that SMS service no longer supports individual self-use qualification](https://help.aliyun.com/zh/sms/product-overview/announcement-on-sms-not-supporting-application-for-personal-use-qualification)
- [Alibaba Cloud: SMS signature FAQ](https://help.aliyun.com/zh/sms/user-guide/sms-signature-faq)
- [Alibaba Cloud: how individual developers access SMS verification](https://help.aliyun.com/zh/pnvs/use-cases/sms-verify-for-individual-developers)
- [DingTalk Open Platform: custom robot access](https://open.dingtalk.com/document/group/custom-robot-access)
- [Spring Boot: Sending Email](https://docs.spring.io/spring-boot/reference/io/email.html)
