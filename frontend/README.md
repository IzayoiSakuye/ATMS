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
- 队员（MEMBER）、管理员（ADMIN）和超级管理员（SUPER_ADMIN）正常登录后均进入 `/me`「个人主页」，可查看本人身份、修改密码和退出登录。个人记录的出勤栏提供「我的考勤」入口，训练和比赛仍显示暂无数据；个人主页尚无出勤统计摘要，不应据其空态判断考勤记录是否存在。
- 管理员和超级管理员无需首次改密，且已通过本人身份接口确认角色后，可点击「进入后台」前往 `/admin/users`「用户管理」，再通过「返回个人主页」回到 `/me`。用户表当前为空态，提示「用户列表尚未接入，暂无用户可显示」。既有的「重置临时密码」入口已移到后台，填写目标用户 ID 和临时密码；最终权限由服务端判断。
- 完成本人身份确认且无需首次改密的账号，可从 `/me` 的「我的考勤」进入 `/attendance`，按上海日期查看本人参与的场次、签到、登记请假及查看本人考勤记录和请假登记。列表和记录已接入考勤接口，空态仅表示当前日期或当前页无对应记录。管理员如被列入参与名单，也可从此入口签到。
- 管理员和超级管理员从 `/admin/users` 点击「考勤管理」进入 `/admin/attendance`，可按日期和状态筛选场次、创建场次、查看参与明细、提前结束或取消场次，并逐笔修正记录；点击「返回用户管理」回到 `/admin/users`。
- 临时密码登录后，在 `/me` 优先显示首次改密表单，原密码填写当前临时密码；此时不能进入「我的考勤」或后台。改密成功后返回 `/login`，使用新密码重新登录。忘记密码请联系管理员重置。
- 会话仅保存在内存，刷新页面需重新登录；会话过期、本人改密成功或退出后清理当前会话并返回 `/login`。退出请求失败也会清理本地会话，并提示服务端退出结果未确认。
- 未登录访问 `/me`、`/attendance`、`/admin/users` 或 `/admin/attendance` 会返回 `/login`；已登录队员访问任一后台路由会回到 `/me`。身份尚未确认或仍需首次改密时，访问考勤页或后台也会回到 `/me`。业务请求返回 HTTP 401 或 `ACCOUNT_INACTIVE` 时清理会话；返回 `PASSWORD_CHANGE_REQUIRED` 时回到 `/me` 完成首次改密。

本地联调时，先按[根目录启动说明](../README.md#用-docker-构建并启动后端)启动同一 `feat/attendance` 分支的 Java 服务及 MySQL，应用启动时由 Flyway 执行 V2 考勤迁移，再启动上述 Vite 开发服务器。签到必须连接该分支实际实现的 Java 服务，仅启动前端无法完成签到。接口依据为[认证契约](../docs/api.md#2-auth-认证模块)和[考勤契约第 7 节](../docs/api.md#7-attendance-考勤模块)。浏览器请求同源 `/api/v1/auth/*`、`/api/v1/attendance-sessions*`、`/api/v1/attendance-leaves`、`/api/v1/attendance-records/*` 及 `/api/v1/users/{user_id}/attendance-*`，Vite 默认转发至 `http://127.0.0.1:8080`，保留 `/api/v1` 前缀；服务地址不同时，修改 `src/config/index.ts` 的 `devProxyTarget` 并重启 Vite。受保护请求由前端自动附加 `Authorization: Bearer` 请求头，无需手动保存 Token。

需要隔离后端验证前端动线时，可将 `devProxyTarget` 指向自行准备的本地受控 Mock 服务，按契约返回 JSON 信封、错误码及退出接口的 HTTP 204 空响应，验证以下动线。仓库未提供可直接启动的 Mock 脚本；已有 Mock 流程记录不代表 Java 实联通过，服务端角色层级和跨设备 Token 撤销的实际表现须通过真实后端联验确认。

### 本地验证动线

使用上述 Vite 开发服务器和 Java 服务或受控 Mock，分别验证：

1. 队员注册后返回 `/login`；队员、管理员和超级管理员正常登录后地址均为 `/me`，显示本人身份、「我的考勤」入口以及暂无训练、比赛数据的提示。
2. 两类管理员点击「进入后台」到达 `/admin/users`，看到用户表空态和重置表单；点击「返回个人主页」回到 `/me`。队员没有后台入口，手动访问 `/admin/users` 也会回到 `/me`。
3. 管理员在后台重置授权目标的临时密码；目标账号登录后在 `/me` 先改密，再用新密码重新登录。本人主动改密后同样需要重新登录。
4. 已登录时用页面链接及浏览器前进、后退切换路由；刷新 `/me`、`/attendance`、`/admin/users` 或 `/admin/attendance` 后因内存会话丢失回到 `/login`。未登录直接打开这些地址也应回到 `/login`。
5. 退出或会话过期后回到 `/login`；退出请求失败时仍清理本地会话，并显示服务端退出结果未确认的提示。

### 考勤联验场景

使用同一分支的真实 Java 服务验证以下场景；受控 Mock 仅用于前端动线检查。时间选择和显示均按 `Asia/Shanghai`，签到结果以服务端时间为准。

1. 管理员从「进入后台」→「考勤管理」创建场次，填写名称、开始和截止时间，可选迟到时间与说明。参与范围可选全体有效队员（默认不含管理员），或输入逗号／空白分隔的用户 ID；创建后列表切到场次所属日期。检查非法时间和无效用户的错误提示。
2. 队员从「我的考勤」按日期查看本人场次并翻页；在有效时间签到，核对正常／迟到结果及签到时间。尚未开始、已截止或已取消的场次不提供签到入口；请求期间防重复提交，成功后入口消失。重复签到接口应返回首次有效结果，边界时刻与状态竞争以服务端响应为准。
3. 登记同一上海日期的请假并填写理由，通过「查看本人记录」切换考勤记录／请假登记核对。同日同理由重试不新增，同日不同理由显示冲突。同日安排两场，一场先签到、另一场未签到，结案后应分别保留出勤和记为请假；登记请假后仍可在有效时段签到。
4. 管理员按日期、状态筛选并翻页，在「参与明细」核对固定参与名单；分别确认提前结束和取消操作。结束后停止签到并结算未签到记录，取消后保留记录与取消标记。逐笔修正时必须填写原因；正常／迟到须填符合场次规则的实际签到时间，缺勤／请假仅在已结案场次可选并清空签到时间，取消场次不可修正。修正不改变按日请假登记。
5. 检查加载、无场次／无记录、接口失败与重试反馈；失败不得显示成功或伪造记录。队员不能进入 `/admin/attendance`；临时密码账号不能进入两个考勤页面；会话失效或被要求首次改密后回到相应入口。在窄屏完成签到、请假、记录查询，并检查弹窗键盘焦点与关闭行为。

这些步骤是本地验证清单，不代表本次文档提交已完成 Java 实联或生产部署验证。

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

- 对 `/me`、`/attendance`、`/admin/users`、`/admin/attendance`、`/login`、`/register` 等前端页面路由，将直接访问和刷新请求回退到 `index.html`，再由前端路由及会话守卫决定显示内容；构建生成的静态资源按真实文件提供。
- 同源 `/api/v1` 请求仍转发给 Java 服务，保留 `/api/v1` 前缀及查询参数，不能将接口请求回退到 `index.html`。Vite 的 `server.proxy` 仅用于本地开发，构建产物不包含该代理能力。

仓库当前只提供 Vite 本地验证方式，未提供生产静态服务器或反向代理配置。以上是部署所需条件，真实生产反代尚未实测。部署后需分别检查前端深层路由直接访问、刷新，以及 `/api/v1` 的 JSON／HTTP 204 响应是否正确；页面成功回退后，内存会话仍会因刷新丢失并要求重新登录。
