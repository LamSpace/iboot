import common from "./common.json";
import login from "./login.json";
import register from "./register.json";
import dashboard from "./dashboard.json";
import home from "./home.json";

// System module
import systemUser from "./system/user.json";
import systemRole from "./system/role.json";
import systemMenu from "./system/menu.json";
import systemDict from "./system/dict.json";
import systemConfig from "./system/config.json";

// Organization module
import organizationPost from "./organization/post.json";
import organizationDept from "./organization/dept.json";
import organizationOrgChart from "./organization/org-chart.json";

// Security module
import securityLoginLog from "./security/login-log.json";
import securityOperateLog from "./security/operate-log.json";
import securityAuditLog from "./security/audit-log.json";

// Monitor module
import monitorOnlineUser from "./monitor/online-user.json";
import monitorJob from "./monitor/job.json";
import monitorServer from "./monitor/server.json";
import monitorRedis from "./monitor/redis.json";
import monitorSql from "./monitor/sql.json";
import monitorSwagger from "./monitor/swagger.json";
import monitorPrometheus from "./monitor/prometheus.json";
import monitorGrafana from "./monitor/grafana.json";
import monitorTempo from "./monitor/tempo.json";
import monitorKibana from "./monitor/kibana.json";
import monitorAlertmanager from "./monitor/alertmanager.json";
import monitorThanos from "./monitor/thanos.json";
import monitorSilo from "./monitor/silo.json";
import monitorNotificationDelivery from "./monitor/notification-delivery.json";
import monitorBackup from "./monitor/backup.json";
import monitorNacos from "./monitor/nacos.json";
import monitorSentinel from "./monitor/sentinel.json";
import monitorConsole from "./monitor/console.json";

// Message module
import messageNotice from "./message/notice.json";
import messageCenter from "./message/message-center.json";

// Analysis module
import analysisReport from "./analysis/report.json";
import analysisUsage from "./analysis/usage.json";

// File module
import fileManage from "./file/file-manage.json";

// Approval module
import approval from "./approval.json";

// AI module
import ai from "./ai.json";

export default {
  common,
  login,
  register,
  dashboard,
  home,
  system: {
    user: systemUser,
    role: systemRole,
    menu: systemMenu,
    dict: systemDict,
    config: systemConfig,
  },
  organization: {
    post: organizationPost,
    dept: organizationDept,
    orgChart: organizationOrgChart,
  },
  security: {
    loginLog: securityLoginLog,
    operateLog: securityOperateLog,
    auditLog: securityAuditLog,
  },
  monitor: {
    onlineUser: monitorOnlineUser,
    job: monitorJob,
    server: monitorServer,
    redis: monitorRedis,
    sql: monitorSql,
    swagger: monitorSwagger,
    prometheus: monitorPrometheus,
    grafana: monitorGrafana,
    tempo: monitorTempo,
    kibana: monitorKibana,
    alertmanager: monitorAlertmanager,
    thanos: monitorThanos,
    silo: monitorSilo,
    notificationDelivery: monitorNotificationDelivery,
    backup: monitorBackup,
    nacos: monitorNacos,
    sentinel: monitorSentinel,
    console: monitorConsole,
  },
  message: {
    notice: messageNotice,
    messageCenter: messageCenter,
  },
  analysis: {
    report: analysisReport,
    usage: analysisUsage,
  },
  file: {
    fileManage: fileManage,
  },
  approval,
  ai,
};
