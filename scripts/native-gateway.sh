#!/usr/bin/env bash
#
# C8 spike：iboot-gateway 的 GraalVM Native 构建、运行与 JVM/native 对比采样。
#
# 用法（在仓库根目录执行）：
#   scripts/native-gateway.sh build               # 安装依赖并编译 native binary
#   scripts/native-gateway.sh run [local|nacos]   # 前台启动 native 网关，默认 local
#   scripts/native-gateway.sh measure             # JVM 与 native 各 5 次对比采样
#
# 说明：
# - 仅用于可行性验证，不进入默认构建、Compose、Helm 或 CI；默认 mvn package 不受影响。
# - 本机未把 GraalVM 设为默认 JDK 时，build 会自动从 SDKMAN 的 *-graal 候选中选择
#   与项目 Java 版本一致的发行版；也可显式设置 GRAALVM_HOME。
# - 运行期使用 mkcert 服务证书（docker/certs/services/iboot-gateway.pem）标识网关身份，
#   与 dev-init.sh 在 IBOOT_SVID_ENABLED=false 时保持一致。
# - 原始采样数据写入 scripts/regress/.tmp/native-gateway/（不入库）。

set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$ROOT"

VERSION="${IBOOT_VERSION:-1.0.0}"
GATEWAY_DIR="$ROOT/iboot-gateway"
NATIVE_BIN="$GATEWAY_DIR/target/iboot-gateway"
JVM_JAR="$GATEWAY_DIR/target/iboot-gateway-$VERSION.jar"
TMP="$ROOT/scripts/regress/.tmp/native-gateway"
CERT_DIR="${IBOOT_TLS_CERT_DIR:-$ROOT/docker/certs}"
MAVEN_SETTINGS="${MAVEN_SETTINGS:-$HOME/repo/settings.xml}"
[ -f "$MAVEN_SETTINGS" ] || MAVEN_SETTINGS=""
HOST="localhost"
PORT=8088

log()  { printf '%s\n' "$*"; }
fail() { printf '[ERROR] %s\n' "$*" >&2; exit 1; }

# 加载本地配置；运行 nacos profile 或 Kafka 日志时需要其中的凭据。
if [ -f "$ROOT/.env" ]; then
    set -a
    # shellcheck disable=SC1091
    . "$ROOT/.env"
    set +a
fi

mvn_cmd() {
    if [ -n "$MAVEN_SETTINGS" ]; then
        mvn -s "$MAVEN_SETTINGS" "$@"
    else
        mvn "$@"
    fi
}

# 选择 GraalVM 25 工具链：默认 JDK 不是 GraalVM 时回退到 SDKMAN 安装的 *-graal。
ensure_graalvm() {
    if command -v native-image >/dev/null 2>&1; then
        return 0
    fi
    local candidate=""
    if [ -n "${GRAALVM_HOME:-}" ] && [ -x "$GRAALVM_HOME/bin/native-image" ]; then
        candidate="$GRAALVM_HOME"
    fi
    if [ -z "$candidate" ] && [ -d "$HOME/.sdkman/candidates/java" ]; then
        candidate="$(find "$HOME/.sdkman/candidates/java" -maxdepth 1 -mindepth 1 -type d -name '25*-graal' \
            | sort -V | tail -1)"
    fi
    [ -n "$candidate" ] || fail '未找到 GraalVM 25：请设置 GRAALVM_HOME 或在 SDKMAN 安装 *-graal 发行版'
    export JAVA_HOME="$candidate"
    export PATH="$JAVA_HOME/bin:$PATH"
    log "  GraalVM：$JAVA_HOME"
}

# 网关自身作为客户端访问下游时使用的证书身份。
export_gateway_identity() {
    export IBOOT_TLS_CERT_DIR="$CERT_DIR"
    if [ -f "$CERT_DIR/services/iboot-gateway.pem" ]; then
        export IBOOT_TLS_CERT_FILE="$CERT_DIR/services/iboot-gateway.pem"
        export IBOOT_TLS_KEY_FILE="$CERT_DIR/services/iboot-gateway-key.pem"
    fi
    [ -f "$CERT_DIR/ca/rootCA.pem" ] || fail "缺少 CA：$CERT_DIR/ca/rootCA.pem（先执行 scripts/tls-init.sh）"
}

health_code() {
    curl -s -o /dev/null -w '%{http_code}' --max-time 2 \
        --cacert "$CERT_DIR/ca/rootCA.pem" \
        --cert "$CERT_DIR/portal.pem" --key "$CERT_DIR/portal-key.pem" \
        "https://$HOST:$PORT/actuator/health" 2>/dev/null || true
}

port_pid() {
    ss -ltnp "sport = :$PORT" 2>/dev/null \
        | sed -n 's/.*pid=\([0-9][0-9]*\).*/\1/p' | head -1
}

# 只停止本项目的网关进程；其它进程占用 8088 时直接报错，避免误杀。
stop_gateway_on_port() {
    local pid args
    pid="$(port_pid)"
    [ -n "$pid" ] || return 0
    args="$(ps -p "$pid" -o args= 2>/dev/null || true)"
    case "$args" in
        *iboot-gateway*)
            log "  停止占用 $PORT 的网关进程（pid $pid）"
            kill -TERM "$pid" 2>/dev/null || true
            local i
            for i in $(seq 1 150); do
                kill -0 "$pid" 2>/dev/null || return 0
                sleep 0.2
            done
            kill -KILL "$pid" 2>/dev/null || true
            ;;
        *)
            fail "端口 $PORT 被非网关进程占用（pid $pid）：$args"
            ;;
    esac
}

wait_ready() {
    local pid="$1" i
    for i in $(seq 1 300); do
        [ "$(health_code)" = "200" ] && return 0
        kill -0 "$pid" 2>/dev/null || return 1
        sleep 0.2
    done
    return 1
}

# 采样前后都要求端口空闲，避免下一次 health 命中上一个仍在退出的进程。
wait_port_free() {
    local i
    for i in $(seq 1 300); do
        ss -ltn "sport = :$PORT" 2>/dev/null | grep -q ":$PORT " || return 0
        sleep 0.1
    done
    fail "端口 $PORT 在 30s 内未释放"
}

# 与 dev-init.sh 保持一致：每个服务进程都拿到自己的 Nacos 账号与 Nacos 客户端 TLS 参数。
# local profile 的 Sentinel 规则源同样通过 Nacos 读取，因此这里不按 profile 区分。
nacos_client_args() {
    export NACOS_USERNAME="${NACOS_USERNAME:-iboot_gateway}"
    if [ -z "${NACOS_PASSWORD:-}" ] && [ -n "${NACOS_GATEWAY_PASSWORD:-}" ]; then
        export NACOS_PASSWORD="$NACOS_GATEWAY_PASSWORD"
    fi
    NACOS_JVM_ARGS=(
        "-Djavax.net.ssl.trustStore=$CERT_DIR/truststore.p12"
        "-Djavax.net.ssl.trustStorePassword=changeit"
        "-Djavax.net.ssl.trustStoreType=PKCS12"
        "-Dnacos.remote.client.rpc.tls.enable=true"
        "-Dnacos.remote.client.rpc.tls.trustCollectionChainPath=file:$CERT_DIR/ca/rootCA.pem"
        "-Dnacos.remote.client.rpc.tls.trustAll=false"
        "-Dnacos.remote.client.rpc.tls.mutualAuth=true"
        "-Dnacos.remote.client.rpc.tls.certChainFile=file:$CERT_DIR/services/iboot-gateway.pem"
        "-Dnacos.remote.client.rpc.tls.certPrivateKey=file:$CERT_DIR/services/iboot-gateway-key.pem"
    )
}

native_args() {
    local profile="$1"
    nacos_client_args
    NATIVE_ARGS=("${NACOS_JVM_ARGS[@]}" --spring.profiles.active="$profile" --server.address=127.0.0.1)
    if [ "$profile" = "nacos" ]; then
        export IBOOT_NACOS_DISCOVERY_IP="${IBOOT_NACOS_DISCOVERY_IP:-localhost}"
        [ -n "${NACOS_PASSWORD:-}" ] || fail 'nacos profile 需要 NACOS_GATEWAY_PASSWORD（检查根目录 .env）'
    fi
}

# 复制 jar 并删除指定的原生镜像元数据文件；用于规避 GraalVM 25 解析 legacy 配置的缺陷。
patch_jar_metadata() {
    local src="$1" dst="$2" resource="$3" work
    work="$TMP/patch-$(basename "$dst" .jar)"
    rm -rf "$work" "$dst"
    mkdir -p "$work"
    ( cd "$work" && unzip -q "$src" && rm -f "$resource" && zip -qr "$dst" . )
    [ -f "$dst" ] || fail "生成修补后的 jar 失败：$dst"
}

# 用修补后的 jar 替换运行时类路径中的同名依赖。
replace_cp_entry() {
    local cp="$1" from="$2" to="$3"
    printf '%s' "$cp" | tr ':' '\n' \
        | awk -v from="$from" -v to="$to" '{ print ($0 == from ? to : $0) }' \
        | paste -sd:
}

cmd_build() {
    ensure_graalvm
    log '=== 1. 安装网关及其依赖 ==='
    mvn_cmd -DskipTests install -pl iboot-gateway -am

    # GraalVM 25.0.3 无法解析两个依赖的 legacy 资源元数据：
    # - spring-cloud-starter-alibaba-sentinel 的 META-INF/native-image/resource-config.json
    #   （excludes 使用 \Q...\E 时触发 globRegistry NPE）
    # - okhttp-jvm 的旧版数组格式 resource-config.json
    # 标准 mvn -Pnative native:compile 会因此失败；这里改用插件的 dry-run 生成参数，
    # 在类路径中替换为去掉坏元数据的 jar 后直接调用 native-image。
    log '=== 2. 生成 AOT 与 native-image 参数（dry-run） ==='
    local dry_log="$TMP/native-dry-run.log"
    mvn_cmd -Pnative -pl iboot-gateway -DskipTests -DnativeDryRun=true native:compile > "$dry_log" 2>&1 \
        || { tail -30 "$dry_log" >&2; fail 'dry-run 失败，详见 '"$dry_log"; }
    local base
    base="$(grep -m1 '^\[INFO\] Executing: .*native-image' "$dry_log" | sed 's/^\[INFO\] Executing: //')"
    [ -n "$base" ] || fail "dry-run 未输出 native-image 命令，详见 $dry_log"

    log '=== 3. 修补不兼容的原生镜像元数据 ==='
    # 直接使用插件 dry-run 生成的运行时类路径；不要用 dependency:build-classpath，
    # 它默认包含 test scope，会把 spring-boot-test 的初始化器带进镜像。
    local cp="" sentinel okhttp patched i=0
    local -a base_args=()
    read -r -a base_args <<< "$base"
    while [ "$i" -lt "${#base_args[@]}" ]; do
        if [ "${base_args[$i]}" = "-cp" ] || [ "${base_args[$i]}" = "-classpath" ]; then
            cp="${base_args[$((i + 1))]}"
            break
        fi
        i=$((i + 1))
    done
    [ -n "$cp" ] || fail 'dry-run 命令中未找到 -cp'
    sentinel="$(printf '%s' "$cp" | tr ':' '\n' | grep -F '/spring-cloud-starter-alibaba-sentinel/' | head -1)"
    okhttp="$(printf '%s' "$cp" | tr ':' '\n' | grep -F '/okhttp-jvm/' | head -1)"
    [ -n "$sentinel" ] || fail '类路径中未找到 spring-cloud-starter-alibaba-sentinel'
    [ -n "$okhttp" ] || fail '类路径中未找到 okhttp-jvm'
    patched="$TMP/patched-libs"
    mkdir -p "$patched"
    patch_jar_metadata "$sentinel" "$patched/sentinel.jar" 'META-INF/native-image/resource-config.json'
    patch_jar_metadata "$okhttp" "$patched/okhttp.jar" 'META-INF/native-image/okhttp/okhttp/resource-config.json'
    cp="$(replace_cp_entry "$cp" "$sentinel" "$patched/sentinel.jar")"
    cp="$(replace_cp_entry "$cp" "$okhttp" "$patched/okhttp.jar")"

    # AOT 生成的类与资源目录由 process-aot 产出，插件默认不会加入 -H 参数，这里显式补齐。
    cp="$GATEWAY_DIR/target/classes:$GATEWAY_DIR/target/spring-aot/main/classes:$GATEWAY_DIR/target/spring-aot/main/resources:$cp"

    log '=== 4. 编译 native binary ==='
    local -a args=() tok skip=0
    for tok in "${base_args[@]}"; do
        if [ "$skip" = 1 ]; then
            args+=("$cp")
            skip=0
            continue
        fi
        if [ "$tok" = "-cp" ] || [ "$tok" = "-classpath" ]; then
            args+=("$tok")
            skip=1
            continue
        fi
        args+=("$tok")
    done
    "${args[@]}" || fail 'native-image 构建失败'
    [ -x "$NATIVE_BIN" ] || fail "native 构建未产出 $NATIVE_BIN"
    # 供 docker/Dockerfile.gateway-native 使用；.dockerignore 排除了 **/target。
    mkdir -p "$ROOT/docker/native-gateway"
    cp "$NATIVE_BIN" "$ROOT/docker/native-gateway/iboot-gateway"
    log "  binary：$NATIVE_BIN（$(stat -c %s "$NATIVE_BIN") bytes）"
    log "  镜像构建上下文：$ROOT/docker/native-gateway/iboot-gateway"
}

cmd_run() {
    local profile="${1:-local}"
    case "$profile" in
        local|nacos) ;;
        *) fail "未知 profile：$profile（可选 local / nacos）" ;;
    esac
    [ -x "$NATIVE_BIN" ] || fail "native binary 不存在：$NATIVE_BIN（先执行 build）"
    export_gateway_identity
    native_args "$profile"
    stop_gateway_on_port
    log "启动 native 网关：profile=$profile，端口=$PORT"
    exec "$NATIVE_BIN" "${NATIVE_ARGS[@]}"
}

# 一次采样：启动 → health 200 → 空闲 60s → 1000 次请求，记录 VmRSS。
sample_once() {
    local kind="$1" i="$2" bin log pid start ready rss_ready rss_idle rss_after fails=0 code n
    log="$TMP/$kind-run-$i.log"
    nacos_client_args
    if [ "$kind" = "jvm" ]; then
        bin=(java "${NACOS_JVM_ARGS[@]}" -jar "$JVM_JAR")
    else
        bin=("$NATIVE_BIN" "${NACOS_JVM_ARGS[@]}")
    fi
    wait_port_free
    start=$(date +%s%3N)
    "${bin[@]}" --spring.profiles.active=local --server.address=127.0.0.1 > "$log" 2>&1 &
    pid=$!
    if ! wait_ready "$pid"; then
        kill -KILL "$pid" 2>/dev/null || true
        wait "$pid" 2>/dev/null || true
        fail "$kind 第 $i 次启动失败，详见 $log"
    fi
    ready=$(date +%s%3N)
    if [ "$ready" -le "$start" ]; then
        fail "$kind 第 $i 次采样命中了残留监听端口，结果不可用"
    fi
    rss_ready=$(awk '/^VmRSS:/{print $2}' "/proc/$pid/status")
    sleep 60
    rss_idle=$(awk '/^VmRSS:/{print $2}' "/proc/$pid/status")
    for n in $(seq 1 1000); do
        code="$(health_code)"
        [ "$code" = "200" ] || fails=$((fails + 1))
    done
    rss_after=$(awk '/^VmRSS:/{print $2}' "/proc/$pid/status")
    kill -TERM "$pid" 2>/dev/null || true
    for n in $(seq 1 150); do
        kill -0 "$pid" 2>/dev/null || break
        sleep 0.2
    done
    kill -KILL "$pid" 2>/dev/null || true
    wait "$pid" 2>/dev/null || true
    wait_port_free
    echo "$kind,$i,$((ready - start)),$rss_ready,$rss_idle,$rss_after,$fails" >> "$RAW"
}

median() { sort -n | awk '{a[NR]=$1} END { if (NR % 2) print a[(NR+1)/2]; else print int((a[NR/2]+a[NR/2+1])/2) }'; }
minmax() { sort -n | awk 'NR==1{min=$1} {max=$1} END{print min "-" max}'; }

cmd_measure() {
    [ -x "$NATIVE_BIN" ] || fail "native binary 不存在：$NATIVE_BIN（先执行 build）"
    [ -f "$JVM_JAR" ] || fail "JVM jar 不存在：$JVM_JAR（先执行 build 或 mvn package）"
    export_gateway_identity
    mkdir -p "$TMP"
    stop_gateway_on_port
    RAW="$TMP/measure-raw-$(date +%Y%m%dT%H%M%S).csv"
    echo 'runtime,run,startup_ms,rss_ready_kb,rss_idle60_kb,rss_after_1000_kb,failed_requests' > "$RAW"

    local kind i
    for kind in jvm native; do
        for i in 1 2 3 4 5; do
            log "  采样 $kind $i/5 ..."
            sample_once "$kind" "$i"
        done
    done

    local native_bytes jvm_bytes image_bytes
    native_bytes="$(stat -c %s "$NATIVE_BIN")"
    jvm_bytes="$(stat -c %s "$JVM_JAR")"
    image_bytes="$(docker image inspect iboot-gateway-native --format '{{.Size}}' 2>/dev/null || echo n/a)"

    echo
    echo "| 运行时 | 冷启动 ms（中位数／范围） | 空闲 60s VmRSS KB（中位数／范围） | 1000 请求后 VmRSS KB（中位数／范围） | 体积 bytes |"
    echo "|---|---|---|---|---|"
    for kind in jvm native; do
        if [ "$kind" = "jvm" ]; then label="JVM"; size="$jvm_bytes"; else label="native"; size="$native_bytes"; fi
        local startup idle after
        startup="$(awk -F, -v k="$kind" '$1==k{print $3}' "$RAW")"
        idle="$(awk -F, -v k="$kind" '$1==k{print $5}' "$RAW")"
        after="$(awk -F, -v k="$kind" '$1==k{print $6}' "$RAW")"
        echo "| $label | $(printf '%s\n' "$startup" | median)（$(printf '%s\n' "$startup" | minmax)） | $(printf '%s\n' "$idle" | median)（$(printf '%s\n' "$idle" | minmax)） | $(printf '%s\n' "$after" | median)（$(printf '%s\n' "$after" | minmax)） | $size |"
    done
    echo
    echo "镜像大小：${image_bytes} bytes（未构建镜像时为 n/a）"
    echo "原始数据：$RAW"
}

case "${1:-}" in
    build)   cmd_build ;;
    run)     cmd_run "${2:-local}" ;;
    measure) cmd_measure ;;
    -h|--help)
        awk 'NR>1 && /^#/ { sub(/^# ?/, ""); print; next } NR>1 { exit }' "$0"
        ;;
    *) fail "用法：$0 {build|run [local|nacos]|measure}" ;;
esac
