# syntax=docker/dockerfile:1
# 前端镜像：构建产物交给 nginx，同源托管 SPA 并反代 /api（因此生产无需 CORS）。

FROM node:22-alpine AS build
WORKDIR /workspace

# 依赖层单独缓存：只有 lockfile 变化才重装
COPY package.json package-lock.json ./
RUN npm ci --no-audit --no-fund

COPY . .
# vue-tsc 类型检查在构建里跑一次（CI 也会跑，这里是最后一道闸）
RUN npm run build

FROM nginx:1.27-alpine AS runtime
COPY nginx.conf /etc/nginx/conf.d/default.conf
COPY --from=build /workspace/dist /usr/share/nginx/html

EXPOSE 80
HEALTHCHECK --interval=15s --timeout=3s --start-period=10s --retries=5 \
  CMD wget -qO- http://127.0.0.1/healthz | grep -q ok

ENTRYPOINT ["nginx", "-g", "daemon off;"]
