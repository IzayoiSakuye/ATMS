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

打开 http://localhost:5173/。可通过 `npm run dev -- --port 5174` 调整前端端口。

- 首页提供登录和「注册账号」入口；队员自助注册填写用户名、昵称、入学年份和密码，邮箱选填，注册成功后返回登录。
- 登录后展示「我的账号」，可查看本人身份、修改密码和退出登录。临时密码登录会优先进入首次改密，原密码填写当前临时密码；改密成功后使用新密码重新登录。忘记密码请联系管理员重置。
- 管理员和超级管理员登录且无需首次改密时，可进入「重置临时密码」，填写目标用户 ID 和临时密码；最终权限由服务端判断。
- 会话仅保存在内存，刷新页面需重新登录；会话过期、本人改密成功或退出后清理当前会话并返回登录。

本地联调时，先准备实现 [认证契约](../docs/api.md#2-auth-认证模块) 的 Java 服务，再启动上述 Vite 开发服务器。浏览器请求同源 `/api/v1/auth/*`，Vite 默认转发至 `http://127.0.0.1:8080`，保留 `/api/v1` 前缀；服务地址不同时，修改 `src/config/index.ts` 的 `devProxyTarget` 并重启 Vite。受保护请求由前端自动附加 `Authorization: Bearer` 请求头，无需手动保存 Token。

后端尚未就绪时，可将 `devProxyTarget` 指向自行准备的本地受控 Mock 服务，按契约返回 JSON 信封、错误码及退出接口的 HTTP 204 空响应，验证注册 → 登录 → 本人身份 → 改密后重新登录 → 退出，以及管理员重置后的首次改密流程。仓库未提供可直接启动的 Mock 脚本；已有 Mock 流程记录不代表 Java 实联通过，服务端角色层级和跨设备 Token 撤销仍待后端汇入后由 QA 验证。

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
