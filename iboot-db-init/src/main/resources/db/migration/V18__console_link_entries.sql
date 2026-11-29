-- 控制台入口改为链接式：修正地址、移除内嵌开关、补充凭据与链接模式配置。
--
-- 只更新仍为历史默认值的记录，避免覆盖部署方自定义地址或口令；
-- 新配置使用 ON DUPLICATE KEY UPDATE 保留已有值，仅同步名称、分组与说明。

UPDATE `sys_config` SET `config_value` = 'https://localhost:8849/next/'
WHERE `config_key` = 'sys.nacos.console.url' AND `config_value` = '/nacos-console/';

UPDATE `sys_config` SET `config_value` = 'https://localhost:9001'
WHERE `config_key` = 'sys.silo.console.url' AND `config_value` = 'http://localhost:9001';

UPDATE `sys_config` SET `config_value` = 'https://localhost:8858'
WHERE `config_key` = 'sys.sentinel.dashboard.url' AND `config_value` = 'http://localhost:8858';

UPDATE `sys_config` SET `config_value` = '/druid/index.html'
WHERE `config_key` = 'sys.druid.monitor.url'
  AND `config_value` IN ('/druid', 'http://localhost:8080/druid');

UPDATE `sys_config` SET `config_value` = '/swagger-ui/index.html'
WHERE `config_key` = 'sys.swagger.ui.url'
  AND `config_value` IN ('/swagger-ui.html', 'http://localhost:8080/swagger-ui.html');

INSERT INTO `sys_config` (`config_name`, `config_key`, `config_value`, `config_type`, `config_group`, `create_by`,
                          `remark`)
VALUES ('运维控制台地址', 'monitor.sba.url', '/sba', 1, 'console', 'system',
        '运维控制台在门户同源代理下的入口')
ON DUPLICATE KEY UPDATE `config_name` = '运维控制台地址',
                        `config_group` = 'console',
                        `remark` = '运维控制台在门户同源代理下的入口';

DELETE FROM `sys_config`
WHERE `config_key` IN ('sys.nacos.console.embed', 'sys.sentinel.dashboard.embed');

INSERT INTO `sys_config` (`config_name`, `config_key`, `config_value`, `config_type`, `config_group`, `create_by`,
                          `remark`)
VALUES ('控制台凭据展示模式', 'sys.console.credentials.mode', 'hint', 1, 'console', 'system',
        'full=开发调试展示明文密码；hint=生产只展示账号与来源')
ON DUPLICATE KEY UPDATE `config_name` = '控制台凭据展示模式',
                        `config_group` = 'console',
                        `remark` = 'full=开发调试展示明文密码；hint=生产只展示账号与来源';

INSERT INTO `sys_config` (`config_name`, `config_key`, `config_value`, `config_type`, `config_group`, `create_by`,
                          `remark`)
VALUES ('Druid 控制台链接模式', 'sys.console.druid.link-mode', 'proxy', 1, 'console', 'system',
        'proxy=经门户同源代理打开，避免浏览器直连 mTLS 端口'),
       ('Swagger 控制台链接模式', 'sys.console.swagger.link-mode', 'proxy', 1, 'console', 'system',
        'proxy=经门户同源代理打开，避免浏览器直连 mTLS 端口'),
       ('SBA 控制台链接模式', 'sys.console.sba.link-mode', 'proxy', 1, 'console', 'system',
        'proxy=经门户同源代理打开，避免浏览器直连 mTLS 端口')
ON DUPLICATE KEY UPDATE `config_name` = VALUES(`config_name`),
                        `config_group` = 'console',
                        `remark` = VALUES(`remark`);

INSERT INTO `sys_config` (`config_name`, `config_key`, `config_value`, `config_type`, `config_group`, `create_by`,
                          `remark`)
VALUES ('Nacos 控制台账号', 'sys.console.nacos.username', 'nacos', 1, 'console', 'system',
        'Nacos 内置管理员账号，不是 iboot_* 服务账号'),
       ('Nacos 控制台密码来源', 'sys.console.nacos.password-source', 'NACOS_ADMIN_PASSWORD', 1, 'console', 'system',
        '密码由根目录 .env 的 NACOS_ADMIN_PASSWORD 注入'),
       ('Sentinel 控制台账号', 'sys.console.sentinel.username', 'sentinel', 1, 'console', 'system',
        'Sentinel Dashboard 登录账号'),
       ('Sentinel 控制台密码来源', 'sys.console.sentinel.password-source', 'SENTINEL_DASHBOARD_PASSWORD', 1,
        'console', 'system', '密码默认 sentinel123，可在 .env 覆盖'),
       ('Kibana 控制台账号', 'sys.console.kibana.username', 'elastic', 1, 'console', 'system',
        'Kibana UI 使用 Elasticsearch 用户，kibana_system 仅用于服务端连接'),
       ('Kibana 控制台密码来源', 'sys.console.kibana.password-source', 'ELASTIC_PASSWORD', 1, 'console', 'system',
        '密码由 .env 的 ELASTIC_PASSWORD 注入'),
       ('Grafana 控制台账号', 'sys.console.grafana.username', 'admin', 1, 'console', 'system',
        'Grafana 管理员账号；匿名访问仍为只读'),
       ('Grafana 控制台密码来源', 'sys.console.grafana.password-source', 'GRAFANA_ADMIN_PASSWORD', 1, 'console',
        'system', '密码由 .env 的 GRAFANA_ADMIN_PASSWORD 注入'),
       ('SBA 控制台账号', 'sys.console.sba.username', 'ops', 1, 'console', 'system',
        'Spring Boot Admin 登录账号'),
       ('SBA 控制台密码来源', 'sys.console.sba.password-source', 'IBOOT_OPS_PASSWORD', 1, 'console', 'system',
        '密码默认 ops123，可在 .env 覆盖'),
       ('Silo 控制台账号来源', 'sys.console.silo.username-source', 'SILO_ROOT_USER', 1, 'console', 'system',
        'Silo 控制台使用根账号，用户名由 .env 的 SILO_ROOT_USER 注入'),
       ('Silo 控制台密码来源', 'sys.console.silo.password-source', 'SILO_ROOT_PASSWORD', 1, 'console', 'system',
        '密码由 .env 的 SILO_ROOT_PASSWORD 注入')
ON DUPLICATE KEY UPDATE `config_name` = VALUES(`config_name`),
                        `config_group` = 'console',
                        `remark` = VALUES(`remark`);
