#!/usr/bin/env bash
#
# 本地 Kind 弹性验证压测脚本（C6 本地弹性验证）。
#
# 用法：
#   scripts/kind-load-test.sh [选项]
#
# 选项：
#   --duration <秒>       压测持续时间，默认 300
#   --concurrency <数量>  并发连接数，默认 32
#   --path <路径>         请求路径，默认 /iboot/api/user/list
#   --entry <URL>         入口地址，默认 https://localhost:8443
#   --cacert <文件>       本地 CA 证书，默认 docker/certs/ca/rootCA.pem
#   --token <令牌>        直接使用已有访问令牌，跳过登录（不自动续期）
#   --user <账号>         登录账号，默认取 IBOOT_LOAD_USER 或 admin
#   --pass <密码>         登录密码，默认取 IBOOT_LOAD_PASS 或 admin123456
#   --help                显示帮助
#
# 说明：
# - 默认经门户入口走 OAuth2 授权码 + PKCE 登录（复用 scripts/regress/lib.sh 流程）；
# - HTTPS 请求必须使用本地 CA 校验，不允许跳过证书；
# - 输出请求总数、2xx/非 2xx/传输错误数、吞吐与 p50/p95/p99 延迟；
# - 存在非 2xx 或传输错误时以非零状态退出。
#
# 环境变量：
#   IBOOT_LOAD_ENTRY / IBOOT_LOAD_USER / IBOOT_LOAD_PASS / IBOOT_LOAD_REDIRECT / IBOOT_LOAD_CLIENT

set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
SCRIPT_PATH="$ROOT/scripts/kind-load-test.sh"

log() { printf '[kind-load-test] %s\n' "$*"; }
fail() { printf '[kind-load-test] 错误：%s\n' "$*" >&2; exit 1; }
usage() {
    sed -n '2,26p' "$SCRIPT_PATH" | sed 's/^# \{0,1\}//'
}

DURATION=300
CONCURRENCY=32
REQUEST_PATH="/iboot/api/user/list"
ENTRY="${IBOOT_LOAD_ENTRY:-https://localhost:8443}"
CACERT="${IBOOT_LOAD_CACERT:-${IBOOT_TLS_CERT_DIR:+$IBOOT_TLS_CERT_DIR/ca/rootCA.pem}}"
CACERT="${CACERT:-$ROOT/docker/certs/ca/rootCA.pem}"
TOKEN=""
USER_NAME="${IBOOT_LOAD_USER:-admin}"
PASSWORD="${IBOOT_LOAD_PASS:-admin123456}"
PRINT_TOKEN_ONLY=0

while [ $# -gt 0 ]; do
    case "$1" in
        --duration)
            [ $# -ge 2 ] || fail "--duration 需要参数"
            DURATION="$2"
            shift 2
            ;;
        --concurrency)
            [ $# -ge 2 ] || fail "--concurrency 需要参数"
            CONCURRENCY="$2"
            shift 2
            ;;
        --path)
            [ $# -ge 2 ] || fail "--path 需要参数"
            REQUEST_PATH="$2"
            shift 2
            ;;
        --entry)
            [ $# -ge 2 ] || fail "--entry 需要参数"
            ENTRY="$2"
            shift 2
            ;;
        --cacert)
            [ $# -ge 2 ] || fail "--cacert 需要参数"
            CACERT="$2"
            shift 2
            ;;
        --token)
            [ $# -ge 2 ] || fail "--token 需要参数"
            TOKEN="$2"
            shift 2
            ;;
        --user)
            [ $# -ge 2 ] || fail "--user 需要参数"
            USER_NAME="$2"
            shift 2
            ;;
        --pass)
            [ $# -ge 2 ] || fail "--pass 需要参数"
            PASSWORD="$2"
            shift 2
            ;;
        --print-token)
            PRINT_TOKEN_ONLY=1
            shift
            ;;
        --help|-h)
            usage
            exit 0
            ;;
        *)
            fail "未知参数：$1（使用 --help 查看用法）"
            ;;
    esac
done

# 使用 regress 公共登录函数：授权码 + PKCE 经门户入口换取访问令牌。
# 认证服务多副本无会话粘滞，单次登录可能因授权码流程落在不同副本而失败，这里重试。
login_once() (
    set -euo pipefail
    export REG_AUTH_BASE="$ENTRY"
    export REG_BASE="$ENTRY"
    export REG_CACERT="$CACERT"
    export REG_OIDC_CLIENT="${IBOOT_LOAD_CLIENT:-iboot-portal}"
    export REG_OIDC_REDIRECT="${IBOOT_LOAD_REDIRECT:-https://localhost/callback}"
    export REG_USER="$USER_NAME"
    export REG_PASS="$PASSWORD"
    # 门户入口由 Ingress 终止 TLS，不需要（也不应出示）内部客户端证书。
    export REG_CLIENT_CERT=""
    export REG_CLIENT_KEY=""
    # shellcheck source=scripts/regress/lib.sh
    source "$ROOT/scripts/regress/lib.sh"
    reg_login "$USER_NAME" "$PASSWORD"
    token="$REG_TOKEN"
    if [ -n "$REG_JAR" ]; then
        rm -f "$REG_JAR"
    fi
    [ -n "$token" ] || exit 1
    printf '%s' "$token"
)

obtain_token() {
    local attempt out last_err=""
    for attempt in 1 2 3 4 5; do
        if out="$(login_once 2>&1)"; then
            printf '%s' "$out"
            return 0
        fi
        last_err="$out"
    done
    printf '[kind-load-test] 登录失败（已重试 5 次）：%s\n' "$last_err" >&2
    return 1
}

if [ "$PRINT_TOKEN_ONLY" -eq 1 ]; then
    [ -r "$CACERT" ] || fail "CA 证书不可读：$CACERT"
    obtain_token
    exit 0
fi

[[ "$DURATION" =~ ^[1-9][0-9]*$ ]] || fail "--duration 必须为正整数：$DURATION"
[[ "$CONCURRENCY" =~ ^[1-9][0-9]*$ ]] || fail "--concurrency 必须为正整数：$CONCURRENCY"
[ "$CONCURRENCY" -le 512 ] || fail "--concurrency 不应超过 512：$CONCURRENCY"
[ -r "$CACERT" ] || fail "CA 证书不可读：$CACERT"
case "$REQUEST_PATH" in
    /*) ;;
    *) fail "--path 必须以 / 开头：$REQUEST_PATH" ;;
esac
case "$ENTRY" in
    https://*) ;;
    *) fail "--entry 必须是 https:// 地址：$ENTRY" ;;
esac
case "$ENTRY" in
    *[[:space:]]*) fail "--entry 不能包含空白字符" ;;
esac

ALLOW_RELOGIN=1
if [ -z "$TOKEN" ]; then
    log "通过 $ENTRY 登录并获取访问令牌"
    TOKEN="$(obtain_token)"
    [ -n "$TOKEN" ] || fail "登录未取得访问令牌"
else
    ALLOW_RELOGIN=0
fi

export IBOOT_LOAD_ENTRY="$ENTRY"
export IBOOT_LOAD_PATH="$REQUEST_PATH"
export IBOOT_LOAD_DURATION="$DURATION"
export IBOOT_LOAD_CONCURRENCY="$CONCURRENCY"
export IBOOT_LOAD_CACERT="$CACERT"
export IBOOT_LOAD_TOKEN="$TOKEN"
export IBOOT_LOAD_SCRIPT="$SCRIPT_PATH"
export IBOOT_LOAD_ALLOW_RELOGIN="$ALLOW_RELOGIN"
export IBOOT_LOAD_USER="$USER_NAME"
export IBOOT_LOAD_PASS="$PASSWORD"
export IBOOT_LOAD_REDIRECT="${IBOOT_LOAD_REDIRECT:-https://localhost/callback}"
export IBOOT_LOAD_CLIENT="${IBOOT_LOAD_CLIENT:-iboot-portal}"

exec python3 - <<'PY'
import http.client
import os
import ssl
import subprocess
import sys
import threading
import time
from collections import Counter
from urllib.parse import urlsplit


def fail(msg: str) -> None:
    print(f"[kind-load-test] 错误：{msg}", file=sys.stderr)
    sys.exit(1)


entry = os.environ["IBOOT_LOAD_ENTRY"]
path = os.environ["IBOOT_LOAD_PATH"]
duration = int(os.environ["IBOOT_LOAD_DURATION"])
concurrency = int(os.environ["IBOOT_LOAD_CONCURRENCY"])
cacert = os.environ["IBOOT_LOAD_CACERT"]
script = os.environ["IBOOT_LOAD_SCRIPT"]
allow_relogin = os.environ.get("IBOOT_LOAD_ALLOW_RELOGIN") == "1"

parsed = urlsplit(entry)
host = parsed.hostname
port = parsed.port or 443
if not host:
    fail(f"无法解析入口地址：{entry}")

ctx = ssl.create_default_context(cafile=cacert)


class TokenState:
    def __init__(self, token: str) -> None:
        self._lock = threading.Lock()
        self._token = token

    def get(self) -> str:
        with self._lock:
            return self._token

    def refresh(self, failed_token: str) -> str:
        with self._lock:
            if self._token != failed_token:
                return self._token
            if not allow_relogin:
                return self._token
            env = os.environ.copy()
            try:
                proc = subprocess.run(
                    [script, "--print-token"],
                    env=env,
                    capture_output=True,
                    text=True,
                    timeout=60,
                    check=False,
                )
            except Exception as exc:  # 续期失败时继续用旧令牌，让错误体现在统计中
                print(f"[kind-load-test] 令牌续期失败：{exc}", file=sys.stderr)
                return self._token
            token = proc.stdout.strip()
            if proc.returncode == 0 and token:
                self._token = token
                print("[kind-load-test] 访问令牌已续期", file=sys.stderr)
            else:
                detail = (proc.stderr or proc.stdout).strip()
                print(f"[kind-load-test] 令牌续期失败：{detail}", file=sys.stderr)
            return self._token


tokens = TokenState(os.environ["IBOOT_LOAD_TOKEN"])
barrier = threading.Barrier(concurrency + 1)
stop_event = threading.Event()
results = []
results_lock = threading.Lock()
start_time = 0.0
end_time = 0.0


def new_connection() -> http.client.HTTPSConnection:
    return http.client.HTTPSConnection(host, port, context=ctx, timeout=10)


def worker(idx: int) -> None:
    ok = 0
    non2xx = 0
    errors = 0
    latencies = []
    status_counts = Counter()
    error_counts = Counter()
    conn = None
    try:
        barrier.wait()
        deadline = time.perf_counter() + duration
        while not stop_event.is_set() and time.perf_counter() < deadline:
            token = tokens.get()
            headers = {
                "Authorization": f"Bearer {token}",
                "Accept": "application/json",
                "Connection": "keep-alive",
            }
            try:
                if conn is None:
                    conn = new_connection()
                t0 = time.perf_counter()
                conn.request("GET", path, headers=headers)
                resp = conn.getresponse()
                resp.read()
                elapsed = time.perf_counter() - t0
                latencies.append(elapsed)
                status_counts[resp.status] += 1
                if 200 <= resp.status < 300:
                    ok += 1
                else:
                    non2xx += 1
                    if resp.status == 401 and allow_relogin:
                        tokens.refresh(token)
                    if resp.status == 401 or resp.status == 403:
                        if conn is not None:
                            conn.close()
                            conn = None
            except Exception as exc:
                errors += 1
                error_counts[type(exc).__name__] += 1
                if conn is not None:
                    try:
                        conn.close()
                    except Exception:
                        pass
                    conn = None
                time.sleep(0.05)
    except Exception as exc:
        print(f"[kind-load-test] 工作线程 {idx} 异常：{exc}", file=sys.stderr)
        errors += 1
        error_counts[type(exc).__name__] += 1
    finally:
        if conn is not None:
            try:
                conn.close()
            except Exception:
                pass
        with results_lock:
            results.append((ok, non2xx, errors, latencies, status_counts, error_counts))


threads = [threading.Thread(target=worker, args=(i,), daemon=True) for i in range(concurrency)]
for t in threads:
    t.start()
barrier.wait()
start_time = time.perf_counter()
print(
    f"[kind-load-test] 开始压测：entry={entry} path={path} duration={duration}s concurrency={concurrency}",
    flush=True,
)
for t in threads:
    t.join()
end_time = time.perf_counter()

total_ok = sum(r[0] for r in results)
total_non2xx = sum(r[1] for r in results)
total_errors = sum(r[2] for r in results)
latencies = [x for r in results for x in r[3]]
status_counts = Counter()
error_counts = Counter()
for r in results:
    status_counts.update(r[4])
    error_counts.update(r[5])
total = total_ok + total_non2xx + total_errors
elapsed = max(end_time - start_time, 1e-9)
rps = total / elapsed


def percentile(values, pct: float) -> float:
    if not values:
        return 0.0
    ordered = sorted(values)
    rank = max(1, int(round((pct / 100.0) * len(ordered) + 0.5)) - 1)
    return ordered[min(rank, len(ordered) - 1)]


p50 = percentile(latencies, 50) * 1000
p95 = percentile(latencies, 95) * 1000
p99 = percentile(latencies, 99) * 1000
print(
    f"[kind-load-test] 完成：requests={total} 2xx={total_ok} non2xx={total_non2xx} "
    f"errors={total_errors} rps={rps:.2f} "
    f"latency_ms[p50={p50:.2f} p95={p95:.2f} p99={p99:.2f}] elapsed={elapsed:.2f}s",
    flush=True,
)
if status_counts:
    print(
        "[kind-load-test] 状态码：" + " ".join(f"{code}={count}" for code, count in sorted(status_counts.items())),
        flush=True,
    )
if error_counts:
    print(
        "[kind-load-test] 传输错误：" + " ".join(f"{kind}={count}" for kind, count in error_counts.most_common()),
        flush=True,
    )
sys.exit(0 if total_non2xx == 0 and total_errors == 0 and total > 0 else 1)
PY
