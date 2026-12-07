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

打开 http://localhost:5173/，未登录时进入 `/login`。可通过 `npm run dev -- --port 5174` 调整前端端口。

- `/login` 提供登录和「注册账号」入口；`/register` 为队员自助注册页，填写用户名、昵称、入学年份和密码，邮箱选填，注册成功后返回登录。
- 队员（MEMBER）、管理员（ADMIN）和超级管理员（SUPER_ADMIN）正常登录后均进入 `/me`「个人主页」，可查看本人身份、修改密码和退出登录。个人记录中的出勤、训练和比赛目前均显示暂无数据，尚未接入业务记录。
- 管理员和超级管理员无需首次改密，且已通过本人身份接口确认角色后，可点击「进入后台」前往 `/admin/users`「用户管理」，再通过「返回个人主页」回到 `/me`。用户表当前为空态，提示「用户列表尚未接入，暂无用户可显示」。既有的「重置临时密码」入口已移到后台，填写目标用户 ID 和临时密码；最终权限由服务端判断。
- 临时密码登录后，在 `/me` 优先显示首次改密表单，原密码填写当前临时密码；此时不能进入后台。改密成功后返回 `/login`，使用新密码重新登录。忘记密码请联系管理员重置。
- 会话仅保存在内存，刷新页面需重新登录；会话过期、本人改密成功或退出后清理当前会话并返回 `/login`。退出请求失败也会清理本地会话，并提示服务端退出结果未确认。
- 未登录访问 `/me` 或 `/admin/users` 会返回 `/login`；已登录队员访问 `/admin/users` 会回到 `/me`。

本地联调时，先准备实现 [认证契约](../docs/api.md#2-auth-认证模块) 的 Java 服务，再启动上述 Vite 开发服务器。浏览器请求同源 `/api/v1/auth/*`，Vite 默认转发至 `http://127.0.0.1:8080`，保留 `/api/v1` 前缀；服务地址不同时，修改 `src/config/index.ts` 的 `devProxyTarget` 并重启 Vite。受保护请求由前端自动附加 `Authorization: Bearer` 请求头，无需手动保存 Token。

需要隔离后端验证前端动线时，可将 `devProxyTarget` 指向自行准备的本地受控 Mock 服务，按契约返回 JSON 信封、错误码及退出接口的 HTTP 204 空响应，验证以下动线。仓库未提供可直接启动的 Mock 脚本；已有 Mock 流程记录不代表 Java 实联通过，服务端角色层级和跨设备 Token 撤销的实际表现须通过真实后端联验确认。

### 本地验证动线

使用上述 Vite 开发服务器和 Java 服务或受控 Mock，分别验证：

1. 队员注册后返回 `/login`；队员、管理员和超级管理员正常登录后地址均为 `/me`，显示本人身份和暂无数据的个人记录。
2. 两类管理员点击「进入后台」到达 `/admin/users`，看到用户表空态和重置表单；点击「返回个人主页」回到 `/me`。队员没有后台入口，手动访问 `/admin/users` 也会回到 `/me`。
3. 管理员在后台重置授权目标的临时密码；目标账号登录后在 `/me` 先改密，再用新密码重新登录。本人主动改密后同样需要重新登录。
4. 已登录时用页面链接及浏览器前进、后退切换路由；刷新 `/me` 或 `/admin/users` 后因内存会话丢失回到 `/login`。未登录直接打开这两个地址也应回到 `/login`。
5. 退出或会话过期后回到 `/login`；退出请求失败时仍清理本地会话，并显示服务端退出结果未确认的提示。

这些步骤用于本地验证，不代表已完成生产部署验证。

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

## 静态部署条件

前端使用 Vue Router 的 `createWebHistory`，构建产物在 `frontend/dist/`。生产静态服务器需同时满足：

- 对 `/me`、`/admin/users`、`/login`、`/register` 等前端页面路由，将直接访问和刷新请求回退到 `index.html`，再由前端路由及会话守卫决定显示内容；构建生成的静态资源按真实文件提供。
- 同源 `/api/v1` 请求仍转发给 Java 服务，保留 `/api/v1` 前缀及查询参数，不能将接口请求回退到 `index.html`。Vite 的 `server.proxy` 仅用于本地开发，构建产物不包含该代理能力。

仓库当前只提供 Vite 本地验证方式，未提供生产静态服务器或反向代理配置。以上是部署所需条件，真实生产反代尚未实测。部署后需分别检查前端深层路由直接访问、刷新，以及 `/api/v1` 的 JSON／HTTP 204 响应是否正确；页面成功回退后，内存会话仍会因刷新丢失并要求重新登录。
