#
#    Copyright 2023 the original author, Lam Tong
#
#    Licensed under the Apache License, Version 2.0 (the "License");
#    you may not use this file except in compliance with the License.
#    You may obtain a copy of the License at
#
#          http://www.apache.org/licenses/LICENSE-2.0
#
#    Unless required by applicable law or agreed to in writing, software
#    distributed under the License is distributed on an "AS IS" BASIS,
#    WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
#    See the License for the specific language governing permissions and
#    limitations under the License.
#


# 构建阶段：使用国内 npm 镜像，不依赖宿主机 cnpm。
# 上下文中的 .env 会被 Vite 读取，因此必须保留（见 .dockerignore）。
FROM node:22.23.5-bookworm-slim AS build

# 公开来源在构建期注入；进程环境变量优先于构建上下文中的 .env。
# 宿主机开发直接使用 .env（https://localhost:5173），Docker 默认走门户 443。
ARG VITE_OIDC_ISSUER=https://localhost
ENV VITE_OIDC_ISSUER=${VITE_OIDC_ISSUER}

WORKDIR /app

COPY package.json ./
RUN --mount=type=cache,target=/root/.npm \
    npm install --registry=https://registry.npmmirror.com

COPY . .
RUN npm run build

# 生产运行阶段
FROM nginx:1.30.6-alpine3.24 AS production

# 设置时区
ENV TZ=Asia/Shanghai
# 与后端镜像保持同一非 root 身份（UID/GID 999），并准备非特权运行所需的可写目录。
RUN ln -snf /usr/share/zoneinfo/$TZ /etc/localtime && echo $TZ > /etc/timezone \
 && sed -i 's/^ping:x:999:/app:x:999:/' /etc/group \
 && adduser -u 999 -S -G app -H -D app \
 && mkdir -p /var/cache/nginx /var/log/nginx /etc/nginx/certs \
 && chown -R app:app /var/cache/nginx /var/log/nginx /etc/nginx/certs

# 复制构建产物到 nginx html 目录
COPY --from=build /app/dist/ /usr/share/nginx/html/

# 复制 nginx 配置
COPY nginx.conf /etc/nginx/nginx.conf

# 容器内只监听非特权端口：8080 只做 HTTPS 重定向，8443 提供页面与 API
EXPOSE 8080 8443

USER 999:999

# 启动 nginx
CMD ["nginx", "-g", "daemon off;"]
