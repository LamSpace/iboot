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

if [ "$#" -gt 0 ]; then
    MODULES=("$@")
else
    MODULES=(iboot-gateway iboot-system)
fi

for module in "${MODULES[@]}"; do
    [ -d "$ROOT/$module" ] || fail "未知模块：$module（目录 $ROOT/$module 不存在）"
    [ -f "$ROOT/$module/script/run-java.sh" ] || fail "模块 $module 缺少 script/run-java.sh"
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

declare -A PORTS=([iboot-gateway]=8088 [iboot-system]=8080)

for module in "${MODULES[@]}"; do
    port="${PORTS[$module]:-8080}"
    image="${module}:${TAG}"
    log "构建镜像 $image"
    if ! docker build -f "$ROOT/docker/Dockerfile.backend" \
        --build-arg "MODULE=$module" --build-arg "PORT=$port" \
        -t "$image" "$ROOT" >/dev/null; then
        fail "镜像构建失败：模块 $module，镜像 $image"
    fi
    log "装载镜像 $image 到 Kind 集群 $CLUSTER_NAME"
    while IFS= read -r node; do
        [ -n "$node" ] || continue
        docker save "$image" | docker exec -i "$node" ctr -n k8s.io images import --digests - >/dev/null
    done < <(kind get nodes --name "$CLUSTER_NAME")
done

# 记录本次构建的 tag，供 helmfile 合并到服务 values。
mkdir -p "$(dirname "$GENERATED_IMAGES")"
{
    echo "# 由 scripts/kind-images.sh 生成，请勿手工编辑或提交。"
    echo "imageTags:"
    for module in "${MODULES[@]}"; do
        printf '  %s: %s\n' "$module" "$TAG"
    done
} > "$GENERATED_IMAGES"

log "完成：tag=$TAG，已写入 $GENERATED_IMAGES"
