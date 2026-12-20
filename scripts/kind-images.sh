#!/usr/bin/env bash
#
# 构建 iBoot 服务镜像并装载进 Kind 集群，不依赖镜像仓库。
#
# 用法：
#   scripts/kind-images.sh                 # 构建并装载 iboot-gateway 与 iboot-system
#   scripts/kind-images.sh iboot-gateway   # 只构建指定模块
#
# 环境变量：
#   IBOOT_KIND_CLUSTER        集群名，默认 iboot
#   IBOOT_KIND_IMAGE_TAG      镜像 tag，默认 kind-<git 短 SHA>
#   IBOOT_REBUILD_BUILDER     设为 true 时强制重建共享 builder 镜像

set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
CLUSTER_NAME="${IBOOT_KIND_CLUSTER:-iboot}"
GENERATED_IMAGES="$ROOT/k8s/kind/generated-images.yaml"
BUILDER_IMAGE="iboot-backend-builder:local"

log() { printf '[kind-images] %s\n' "$*"; }
fail() { printf '[kind-images] 错误：%s\n' "$*" >&2; exit 1; }

command -v docker >/dev/null 2>&1 || fail "缺少 docker"
command -v kind >/dev/null 2>&1 || fail "缺少 kind"

ALL_MODULES=(iboot-system iboot-gateway iboot-auth iboot-ai iboot-file iboot-notify iboot-job iboot-workflow iboot-monitor iboot-ops iboot-portal)

if [ "$#" -gt 0 ]; then
    MODULES=("$@")
else
    MODULES=("${ALL_MODULES[@]}")
fi

for module in "${MODULES[@]}"; do
    [ -d "$ROOT/$module" ] || fail "未知模块：$module（目录 $ROOT/$module 不存在）"
    if [ "$module" = "iboot-portal" ]; then
        [ -f "$ROOT/iboot-portal/Dockerfile" ] || fail "模块 $module 缺少 Dockerfile"
    else
        [ -f "$ROOT/$module/script/run-java.sh" ] || fail "模块 $module 缺少 script/run-java.sh"
    fi
done

# 仅在目标集群存在时继续，避免构建完成后才发现无法装载。
if ! kind get clusters 2>/dev/null | grep -qx "$CLUSTER_NAME"; then
    fail "Kind 集群 $CLUSTER_NAME 不存在，请先执行 scripts/kind-cluster.sh up"
fi

TAG="${IBOOT_KIND_IMAGE_TAG:-kind-$(git -C "$ROOT" rev-parse --short HEAD)}"

if [ "${IBOOT_REBUILD_BUILDER:-false}" = "true" ] || ! docker image inspect "$BUILDER_IMAGE" >/dev/null 2>&1; then
    log "构建共享 builder 镜像 $BUILDER_IMAGE"
    docker build -f "$ROOT/docker/Dockerfile.backend-builder" -t "$BUILDER_IMAGE" "$ROOT" >/dev/null
else
    log "复用共享 builder 镜像 $BUILDER_IMAGE（IBOOT_REBUILD_BUILDER=true 可重建）"
fi

declare -A PORTS=(
    [iboot-gateway]=8088 [iboot-system]=8080 [iboot-auth]=8083 [iboot-ai]=8081
    [iboot-file]=8082 [iboot-notify]=8084 [iboot-job]=8085 [iboot-workflow]=8086
    [iboot-monitor]=8087 [iboot-ops]=8089
)

for module in "${MODULES[@]}"; do
    port="${PORTS[$module]:-8080}"
    image="${module}:${TAG}"
    log "构建镜像 $image"
    if [ "$module" = "iboot-portal" ]; then
        build_ok=0
        docker build -f "$ROOT/iboot-portal/Dockerfile" \
            --build-arg "VITE_OIDC_ISSUER=https://localhost" \
            -t "$image" "$ROOT/iboot-portal" >/dev/null 2>&1 || build_ok=$?
    else
        build_ok=0
        docker build -f "$ROOT/docker/Dockerfile.backend" \
            --build-arg "MODULE=$module" --build-arg "PORT=$port" \
            -t "$image" "$ROOT" >/dev/null 2>&1 || build_ok=$?
    fi
    if [ "$build_ok" -ne 0 ]; then
        fail "镜像构建失败：模块 $module，镜像 $image"
    fi
    log "装载镜像 $image 到 Kind 集群 $CLUSTER_NAME"
    while IFS= read -r node; do
        [ -n "$node" ] || continue
        docker save "$image" | docker exec -i "$node" ctr -n k8s.io images import --digests - >/dev/null
    done < <(kind get nodes --name "$CLUSTER_NAME")
done

# 记录本次构建的 tag（保留未重建模块的旧记录），供 helmfile 合并到服务 values。
mkdir -p "$(dirname "$GENERATED_IMAGES")"
python3 - "$GENERATED_IMAGES" "$TAG" "${MODULES[@]}" <<'PY'
import pathlib, sys
path = pathlib.Path(sys.argv[1])
tag = sys.argv[2]
modules = sys.argv[3:]
existing = {}
if path.is_file():
    for line in path.read_text(encoding="utf-8").splitlines():
        if line.startswith("  ") and ":" in line:
            key, value = line.strip().split(":", 1)
            existing[key.strip()] = value.strip().strip('"')
for module in modules:
    existing[module] = tag
lines = ["# 由 scripts/kind-images.sh 生成，请勿手工编辑或提交。", "imageTags:"]
for key in sorted(existing):
    lines.append(f"  {key}: {existing[key]}")
path.write_text("\n".join(lines) + "\n", encoding="utf-8")
PY

log "完成：tag=$TAG，已写入 $GENERATED_IMAGES"
