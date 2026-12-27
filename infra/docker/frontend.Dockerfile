# syntax=docker/dockerfile:1
# 基金事件看板前端镜像（多阶段构建：Node 构建 → Nginx 提供静态资源）
#
# 构建上下文必须是【仓库根目录】，不是 infra/：
#   docker build -f infra/docker/frontend.Dockerfile -t fund-frontend:local .
#
# 构建说明：
#   - 使用 .env.production（VITE_ENABLE_SIMULATOR=false），生产产物不包含 /simulator 模拟页；
#   - 仅拷贝构建所需文件，避免把宿主机 node_modules/dist 带入构建上下文（无需根目录 .dockerignore）；
#   - vue-tsc 会对 tests/ 做类型检查，因此需要拷贝 frontend/tests。
#
# 运行说明：
#   - 默认拷贝 infra/nginx/nginx.conf，其 upstream 指向 127.0.0.1:8081/8082（适合 nginx 与后端同机/同 Pod）；
#     若 nginx 在独立容器中，请把 upstream 改为可解析的后端服务名或 host.docker.internal，并挂载自定义配置：
#       docker run --rm -p 80:80 -v $PWD/infra/nginx/nginx.conf:/etc/nginx/nginx.conf:ro fund-frontend:local
#   - 后端服务地址不在 127.0.0.1 时，请复制 nginx.conf 修改 upstream 后挂载（-v <自定义conf>:/etc/nginx/nginx.conf:ro）。
#
# 注意：本次交付环境 Docker daemon 未运行，未实际 docker build 验证。

# ---------- 构建阶段 ----------
FROM node:22-alpine AS build
WORKDIR /workspace

# 先安装依赖（利用层缓存）；package-lock.json 必须与 package.json 同步
COPY frontend/package.json frontend/package-lock.json ./
RUN npm ci --no-audit --no-fund

# 拷贝类型检查/构建所需文件（不含 node_modules、dist、tests 产物）
COPY frontend/index.html frontend/vite.config.ts frontend/tsconfig.json frontend/tsconfig.node.json frontend/env.d.ts ./
COPY frontend/.env.production frontend/.env.development ./
COPY frontend/src ./src
COPY frontend/tests ./tests

# 生产构建：vue-tsc 类型检查 + vite build → /workspace/dist（不含模拟器路由）
RUN npm run build

# ---------- 运行阶段 ----------
FROM nginx:1.27-alpine AS runtime

# 参考反代配置（upstream 指向 127.0.0.1:8081/8082 时适用于同机/同 Pod；独立容器部署请挂载修改后的 conf）
COPY infra/nginx/nginx.conf /etc/nginx/nginx.conf
# 静态资源（frontend/dist 构建产物）
COPY --from=build /workspace/dist /usr/share/nginx/html

EXPOSE 80
# nginx 官方镜像默认入口以 root 启动 master 并降权 worker；无需额外 CMD
