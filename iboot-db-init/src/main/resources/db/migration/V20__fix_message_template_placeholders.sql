-- 模板占位符统一为“单美元符号 + 左大括号”形式。
--
-- 渲染器（MessageTemplate.fillContent）只替换“单美元符号 + 大括号”的占位符，
-- 而 V1 种子写成“双美元符号 + 大括号”，替换后会残留一个美元符号，
-- 通知正文显示成 "$annual"、"$admin"。
-- 这里用 CONCAT 拼出模式，避免迁移文本出现 Flyway 的占位符前缀。

UPDATE `sys_message_template`
SET `template_content` = REPLACE(`template_content`, CONCAT('$$', '{'), CONCAT('$', '{'))
WHERE `template_content` LIKE CONCAT('%$$', '{%');

ALTER TABLE `sys_message_template`
    MODIFY COLUMN `template_content` text COLLATE utf8mb4_unicode_ci NOT NULL
        COMMENT '模板内容（支持单美元符号加大括号的变量占位符）';
