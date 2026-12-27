#!/usr/bin/env bash
#
# iBoot 本地 Kind 集群管理脚本。
#
# 用法：
#   scripts/kind-cluster.sh preflight   # 检查工具与镜像前置
#   scripts/kind-cluster.sh up          # 创建集群、安装 CNI/Ingress/监控/存储并检测宿主通道
#   scripts/kind-cluster.sh down        # 销毁集群并停止 relay
#   scripts/kind-cluster.sh status      # 查看工具、集群、Pod 与宿主通道状态
#   scripts/kind-cluster.sh relay       # 确保宿主回环 relay 状态与当前环境匹配
#   scripts/kind-cluster.sh secrets     # 从 .env 与 docker/certs/runtime 生成本地 values
#
# 环境变量：
#   IBOOT_KIND_CLUSTER      集群名，默认 iboot
#   IBOOT_KIND_NODE_IMAGE   节点镜像，默认固定 digest
#   IBOOT_CALICO_VERSION    Calico 版本，默认 v3.32.4
#   IBOOT_KIND_RELAY_PORTS  原生 Docker 下 relay 转发的端口清单

set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
CLUSTER_NAME="${IBOOT_KIND_CLUSTER:-iboot}"
NAMESPACE="iboot-dev"
KIND_CONFIG_TEMPLATE="$ROOT/k8s/kind/kind-config.yaml"
KIND_CONFIG_GENERATED="$ROOT/k8s/kind/.generated-config.yaml"
GENERATED_VALUES="$ROOT/k8s/kind/generated-values.yaml"
GENERATED_IMAGES="$ROOT/k8s/kind/generated-images.yaml"
CACHE_DIR="$ROOT/k8s/kind/.cache"
MONITORING_DIR="$ROOT/k8s/kind/addons/monitoring"
SECRETS_FILE="$ROOT/k8s/values/secrets.local.yaml"
CERT_DIR="$ROOT/docker/certs/runtime"
LOG_DIR="$ROOT/logs"
RELAY_PID_FILE="$LOG_DIR/kind-host-loopback-relay.pid"
RELAY_LOG="$LOG_DIR/kind-host-loopback-relay.log"
RELAY_PORTS="${IBOOT_KIND_RELAY_PORTS:-3306,6379,8848,9848,9200,8080-8087,8181,8091,8858,4318}"

NODE_IMAGE="${IBOOT_KIND_NODE_IMAGE:-kindest/node:v1.37.0@sha256:a1ed56cfb0e7b93589bdf97c8cd566405a265939e3620fc4f5de89adff580ae5}"
CALICO_VERSION="${IBOOT_CALICO_VERSION:-v3.32.4}"
INGRESS_NGINX_CHART_VERSION="${IBOOT_INGRESS_NGINX_CHART_VERSION:-4.15.1}"
METRICS_SERVER_CHART_VERSION="${IBOOT_METRICS_SERVER_CHART_VERSION:-3.14.0}"
LOCAL_PATH_VERSION="${IBOOT_LOCAL_PATH_VERSION:-v0.0.39}"
INGRESS_NODE_PORT=30443
HOST_INGRESS_PORT=8443
HELM_CHART_REPO_INGRESS="https://kubernetes.github.io/ingress-nginx"
HELM_CHART_REPO_METRICS="https://kubernetes-sigs.github.io/metrics-server"

log() { printf '[kind-cluster] %s\n' "$*"; }
fail() { printf '[kind-cluster] 错误：%s\n' "$*" >&2; exit 1; }

require_cmd() {
    command -v "$1" >/dev/null 2>&1 || return 1
}

cluster_exists() {
    kind get clusters 2>/dev/null | grep -qx "$CLUSTER_NAME"
}

node_name() {
    printf '%s-control-plane' "$CLUSTER_NAME"
}

# 确保 kind 节点镜像已在本机；缺失时拉取，失败时给出两条修复路径。
ensure_node_image() {
    if docker image inspect "$NODE_IMAGE" >/dev/null 2>&1; then
        return 0
    fi
    log "拉取节点镜像：$NODE_IMAGE"
    if ! docker pull "$NODE_IMAGE" >/dev/null 2>&1; then
        cat >&2 <<EOF
[kind-cluster] 错误：无法获取节点镜像 $NODE_IMAGE
修复路径 1：修复 Docker Desktop 的网络代理，确认 'docker pull hello-world' 成功。
修复路径 2：在 Docker Desktop 的 Docker Engine 配置中加入 registry-mirrors（例如
            https://docker.m.daocloud.io），重启 Docker Desktop 后重试。
EOF
        return 1
    fi
}

preflight() {
    local missing=0 cmd
    for cmd in docker kind kubectl helm helmfile python3; do
        if require_cmd "$cmd"; then
            case "$cmd" in
                kind) printf 'kind      %s\n' "$(kind version 2>/dev/null)" ;;
                kubectl) printf 'kubectl   %s\n' "$(kubectl version --client 2>/dev/null | head -1)" ;;
                helm) printf 'helm      %s\n' "$(helm version --short 2>/dev/null)" ;;
                helmfile) printf 'helmfile  %s\n' "$(helmfile --version 2>/dev/null)" ;;
                docker) printf 'docker    %s\n' "$(docker version --format '{{.Server.Version}}' 2>/dev/null || echo 'daemon 不可用')" ;;
                python3) printf 'python3   %s\n' "$(python3 --version 2>&1)" ;;
            esac
        else
            printf '缺少工具：%s\n' "$cmd" >&2
            missing=1
        fi
    done
    if [ "$missing" -ne 0 ]; then
        cat >&2 <<'EOF'
[kind-cluster] 请先安装缺失工具（版本见 ROADMAP / 变更文档）：
  kind v0.33.0   https://kind.sigs.k8s.io/dl/v0.33.0/kind-linux-amd64
  kubectl v1.37.4 https://dl.k8s.io/release/v1.37.4/bin/linux/amd64/kubectl
  helm v4.3.3     https://get.helm.sh/helm-v4.3.3-linux-amd64.tar.gz
  helmfile v1.9.0 https://github.com/helmfile/helmfile/releases/download/v1.9.0/helmfile_1.9.0_linux_amd64.tar.gz
EOF
        return 1
    fi
    docker info >/dev/null 2>&1 || fail "Docker daemon 不可用"
    ensure_node_image || return 1
    if [ ! -f "$CERT_DIR/ca/rootCA.pem" ]; then
        fail "缺少证书目录 $CERT_DIR，请先执行 scripts/tls-init.sh"
    fi
    if [ ! -f "$CERT_DIR/clients/prometheus.pem" ] || [ ! -f "$CERT_DIR/clients/prometheus-key.pem" ]; then
        fail "缺少 Prometheus 客户端证书 $CERT_DIR/clients/prometheus.pem，请先执行 scripts/tls-init.sh"
    fi
    log "preflight 通过"
}

ensure_certs() {
    [ -f "$CERT_DIR/ca/rootCA.pem" ] || fail "缺少证书目录 $CERT_DIR，请先执行 scripts/tls-init.sh"
    [ -f "$CERT_DIR/services/iboot-gateway.pem" ] || fail "缺少服务证书 $CERT_DIR/services/iboot-gateway.pem"
    [ -f "$CERT_DIR/services/iboot-system.pem" ] || fail "缺少服务证书 $CERT_DIR/services/iboot-system.pem"
    [ -f "$CERT_DIR/clients/prometheus.pem" ] || fail "缺少 Prometheus 客户端证书 $CERT_DIR/clients/prometheus.pem，请先执行 scripts/tls-init.sh"
    [ -f "$CERT_DIR/clients/prometheus-key.pem" ] || fail "缺少 Prometheus 客户端私钥 $CERT_DIR/clients/prometheus-key.pem，请先执行 scripts/tls-init.sh"
}

# 读取 kind 节点视角下 host.docker.internal 的地址；原生 Docker 通常无法解析。
# 返回 0 表示 Docker Desktop 转发可用，1 表示需要 relay。
detect_host_docker_internal() {
    local ip=""
    ip="$(docker exec "$(node_name)" sh -c 'getent hosts host.docker.internal 2>/dev/null || true' 2>/dev/null \
        | awk 'NR==1{print $1}' | grep -E '^[0-9.]+$' || true)"
    if [ -z "$ip" ] && docker image inspect busybox:latest >/dev/null 2>&1; then
        ip="$(docker run --rm --network kind busybox:latest nslookup host.docker.internal 2>/dev/null \
            | awk '/^Address: /{print $2}' | grep -E '^[0-9.]+$' | head -1 || true)"
    fi
    [ -n "$ip" ] || return 1
    printf '%s' "$ip"
}

kind_bridge_gateway() {
    docker network inspect kind --format '{{range .IPAM.Config}}{{.Gateway}}{{"\n"}}{{end}}' 2>/dev/null \
        | grep -E '^[0-9.]+$' | grep -v '^127\.' | head -1
}

kind_bridge_subnet() {
    docker network inspect kind --format '{{range .IPAM.Config}}{{.Subnet}}{{"\n"}}{{end}}' 2>/dev/null \
        | grep -E '^[0-9.]+/[0-9]+$' | head -1
}

relay_running() {
    local pid
    [ -f "$RELAY_PID_FILE" ] || return 1
    pid="$(cat "$RELAY_PID_FILE" 2>/dev/null || true)"
    [ -n "$pid" ] && kill -0 "$pid" 2>/dev/null && printf '%s' "$pid"
}

stop_relay() {
    local pid
    pid="$(relay_running || true)"
    if [ -n "$pid" ]; then
        log "停止宿主回环 relay（pid $pid）"
        kill "$pid" 2>/dev/null || true
        for _ in $(seq 1 10); do
            kill -0 "$pid" 2>/dev/null || break
            sleep 1
        done
        kill -0 "$pid" 2>/dev/null && kill -9 "$pid" 2>/dev/null || true
    fi
    rm -f "$RELAY_PID_FILE"
}

start_relay() {
    local running gateway
    running="$(relay_running || true)"
    if [ -n "$running" ]; then
        log "宿主回环 relay 已在运行（pid $running）"
        return 0
    fi
    gateway="$(kind_bridge_gateway || true)"
    [ -n "$gateway" ] || fail "无法读取 kind 网桥网关地址"
    mkdir -p "$LOG_DIR"
    log "启动宿主回环 relay：$gateway -> 127.0.0.1:$RELAY_PORTS"
    nohup python3 "$ROOT/scripts/host-loopback-relay.py" \
        --bind "$gateway" --ports "$RELAY_PORTS" \
        --pid-file "$RELAY_PID_FILE" --log-file "$RELAY_LOG" >/dev/null 2>&1 &
    for _ in $(seq 1 10); do
        [ -n "$(relay_running || true)" ] && return 0
        sleep 1
    done
    fail "宿主回环 relay 未启动，详见 $RELAY_LOG"
}

write_generated_values() {
    local host_gateway="$1" mode="$2" node_cidr="$3"
    mkdir -p "$(dirname "$GENERATED_VALUES")"
    cat > "$GENERATED_VALUES" <<EOF
# 由 scripts/kind-cluster.sh 生成，请勿手工编辑或提交。
hostGateway: "$host_gateway"
hostAccessMode: "$mode"
kindNodeCidr: "$node_cidr"
EOF
}

configure_host_access() {
    local ip="" mode node_cidr
    node_cidr="$(kind_bridge_subnet || true)"
    [ -n "$node_cidr" ] || fail "无法读取 kind 网桥网段"
    if ip="$(detect_host_docker_internal)"; then
        mode="docker-desktop"
        stop_relay
        log "宿主访问模式：Docker Desktop host.docker.internal -> $ip"
    else
        mode="native-relay"
        ip="$(kind_bridge_gateway || true)"
        [ -n "$ip" ] || fail "无法检测宿主访问通道：既不能解析 host.docker.internal，也没有 kind 网桥网关"
        start_relay
        log "宿主访问模式：原生 Docker relay -> $ip"
    fi
    write_generated_values "$ip" "$mode" "$node_cidr"
}

render_kind_config() {
    [ -f "$KIND_CONFIG_TEMPLATE" ] || fail "缺少模板 $KIND_CONFIG_TEMPLATE"
    sed "s#__REPO_ROOT__#$ROOT#g" "$KIND_CONFIG_TEMPLATE" > "$KIND_CONFIG_GENERATED"
}

# 用 docker save + ctr import 装载镜像。kind load docker-image 对多平台 manifest
# 在 Docker Desktop containerd 镜像仓库下会报 content digest not found。
load_image_into_nodes() {
    local image="$1" node
    while IFS= read -r node; do
        [ -n "$node" ] || continue
        docker save "$image" | docker exec -i "$node" ctr -n k8s.io images import --digests - >/dev/null
    done < <(kind get nodes --name "$CLUSTER_NAME")
}

# 带超时与重试的镜像拉取；代理偶尔会挂起单个连接，重试可复用已下载的层。
pull_image() {
    local image="$1" attempt
    if docker image inspect "$image" >/dev/null 2>&1; then
        return 0
    fi
    for attempt in 1 2 3; do
        if timeout 120 docker pull "$image" >/dev/null 2>&1; then
            return 0
        fi
        log "拉取镜像失败，重试（$attempt/3）：$image"
    done
    return 1
}

# 在节点 containerd 中为已导入镜像追加第二个名称（如 tag@sha256 摘要引用）。
tag_image_in_nodes() {
    local src="$1" dst="$2" node
    while IFS= read -r node; do
        [ -n "$node" ] || continue
        docker exec "$node" ctr -n k8s.io images tag "$src" "$dst" >/dev/null
    done < <(kind get nodes --name "$CLUSTER_NAME")
}

# 从清单/渲染结果中提取镜像并预载进节点，避免节点内 containerd 直接访问 Docker Hub。
preload_images_from() {
    local label="$1" file="$2" img base
    while IFS= read -r img; do
        [ -n "$img" ] || continue
        # 清单里的 image 可能带 @sha256 摘要；Docker 按 name:tag@sha256 拉取后不会自动打 tag，
        # 需要补齐 name:tag 再 save，否则 ctr import 只会得到匿名 import-<date> 镜像。
        base="${img%%@*}"
        log "预载镜像（$label）：$img"
        pull_image "$img" || fail "宿主机拉取镜像失败：$img（如需访问 Docker Hub/registry.k8s.io，请启用网络代理或配置 registry-mirrors 后重试）"
        if [ "$base" != "$img" ]; then
            docker tag "$img" "$base" >/dev/null
        fi
        load_image_into_nodes "$base" || fail "镜像装载失败：$img"
        if [ "$base" != "$img" ]; then
            # kubelet 按 tag@sha256 精确匹配镜像，需要同时登记带摘要的名称。
            tag_image_in_nodes "$base" "$img" || fail "镜像摘要名登记失败：$img"
        fi
    done < <(grep -Eo 'image: ["'"'"']?[^"'"'"' ]+' "$file" | sed -E 's/^image: ["'"'"']?//' | sort -u)
}

install_calico() {
    local manifest="$CACHE_DIR/calico-${CALICO_VERSION}.yaml"
    mkdir -p "$CACHE_DIR"
    if [ ! -f "$manifest" ]; then
        log "下载 Calico ${CALICO_VERSION} 清单"
        curl -fL -sS --retry 3 -o "$manifest.tmp" \
            "https://raw.githubusercontent.com/projectcalico/calico/${CALICO_VERSION}/manifests/calico.yaml" \
            || fail "下载 Calico 清单失败"
        mv "$manifest.tmp" "$manifest"
    fi
    preload_images_from calico "$manifest"
    kubectl apply -f "$manifest" >/dev/null
    kubectl -n kube-system rollout status ds/calico-node --timeout=240s >/dev/null
    kubectl -n kube-system rollout status deploy/calico-kube-controllers --timeout=240s >/dev/null
    log "Calico 就绪"
}

install_ingress_nginx() {
    local rendered
    rendered="$(mktemp)"
    helm repo add ingress-nginx "$HELM_CHART_REPO_INGRESS" --force-update >/dev/null 2>&1
    helm template ingress-nginx ingress-nginx/ingress-nginx \
        --namespace ingress-nginx \
        --version "$INGRESS_NGINX_CHART_VERSION" \
        --set controller.service.type=NodePort \
        --set controller.service.nodePorts.http=30080 \
        --set controller.service.nodePorts.https="$INGRESS_NODE_PORT" \
        --set controller.image.digest= \
        --set controller.admissionWebhooks.patch.image.digest= >"$rendered"
    preload_images_from ingress-nginx "$rendered"
    rm -f "$rendered"
    helm upgrade --install ingress-nginx ingress-nginx/ingress-nginx \
        --namespace ingress-nginx --create-namespace \
        --version "$INGRESS_NGINX_CHART_VERSION" \
        --set controller.service.type=NodePort \
        --set controller.service.nodePorts.http=30080 \
        --set controller.service.nodePorts.https="$INGRESS_NODE_PORT" \
        --set controller.image.digest= \
        --set controller.admissionWebhooks.patch.image.digest= \
        --set 'controller.tolerations[0].key=node-role.kubernetes.io/control-plane' \
        --set 'controller.tolerations[0].operator=Exists' \
        --set 'controller.tolerations[0].effect=NoSchedule' \
        --wait --timeout 300s >/dev/null
    log "ingress-nginx 就绪（宿主机 127.0.0.1:$HOST_INGRESS_PORT -> NodePort $INGRESS_NODE_PORT）"
}

install_metrics_server() {
    local rendered
    rendered="$(mktemp)"
    helm repo add metrics-server "$HELM_CHART_REPO_METRICS" --force-update >/dev/null 2>&1
    helm template metrics-server metrics-server/metrics-server \
        --namespace kube-system \
        --version "$METRICS_SERVER_CHART_VERSION" \
        --set 'args[0]=--kubelet-insecure-tls' >"$rendered"
    preload_images_from metrics-server "$rendered"
    rm -f "$rendered"
    helm upgrade --install metrics-server metrics-server/metrics-server \
        --namespace kube-system \
        --version "$METRICS_SERVER_CHART_VERSION" \
        --set 'args[0]=--kubelet-insecure-tls' \
        --wait --timeout 240s >/dev/null
    log "metrics-server 就绪"
}

install_monitoring() {
    [ -d "$MONITORING_DIR" ] || fail "缺少监控组件清单目录 $MONITORING_DIR"
    local file
    for file in "$MONITORING_DIR"/*.yaml; do
        preload_images_from monitoring "$file"
    done
    kubectl apply -f "$MONITORING_DIR/namespace.yaml" >/dev/null
    kubectl apply -f "$MONITORING_DIR/rbac.yaml" >/dev/null
    kubectl apply -f "$MONITORING_DIR/prometheus-config.yaml" >/dev/null
    kubectl apply -f "$MONITORING_DIR/prometheus.yaml" >/dev/null
    kubectl apply -f "$MONITORING_DIR/adapter-config.yaml" >/dev/null
    kubectl apply -f "$MONITORING_DIR/adapter.yaml" >/dev/null
    kubectl apply -f "$MONITORING_DIR/networkpolicy.yaml" >/dev/null
    kubectl apply -f "$MONITORING_DIR/apiservice.yaml" >/dev/null
    kubectl -n monitoring rollout status deploy/prometheus --timeout=240s >/dev/null
    kubectl -n monitoring rollout status deploy/prometheus-adapter --timeout=240s >/dev/null
    local i available=""
    for i in $(seq 1 60); do
        available="$(kubectl get apiservice v1beta1.custom.metrics.k8s.io \
            -o jsonpath='{range .status.conditions[?(@.type=="Available")]}{.status}{end}' 2>/dev/null || true)"
        [ "$available" = "True" ] && break
        sleep 2
    done
    [ "$available" = "True" ] || fail "custom.metrics.k8s.io API 未就绪，请检查 monitoring 命名空间 Pod 日志"
    log "Prometheus 与 Prometheus Adapter 就绪"
}

install_local_path() {
    local manifest="$CACHE_DIR/local-path-provisioner-${LOCAL_PATH_VERSION}.yaml"
    mkdir -p "$CACHE_DIR"
    if [ ! -f "$manifest" ]; then
        log "下载 local-path-provisioner ${LOCAL_PATH_VERSION} 清单"
        curl -fL -sS --retry 3 -o "$manifest.tmp" \
            "https://raw.githubusercontent.com/rancher/local-path-provisioner/${LOCAL_PATH_VERSION}/deploy/local-path-storage.yaml" \
            || fail "下载 local-path-provisioner 清单失败"
        mv "$manifest.tmp" "$manifest"
    fi
    preload_images_from local-path "$manifest"
    kubectl apply -f "$manifest" >/dev/null
    kubectl -n local-path-storage rollout status deploy/local-path-provisioner --timeout=240s >/dev/null
    kubectl patch storageclass local-path \
        -p '{"metadata":{"annotations":{"storageclass.kubernetes.io/is-default-class":"true"}}}' >/dev/null 2>&1 || true
    log "local-path-provisioner 就绪"
}

cmd_up() {
    preflight
    ensure_certs
    if ! cluster_exists; then
        render_kind_config
        log "创建 Kind 集群 $CLUSTER_NAME（节点镜像 $NODE_IMAGE）"
        kind create cluster --name "$CLUSTER_NAME" --config "$KIND_CONFIG_GENERATED" --image "$NODE_IMAGE"
    else
        log "Kind 集群 $CLUSTER_NAME 已存在，复用"
    fi
    kubectl config use-context "kind-$CLUSTER_NAME" >/dev/null
    install_calico
    install_ingress_nginx
    install_metrics_server
    install_monitoring
    install_local_path
    configure_host_access
    kubectl wait --for=condition=Ready nodes --all --timeout=180s >/dev/null
    log "集群就绪：context=kind-$CLUSTER_NAME namespace=$NAMESPACE"
}

cmd_down() {
    stop_relay
    if cluster_exists; then
        log "删除 Kind 集群 $CLUSTER_NAME"
        kind delete cluster --name "$CLUSTER_NAME"
    else
        log "Kind 集群 $CLUSTER_NAME 不存在"
    fi
    # 只清理 k8s/ 下的生成物；Compose、数据卷与 docker/certs 不受影响。
    rm -f "$KIND_CONFIG_GENERATED" "$GENERATED_VALUES" "$GENERATED_IMAGES" "$SECRETS_FILE" "$ROOT/k8s/kind/.auth-jwk.json"
}

cmd_relay() {
    if ! cluster_exists; then
        fail "Kind 集群 $CLUSTER_NAME 不存在，先执行 scripts/kind-cluster.sh up"
    fi
    configure_host_access
}

cmd_status() {
    printf '== 工具 ==\n'
    for cmd in kind kubectl helm helmfile; do
        if require_cmd "$cmd"; then
            case "$cmd" in
                kind) printf '%-9s %s\n' "$cmd" "$(kind version 2>/dev/null)" ;;
                kubectl) printf '%-9s %s\n' "$cmd" "$(kubectl version --client 2>/dev/null | head -1)" ;;
                helm) printf '%-9s %s\n' "$cmd" "$(helm version --short 2>/dev/null)" ;;
                helmfile) printf '%-9s %s\n' "$cmd" "$(helmfile --version 2>/dev/null)" ;;
            esac
        else
            printf '%-9s 缺失\n' "$cmd"
        fi
    done
    printf '== 集群 ==\n'
    if cluster_exists; then
        printf 'cluster %s 存在（context: kind-%s）\n' "$CLUSTER_NAME" "$CLUSTER_NAME"
        kubectl get nodes 2>/dev/null || true
        kubectl -n "$NAMESPACE" get pods 2>/dev/null || echo "命名空间 $NAMESPACE 尚未部署"
        kubectl get pods -n kube-system -l k8s-app=calico-node 2>/dev/null || true
        kubectl get pods -n ingress-nginx 2>/dev/null || true
        kubectl get pods -n local-path-storage 2>/dev/null || true
        kubectl -n monitoring get pods 2>/dev/null || echo "命名空间 monitoring 尚未安装"
    else
        printf 'cluster %s 不存在\n' "$CLUSTER_NAME"
    fi
    printf '== 宿主访问通道 ==\n'
    if [ -f "$GENERATED_VALUES" ]; then
        cat "$GENERATED_VALUES"
    else
        printf '尚未生成（执行 up 后写入 %s）\n' "$GENERATED_VALUES"
    fi
    if relay_running >/dev/null; then
        printf 'relay 运行中（pid %s）\n' "$(relay_running)"
    else
        printf 'relay 未运行\n'
    fi
}

# 从根 .env 与证书生成本地 values；按服务输出凭据与认证 JWK，不打印真实值。
cmd_secrets() {
    [ -f "$ROOT/.env" ] || fail "缺少 $ROOT/.env"
    mkdir -p "$(dirname "$SECRETS_FILE")"
    python3 - "$ROOT" "$SECRETS_FILE" <<'PY'
import base64, json, pathlib, sys, uuid

root = pathlib.Path(sys.argv[1])
out = pathlib.Path(sys.argv[2])

env = {}
for line in (root / ".env").read_text(encoding="utf-8").splitlines():
    line = line.strip()
    if not line or line.startswith("#") or "=" not in line:
        continue
    key, value = line.split("=", 1)
    env[key.strip()] = value.strip().strip('"').strip("'")

DEFAULTS = {
    "IBOOT_SYSTEM_INTERNAL_TOKEN": "iboot-dev-internal-token",
    "IBOOT_AI_TOKEN_EXCHANGE_SECRET": "iboot-dev-ai-exchange-secret",
    "IBOOT_FILE_TOKEN_EXCHANGE_SECRET": "iboot-dev-file-exchange-secret",
    "IBOOT_JOB_TOKEN_EXCHANGE_SECRET": "iboot-dev-job-exchange-secret",
    "IBOOT_MONITOR_TOKEN_EXCHANGE_SECRET": "iboot-dev-monitor-exchange-secret",
    "IBOOT_WORKFLOW_TOKEN_EXCHANGE_SECRET": "iboot-dev-workflow-exchange-secret",
}

def need(key):
    value = env.get(key, "")
    if not value:
        raise SystemExit(f"[kind-cluster] .env 缺少必填项：{key}")
    return value

def value(key, default=None):
    if key in env and env[key] != "":
        return env[key]
    if default is not None:
        return default
    if key in DEFAULTS:
        return DEFAULTS[key]
    return need(key)

COMMON_KEYS = {
    "TZ", "MYSQL_HOST", "MYSQL_PORT", "REDIS_HOST", "REDIS_PORT", "REDIS_SSL_ENABLED",
    "NACOS_SERVER_ADDR", "SEATA_SERVER_ADDR", "IBOOT_SEATA_ENABLED", "TEMPO_OTLP",
    "ELASTICSEARCH_URIS", "JWT_JWK_SET_URI", "IBOOT_SERVICE_AUTHORIZATION_ENABLED",
    "IBOOT_SERVICE_AUTHORIZATION_OPA_URL", "IBOOT_SERVICE_AUTHORIZATION_OPA_TIMEOUT",
    "IBOOT_INTERNAL_TLS_ENABLED", "IBOOT_LOGGING_KAFKA_ENABLED", "IBOOT_FILE_STORAGE_TYPE",
    "IBOOT_FILE_SILO_ENDPOINT", "IBOOT_AI_SILO_ENDPOINT", "IBOOT_ROCKETMQ_ENDPOINTS",
    "IBOOT_ROCKETMQ_SSL_ENABLED", "IBOOT_SYSTEM_BASE_URL", "IBOOT_AUTH_ISSUER",
    "IBOOT_AUTH_REDIRECT_URI", "IBOOT_AUTH_LOGOUT_REDIRECT_URI", "IBOOT_AUTH_COOKIE_SECURE",
    "IBOOT_TRACING_ENABLED", "IBOOT_TRACING_SAMPLE", "IBOOT_TOKEN_EXCHANGE_ENABLED",
    "IBOOT_TOKEN_EXCHANGE_AUTH_BASE_URL", "MANAGEMENT_HEALTH_MAIL_ENABLED",
}
REWRITE_HOST_KEYS = {"IBOOT_AI_GRAPH_URI"}

def prefix(prefix_value):
    out = {}
    for k, v in env.items():
        if not (k.startswith(prefix_value) and v != ""):
            continue
        if k in COMMON_KEYS:
            continue
        if k in REWRITE_HOST_KEYS:
            v = v.replace("://localhost:", "://host.docker.internal:").replace("://127.0.0.1:", "://host.docker.internal:")
        out[k] = v
    return out

def service_map(service, password_env, extra=None):
    m = {
        "MYSQL_USERNAME": f"iboot_{service}",
        "MYSQL_PASSWORD": need(password_env),
        "REDIS_USERNAME": f"iboot_{service}",
        "REDIS_PASSWORD": need(f"REDIS_{service.upper()}_PASSWORD"),
        "NACOS_USERNAME": f"iboot_{service}",
        "NACOS_PASSWORD": need(f"NACOS_{service.upper()}_PASSWORD"),
    }
    if extra:
        m.update(extra)
    return m

secrets = {}
secrets["systemSecrets"] = {
    **service_map("system", "MYSQL_SYSTEM_PASSWORD"),
    "IBOOT_SYSTEM_INTERNAL_TOKEN": value("IBOOT_SYSTEM_INTERNAL_TOKEN"),
}
secrets["gatewaySecrets"] = {
    "NACOS_USERNAME": "iboot_gateway",
    "NACOS_PASSWORD": need("NACOS_GATEWAY_PASSWORD"),
}
auth_extra = {
    "IBOOT_AI_TOKEN_EXCHANGE_SECRET": value("IBOOT_AI_TOKEN_EXCHANGE_SECRET"),
    "IBOOT_FILE_TOKEN_EXCHANGE_SECRET": value("IBOOT_FILE_TOKEN_EXCHANGE_SECRET"),
    "IBOOT_JOB_TOKEN_EXCHANGE_SECRET": value("IBOOT_JOB_TOKEN_EXCHANGE_SECRET"),
    "IBOOT_MONITOR_TOKEN_EXCHANGE_SECRET": value("IBOOT_MONITOR_TOKEN_EXCHANGE_SECRET"),
    "IBOOT_WORKFLOW_TOKEN_EXCHANGE_SECRET": value("IBOOT_WORKFLOW_TOKEN_EXCHANGE_SECRET"),
}
secrets["authSecrets"] = service_map("auth", "MYSQL_AUTH_PASSWORD", auth_extra)

ai_extra = {
    "ELASTICSEARCH_USERNAME": "iboot_ai",
    "ELASTICSEARCH_PASSWORD": need("ES_AI_PASSWORD"),
    "IBOOT_AI_SILO_ACCESS_KEY": need("SILO_AI_ACCESS_KEY"),
    "IBOOT_AI_SILO_SECRET_KEY": need("SILO_AI_SECRET_KEY"),
    "IBOOT_AI_TOKEN_EXCHANGE_SECRET": value("IBOOT_AI_TOKEN_EXCHANGE_SECRET"),
}
ai_extra.update(prefix("DASHSCOPE_"))
ai_extra.update(prefix("IBOOT_AI_"))
ai_extra["IBOOT_AI_SILO_ENDPOINT"] = "https://host.docker.internal:9000"
if "IBOOT_AI_GRAPH_PASSWORD" not in ai_extra and env.get("NEO4J_PASSWORD"):
    ai_extra["IBOOT_AI_GRAPH_PASSWORD"] = env["NEO4J_PASSWORD"]
secrets["aiSecrets"] = service_map("ai", "MYSQL_AI_PASSWORD", ai_extra)

file_extra = {
    "IBOOT_FILE_SILO_ACCESS_KEY": value("SILO_FILE_ACCESS_KEY", "iboot_file"),
    "IBOOT_FILE_SILO_SECRET_KEY": need("SILO_FILE_SECRET_KEY"),
    "IBOOT_FILE_TOKEN_EXCHANGE_SECRET": value("IBOOT_FILE_TOKEN_EXCHANGE_SECRET"),
}
file_extra.update(prefix("IBOOT_FILE_"))
file_extra["IBOOT_FILE_SILO_ENDPOINT"] = "https://host.docker.internal:9000"
secrets["fileSecrets"] = service_map("file", "MYSQL_FILE_PASSWORD", file_extra)

notify_extra = {
    "ELASTICSEARCH_USERNAME": "iboot_notify",
    "ELASTICSEARCH_PASSWORD": need("ES_NOTIFY_PASSWORD"),
    "IBOOT_ROCKETMQ_ACCESS_KEY": need("ROCKETMQ_NOTIFY_ACCESS_KEY"),
    "IBOOT_ROCKETMQ_SECRET_KEY": need("ROCKETMQ_NOTIFY_SECRET_KEY"),
}
for p in ("MAIL_", "IBOOT_DINGTALK_", "IBOOT_SMS_", "IBOOT_NOTIFY_", "IBOOT_NOTIFICATION_"):
    notify_extra.update(prefix(p))
secrets["notifySecrets"] = service_map("notify", "MYSQL_NOTIFY_PASSWORD", notify_extra)

job_extra = {
    "IBOOT_FILE_SILO_ACCESS_KEY": value("SILO_JOB_ACCESS_KEY", "iboot_job"),
    "IBOOT_FILE_SILO_SECRET_KEY": need("SILO_JOB_SECRET_KEY"),
    "IBOOT_JOB_TOKEN_EXCHANGE_SECRET": value("IBOOT_JOB_TOKEN_EXCHANGE_SECRET"),
}
for p in ("IBOOT_BACKUP_", "IBOOT_AGENT_TRIGGER_"):
    job_extra.update(prefix(p))
secrets["jobSecrets"] = service_map("job", "MYSQL_JOB_PASSWORD", job_extra)

workflow_extra = {
    "IBOOT_ROCKETMQ_ACCESS_KEY": need("ROCKETMQ_WORKFLOW_ACCESS_KEY"),
    "IBOOT_ROCKETMQ_SECRET_KEY": need("ROCKETMQ_WORKFLOW_SECRET_KEY"),
    "IBOOT_WORKFLOW_TOKEN_EXCHANGE_SECRET": value("IBOOT_WORKFLOW_TOKEN_EXCHANGE_SECRET"),
    "IBOOT_SYSTEM_INTERNAL_TOKEN": value("IBOOT_SYSTEM_INTERNAL_TOKEN"),
}
workflow_extra.update(prefix("IBOOT_AGENT_TRIGGER_"))
secrets["workflowSecrets"] = service_map("workflow", "MYSQL_WORKFLOW_PASSWORD", workflow_extra)

monitor_extra = {
    "ELASTICSEARCH_USERNAME": "iboot_monitor",
    "ELASTICSEARCH_PASSWORD": need("ES_MONITOR_PASSWORD"),
    "IBOOT_MONITOR_TOKEN_EXCHANGE_SECRET": value("IBOOT_MONITOR_TOKEN_EXCHANGE_SECRET"),
}
secrets["monitorSecrets"] = service_map("monitor", "MYSQL_MONITOR_PASSWORD", monitor_extra)

secrets["opsSecrets"] = {
    "NACOS_USERNAME": "iboot_ops",
    "NACOS_PASSWORD": need("NACOS_OPS_PASSWORD"),
}

# 认证签名 JWK：首次生成并持久化到本地忽略文件，后续复用，保证多副本与重启一致。
jwk_path = root / "k8s/kind/.auth-jwk.json"
if not jwk_path.is_file():
    try:
        from cryptography.hazmat.primitives.asymmetric import rsa
    except ImportError as exc:
        raise SystemExit("[kind-cluster] 缺少 python3 cryptography，无法生成认证签名 JWK") from exc
    key = rsa.generate_private_key(public_exponent=65537, key_size=2048)
    priv = key.private_numbers()
    pub = priv.public_numbers

    def b64u(number):
        length = max(1, (number.bit_length() + 7) // 8)
        return base64.urlsafe_b64encode(number.to_bytes(length, "big")).rstrip(b"=").decode("ascii")

    jwk = {
        "kty": "RSA",
        "kid": str(uuid.uuid4()),
        "n": b64u(pub.n),
        "e": b64u(pub.e),
        "d": b64u(priv.d),
        "p": b64u(priv.p),
        "q": b64u(priv.q),
        "dp": b64u(priv.dmp1),
        "dq": b64u(priv.dmq1),
        "qi": b64u(priv.iqmp),
    }
    jwk_path.parent.mkdir(parents=True, exist_ok=True)
    jwk_path.write_text(json.dumps(jwk, separators=(",", ":")), encoding="utf-8")
    jwk_path.chmod(0o600)

secrets["authFiles"] = {
    "iboot-auth-jwk.json": base64.b64encode(jwk_path.read_bytes()).decode("ascii"),
}

certs = root / "docker/certs/runtime"

def b64(path):
    return base64.b64encode(path.read_bytes()).decode("ascii")

secrets["ingressTls"] = {
    "cert": b64(certs / "portal.pem"),
    "key": b64(certs / "portal-key.pem"),
    "ca": b64(certs / "ca/rootCA.pem"),
}
secrets["ingressClientTls"] = {
    "cert": b64(certs / "portal.pem"),
    "key": b64(certs / "portal-key.pem"),
    "ca": b64(certs / "ca/rootCA.pem"),
}

try:
    import yaml
    text = "# 由 scripts/kind-cluster.sh secrets 生成，请勿提交。\n" + yaml.safe_dump(
        secrets, allow_unicode=True, sort_keys=True, default_flow_style=False
    )
except ImportError:
    def q(v):
        return '"' + str(v).replace("\\", "\\\\").replace('"', '\\"') + '"'

    def emit(mapping, indent):
        lines = []
        for key, val in mapping.items():
            if isinstance(val, dict):
                lines.append(f"{' ' * indent}{key}:")
                lines.extend(emit(val, indent + 2))
            else:
                lines.append(f"{' ' * indent}{key}: {q(val)}")
        return lines

    text = "# 由 scripts/kind-cluster.sh secrets 生成，请勿提交。\n" + "\n".join(emit(secrets, 0)) + "\n"

out.write_text(text, encoding="utf-8")
print(f"[kind-cluster] 已生成 {out}")
PY
}

usage() {
    cat <<'EOF'
用法：scripts/kind-cluster.sh <command>

命令：
  preflight   检查工具、证书与 kindest/node 镜像是否可获取
  up          创建 Kind 集群，安装 Calico / ingress-nginx / metrics-server / Prometheus / Prometheus Adapter / local-path 并检测宿主通道
  down        销毁 Kind 集群并停止 relay
  status      查看工具、集群、Pod、宿主通道与 relay 状态
  relay       按当前环境启动或停止宿主回环 relay
  secrets     从 .env 与 docker/certs/runtime 生成 k8s/values/secrets.local.yaml
EOF
}

case "${1:-}" in
    preflight) preflight ;;
    up) cmd_up ;;
    down) cmd_down ;;
    status) cmd_status ;;
    relay) cmd_relay ;;
    secrets) cmd_secrets ;;
    -h|--help|"") usage ;;
    *) printf '未知命令：%s\n' "$1" >&2; usage >&2; exit 2 ;;
esac
