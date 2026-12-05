#!/usr/bin/env bash
# JVM 信任库回归：本地 CA 与公共根证书共存、公网 TLS 可用、不信任任意证书。
#
# 前置：本地证书已生成（scripts/tls-init.sh）。
# 环境变量：IBOOT_TLS_CERT_DIR / IBOOT_TRUSTSTORE_CACERTS / REG_TRUSTSTORE_HOST
# （默认 dashscope.aliyuncs.com:443）。公网不可达时该用例输出 SKIP，不记为通过。
#
# 脚本先备份现有 truststore.p12，重建后校验；校验失败会恢复备份。

set -uo pipefail

HERE="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
REPO_ROOT="$(cd "$HERE/../.." && pwd)"
# shellcheck source=lib.sh
. "$HERE/lib.sh"

CERT_DIR="${IBOOT_TLS_CERT_DIR:-$REPO_ROOT/docker/certs}"
TRUSTSTORE="$CERT_DIR/truststore.p12"
PUBLIC_HOST="${REG_TRUSTSTORE_HOST:-dashscope.aliyuncs.com}"
PUBLIC_PORT="${REG_TRUSTSTORE_PORT:-443}"
JAVA_CMD="${JAVA:-java}"
TMP="$(mktemp -d)"
BACKUP="$TMP/truststore.backup.p12"
HAD_STORE=0
SUCCESS=0
SKIPPED=0

cleanup() {
    if [ "$SUCCESS" -ne 1 ] && [ -f "$BACKUP" ]; then
        if [ "$HAD_STORE" -eq 1 ]; then
            cp -f "$BACKUP" "$TRUSTSTORE"
            printf '已恢复原信任库：%s\n' "$TRUSTSTORE"
        else
            rm -f "$TRUSTSTORE"
        fi
    fi
    rm -rf "$TMP"
}
trap cleanup EXIT

skip() { SKIPPED=$((SKIPPED + 1)); printf '  [SKIP] %s\n' "$*"; }

reg_log "== 1. 重建合并信任库 =="
if [ ! -f "$CERT_DIR/ca/rootCA.pem" ]; then
    reg_die "本地 CA 不存在：$CERT_DIR/ca/rootCA.pem（先执行 scripts/tls-init.sh）"
fi
if [ -f "$TRUSTSTORE" ]; then
    cp -f "$TRUSTSTORE" "$BACKUP"
    HAD_STORE=1
fi
if "$REPO_ROOT/scripts/tls-init.sh" --sync-only >"$TMP/tls-init.log" 2>&1; then
    reg_pass "tls-init.sh --sync-only 重建成功"
else
    cat "$TMP/tls-init.log" >&2
    reg_die "tls-init.sh --sync-only 失败"
fi

reg_log "== 2. 内容断言 =="
listing="$(keytool -list -keystore "$TRUSTSTORE" -storepass changeit 2>/dev/null || true)"
total="$(printf '%s\n' "$listing" | grep -c 'trustedCertEntry')"
local_ca="$(printf '%s\n' "$listing" | grep -c 'iboot-local-ca-')"
public_roots=$((total - local_ca))
if [ "$local_ca" -ge 1 ]; then
    reg_pass "信任库包含本地 CA：${local_ca} 张"
else
    reg_fail "信任库缺少 iboot-local-ca-* 条目"
fi
if [ "$public_roots" -ge 10 ]; then
    reg_pass "信任库包含公共根证书：${public_roots} 张"
else
    reg_fail "信任库公共根证书过少：${public_roots} 张（总条目 ${total}）"
fi

cat > "$TMP/TrustProbe.java" <<'JAVA'
import java.io.FileInputStream;
import java.io.InputStream;
import java.net.ConnectException;
import java.net.InetSocketAddress;
import java.net.SocketTimeoutException;
import java.net.UnknownHostException;
import java.security.KeyStore;
import java.security.cert.CertificateFactory;
import java.security.cert.X509Certificate;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.SSLSocketFactory;
import javax.net.ssl.TrustManager;
import javax.net.ssl.TrustManagerFactory;
import javax.net.ssl.X509TrustManager;

public class TrustProbe {
    public static void main(String[] args) throws Exception {
        if (args.length == 2 && "--verify-file".equals(args[0])) {
            verifyFile(args[1]);
        } else if (args.length == 3 && "connect".equals(args[0])) {
            connect(args[1], Integer.parseInt(args[2]));
        } else {
            System.err.println("usage: TrustProbe connect <host> <port> | --verify-file <pem>");
            System.exit(64);
        }
    }

    private static X509TrustManager defaultTrustManager() throws Exception {
        TrustManagerFactory factory = TrustManagerFactory.getInstance(
                TrustManagerFactory.getDefaultAlgorithm());
        factory.init((KeyStore) null);
        for (TrustManager manager : factory.getTrustManagers()) {
            if (manager instanceof X509TrustManager trustManager) {
                return trustManager;
            }
        }
        throw new IllegalStateException("没有可用的 X509TrustManager");
    }

    private static void verifyFile(String path) throws Exception {
        X509Certificate certificate;
        try (InputStream in = new FileInputStream(path)) {
            certificate = (X509Certificate) CertificateFactory.getInstance("X.509")
                    .generateCertificate(in);
        }
        defaultTrustManager().checkServerTrusted(new X509Certificate[]{certificate}, "RSA");
        System.out.println("TRUSTED");
    }

    private static void connect(String host, int port) {
        try (SSLSocket socket = (SSLSocket) SSLSocketFactory.getDefault().createSocket()) {
            socket.connect(new InetSocketAddress(host, port), 8000);
            socket.setSoTimeout(8000);
            socket.startHandshake();
            System.out.println("OK " + socket.getSession().getProtocol());
        } catch (UnknownHostException | ConnectException | SocketTimeoutException e) {
            System.out.println("SKIP " + e);
            System.exit(3);
        } catch (Exception e) {
            e.printStackTrace();
            System.exit(2);
        }
    }
}
JAVA

java_trust_props=(
    "-Djavax.net.ssl.trustStore=$TRUSTSTORE"
    "-Djavax.net.ssl.trustStorePassword=changeit"
    "-Djavax.net.ssl.trustStoreType=PKCS12"
)

reg_log "== 3. 公网端点 TLS 握手 =="
if ! command -v "$JAVA_CMD" >/dev/null 2>&1; then
    skip "未找到 java，跳过公网 TLS 用例"
else
    "$JAVA_CMD" "${java_trust_props[@]}" "$TMP/TrustProbe.java" \
        connect "$PUBLIC_HOST" "$PUBLIC_PORT" >"$TMP/public.log" 2>&1
    code=$?
    if [ "$code" -eq 0 ]; then
        reg_pass "使用合并信任库握手成功：$(cat "$TMP/public.log")"
    elif [ "$code" -eq 3 ]; then
        skip "公网不可达（无网络或需代理），未验证 ${PUBLIC_HOST}:${PUBLIC_PORT}：$(cat "$TMP/public.log")"
    else
        reg_fail "公网 TLS 握手失败（信任库未合并公共根证书？）：$(tail -3 "$TMP/public.log")"
    fi
fi

reg_log "== 4. 不信任任意证书 =="
if ! command -v "$JAVA_CMD" >/dev/null 2>&1; then
    skip "未找到 java，跳过自签名证书用例"
else
    if keytool -genkeypair -noprompt -alias untrusted \
        -keyalg RSA -keysize 2048 -validity 1 \
        -dname "CN=untrusted.iboot.local" \
        -keystore "$TMP/untrusted.p12" -storetype PKCS12 \
        -storepass changeit -keypass changeit >/dev/null 2>&1 \
        && keytool -exportcert -rfc -alias untrusted \
            -keystore "$TMP/untrusted.p12" -storepass changeit \
            -file "$TMP/untrusted.pem" >/dev/null 2>&1; then
        "$JAVA_CMD" "${java_trust_props[@]}" "$TMP/TrustProbe.java" \
            --verify-file "$TMP/untrusted.pem" >"$TMP/untrusted.log" 2>&1
        code=$?
        if [ "$code" -ne 0 ]; then
            reg_pass "自签名证书仍被拒绝（未启用 trust-all）"
        else
            reg_fail "自签名证书被信任库接受：$(cat "$TMP/untrusted.log")"
        fi
    else
        reg_fail "自签名测试证书生成失败"
    fi
fi

reg_log "== 5. 汇总 =="
[ "$SKIPPED" -eq 0 ] || reg_log "有 ${SKIPPED} 项因环境原因跳过，未计为通过"
reg_summary
status=$?
[ "$status" -eq 0 ] && SUCCESS=1
exit "$status"
