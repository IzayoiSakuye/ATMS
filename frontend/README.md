# ATMS 前端

Vue 3 + TypeScript + Vite，使用 Node.js 24.23.0 和 npm 11.21.3。版本由 `.nvmrc` 和 `package.json` 记录，依赖按 `package-lock.json` 安装。

## 本地启动

在仓库根目录执行：

```bash
cd frontend
nvm use
npm ci
npm run dev
```

打开 http://localhost:5173/。首页展示登录入口，认证提交待接入。可通过 `npm run dev -- --port 5174` 调整前端端口。

## 使用 Docker 构建

从仓库根目录执行。生成的静态文件位于 `frontend/dist/`。

```bash
docker run --rm --user "$(id -u):$(id -g)" \
  --mount "type=bind,source=$PWD/frontend,target=/app" --workdir /app \
  node:24.23.0-bookworm-slim \
  sh -ec 'npm ci --cache /tmp/npm-cache && npm run typecheck && npm run build'
```

如需在没有宿主机 Node 的环境启动开发服务器，在 Linux 上将上面的命令改为：

```bash
docker run --rm --network host --user "$(id -u):$(id -g)" \
  --mount "type=bind,source=$PWD/frontend,target=/app" --workdir /app \
  node:24.23.0-bookworm-slim \
  sh -ec 'npm ci --cache /tmp/npm-cache && npm run dev'
```

## API 配置

- `src/config/index.ts` 集中定义 `apiBaseUrl`（同源前缀 `/api/v1`）、`requestTimeoutMs`（默认 10 秒）和 `devProxyTarget`（本地默认 `http://127.0.0.1:8080`）。如 Java 服务监听其他端口，修改 `devProxyTarget` 并重启 Vite。
- `vite.config.ts` 将匹配 `/api/v1` 的开发请求转发给目标，保留前缀和查询参数。生产环境由同源反向代理保留此前缀。
- `src/api/request.ts` 为 JSON 接口提供通用请求函数。调用路径从资源开始，例如 `/auth/me`。成功时返回信封中的 `data`，HTTP 204 返回 `undefined`。失败抛出 `ApiError`，调用者可按 `code` 和 `status` 处理。
