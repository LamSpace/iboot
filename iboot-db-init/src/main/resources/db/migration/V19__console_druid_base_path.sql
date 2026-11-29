-- Druid 入口改为按模块选择：配置只保留基础路径，门户按所选模块拼接
-- /console/{service}/druid/index.html。只更新仍为历史默认值的记录，
-- 避免覆盖部署方自定义地址。

UPDATE `sys_config` SET `config_value` = '/console'
WHERE `config_key` = 'sys.druid.monitor.url'
  AND `config_value` IN ('/druid', '/druid/index.html', 'http://localhost:8080/druid');

UPDATE `sys_config` SET `config_name` = 'Druid 控制台基础路径',
                        `config_group` = 'console',
                        `remark` = '门户按所选模块拼接 /console/{service}/druid/index.html'
WHERE `config_key` = 'sys.druid.monitor.url';
