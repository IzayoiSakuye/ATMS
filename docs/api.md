# ACM 集训队管理系统 API 接口文档

## 1. 全局规范

### 1.1 Base URL

统一 `/api/v1`，以下接口标题和 URL 均使用完整路由。HTTP JSON 请求使用 `Content-Type: application/json`，GET 请求仅使用路径和查询参数，不使用请求体。路径不带末尾斜杠。HTTPS 部署，Nginx 反代保留前缀。

### 1.2 Authorization

`Authorization: Bearer <token>`。JWT 校验签名、算法白名单、exp、issuer、audience；从 sub 获取用户 ID，从 ver 校验用户表 token_ver（实际字段名以数据库文档为准）。每次鉴权查询当前账号状态、角色和 token_ver；JWT 不持久化。首版仅 Access Token，过期重新登录。登录和队员自助注册接口公开，现有 Compose 健康端点 `/actuator/health` 保持可用；其他接口默认需要认证。

| 权限            | 说明                          |
| ------------- | --------------------------- |
| PUBLIC        | 无需 JWT                      |
| AUTHENTICATED | 已认证、有效账号                    |
| SELF_OR_ADMIN | 资源所属本人或 ADMIN / SUPER_ADMIN |
| ADMIN         | ADMIN 或 SUPER_ADMIN         |
| SUPER_ADMIN   | 唯一超级管理员                     |

仅 SUPER_ADMIN 管理普通管理员角色；ADMIN 不得修改其他管理员或超级管理员的账号、密码、状态或绑定，SUPER_ADMIN 可管理 ADMIN/MEMBER。唯一超级管理员通过安全初始化创建，不可停用、退队或降级，不在代码或迁移脚本硬编码密码。所有本人操作取 JWT 身份；路径指定目标时必须验证资源归属。临时密码登录后，该账号的 Token 仅允许读取本人身份（auth/me）、修改本人密码和退出；访问其他受保护接口返回 HTTP 403 `PASSWORD_CHANGE_REQUIRED`。

### 1.3 Response 格式

```json
{
    "code": "SUCCESS",
    "message": "success",
    "data": {
        "id": "1001",
        "nickname": "Example"
    }
}
```

```json
{
    "code": "USER_NOT_FOUND",
    "message": "指定用户不存在",
    "data": null
}
```

所有 JSON 响应使用上述信封。后续各接口为减少重复仅展示 `data`，实际仍须包装；204 和文件下载除外。错误 data 为 null，前端依据 code 而非 message 分支。不得暴露异常堆栈、密码哈希、外部凭据。

### 1.4 HTTP 状态码

| HTTP | 含义                     |
| ---- | ---------------------- |
| 200  | 查询、更新、业务动作成功           |
| 201  | 创建资源（可提供 Location）     |
| 202  | 接受后台任务，不代表同步成功         |
| 204  | 成功无响应体                 |
| 400  | 请求参数非法                 |
| 401  | 认证失败                   |
| 403  | 权限或账号状态不允许             |
| 404  | 资源不存在                  |
| 409  | 唯一约束或状态冲突              |
| 422  | 参数有效，但首版能力或数据范围不支持     |
| 429  | 限流，可返回 Retry-After     |
| 500  | 未预期内部错误                |
| 502  | 上游服务或响应异常              |
| 503  | 本服务暂不可用或 Codeforces 限流 |
| 504  | 上游请求超时                 |

### 1.5 分页与字段类型

列表接口默认 `page=1&page_size=20`，page >= 1，page_size 为 1–100；越界页返回空 items，total 为筛选后总记录数。排序稳定，同值按内部 ID 排序；排序字段采用白名单。分页数据结构：

```json
{
    "items": [],
    "page": 1,
    "page_size": 20,
    "total": 0,
    "total_pages": 0
}
```

- JSON 使用 snake_case；所有内部 BIGINT ID 及外部标识使用字符串，计数、Rating、得分使用 JSON 数字，布尔值使用 boolean。
- 未知或不可获取的数据返回 null，空列表返回 []；0 表示确知为零。PATCH 未传字段表示不修改，显式 null 仅能清空允许为空的字段，拒绝未知字段和越权字段。
- 日期为 YYYY-MM-DD；时间为带时区 ISO 8601，如 2026-12-03T19:00:00+08:00。数据库时间统一按 UTC 解释/存储，统计日期按 Asia/Shanghai 划分，自然周从周一开始。
- 所有 start_date/end_date 使用左闭右开区间；日期区间须同时提供，start_date < end_date，默认最近 7 个已结束自然日，最多 366 天。历史记录可分页，不直接返回无限数组。
- 新密码建议至少 12 字符，BCrypt UTF-8 长度不得超过 72 字节，不截断、不记录；登录密码不做新密码长度规则以外的强度判断。用户名 1–64 字符，邮箱符合格式且不超过 255，昵称 1–64 字符。grade 为入学年份。

### 1.6 公共枚举

| 枚举               | 值                                                                                                                                      |
| ---------------- | -------------------------------------------------------------------------------------------------------------------------------------- |
| UserRole         | SUPER_ADMIN, ADMIN, MEMBER                                                                                                             |
| UserStatus       | ACTIVE, DISABLED, RETIRED                                                                                                              |
| OjPlatform       | CODEFORCES                                                                                                                             |
| SyncStatus       | PENDING, RUNNING, SUCCESS, FAILED                                                                                                      |
| BindingStatus    | ACTIVE, UNBOUND                                                                                                                        |
| StatisticSource | AUTO |
| Verdict          | ACCEPTED, WRONG_ANSWER, TIME_LIMIT_EXCEEDED, MEMORY_LIMIT_EXCEEDED, RUNTIME_ERROR, COMPILATION_ERROR, PENDING, PARTIAL, OTHER, UNKNOWN |
| ParticipantType  | OFFICIAL, VIRTUAL, PRACTICE, OUT_OF_COMPETITION, MANAGER, OTHER, UNKNOWN                                                               |
| ContestType      | CF, ICPC, IOI                                                                                                                          |
| SessionStatus    | SCHEDULED, ACTIVE, CLOSED, CANCELLED                                                                                                   |
| AttendanceStatus | PENDING, PRESENT, LATE, ABSENT, LEAVE                                                                                                  |

### 1.7 公共错误与接口描述

所有接口默认适用 INVALID_REQUEST、RATE_LIMITED、INTERNAL_ERROR、SERVICE_UNAVAILABLE；受保护接口另适用 UNAUTHORIZED、TOKEN_EXPIRED、TOKEN_REVOKED、ACCOUNT_INACTIVE、PASSWORD_CHANGE_REQUIRED（允许临时密码的接口除外）、FORBIDDEN。各接口下只列额外业务错误，完整映射见末尾。Req 中的字段若未注明可选则为必填。响应示例中的数组仅展示结构，不代表实际数据。

登录和注册均使用 60 秒固定窗口限流：每个服务实例按收到的客户端地址计数，两个入口独立计数，各有每窗口 100 次额度。同一窗口内，第 100 次请求仍进入正常业务处理，第 101 次及后续请求返回 HTTP 429 `RATE_LIMITED`（公共错误信封，data=null），可提供 `Retry-After`；新窗口恢复各入口的额度。

### 1.8 数据一致性

创建、更新必须由 Service 控制事务；唯一冲突转为 409。外部 HTTP 请求不放入长数据库事务。OJ 同步幂等，定时任务和手动入口共享 Service，不经内部 HTTP 自调用。禁止直接将数据库 Entity 作为响应。所有受保护的写接口检查账号及资源权限；公开注册仅创建固定角色和状态的队员。

## 2. Auth 认证模块

### POST /api/v1/auth/register

队员自助注册

- Method: `POST`
- URL: `/api/v1/auth/register`
- Authorization: `PUBLIC`，无需 Bearer Token
- Success: HTTP 201

#### Request

```json
{
    "username": "member01",
    "nickname": "Member A",
    "grade": 2025,
    "password": "example-password",
    "email": "member@example.com"
}
```

| 字段 | 必填 | 类型与约束 |
| --- | --- | --- |
| username | 是 | string，1–64 字符，遵循第 1.5 节公共规则，唯一 |
| nickname | 是 | string，1–64 字符 |
| grade | 是 | JSON 整数，入学年份，如 2025 |
| password | 是 | string，遵循第 1.5 节新密码规则；BCrypt UTF-8 长度不得超过 72 字节，不截断 |
| email | 否 | string 或 null；省略、null 或空字符串表示未填写，统一保存并返回 null；非空时格式合法、最多 255 字符且唯一 |

#### Response（data）

```json
{
    "id": "1001",
    "username": "member01",
    "nickname": "Member A",
    "email": "member@example.com",
    "grade": 2025,
    "team_id": null,
    "role": "MEMBER",
    "status": "ACTIVE",
    "must_change_password": false,
    "created_at": "2026-12-03T20:00:00+08:00",
    "updated_at": "2026-12-03T20:00:00+08:00"
}
```

#### 业务规则

1. 仅接收上述请求字段；缺少必填字段、字段类型错误、非法资料、未知字段或越权字段均拒绝。客户端即使传入默认值，也不得指定 role、status、must_change_password、token_ver、id、team_id 等服务端字段，返回 HTTP 400 `INVALID_REQUEST`。
2. 服务端生成 id，固定 role=MEMBER、status=ACTIVE、must_change_password=false，team_id=null。密码使用 BCrypt 哈希保存，不返回密码、哈希或内部 Token 版本。
3. 用户名及非空邮箱使用现有唯一约束；重复请求或并发注册不得创建重复账号。冲突分别映射为 `USERNAME_ALREADY_EXISTS`、`EMAIL_ALREADY_EXISTS`。
4. 成功响应遵循公共 JSON 信封，data 与 `GET /api/v1/auth/me` 的资料结构一致。注册不签发 Token；前端提示注册成功，使用 `POST /api/v1/auth/login` 取得 Token 后读取本人身份。本人选择的密码不触发临时密码强制修改。
5. 注册与登录均适用第 1.7 节公共限流。此入口不创建管理员；管理员开户仍使用第 3 节 `POST /api/v1/users`。

#### 错误响应（额外）

| HTTP | Code | Description |
| --- | --- | --- |
| 400 | `INVALID_REQUEST` | 必填字段缺失、资料格式或类型非法、未知字段或客户端指定服务端字段 |
| 400 | `INVALID_PASSWORD` | 密码不符合公共新密码规则 |
| 409 | `USERNAME_ALREADY_EXISTS` | 登录用户名重复 |
| 409 | `EMAIL_ALREADY_EXISTS` | 非空邮箱重复 |

限流使用公共错误 HTTP 429 `RATE_LIMITED`。

### POST /api/v1/auth/login

登录

- Method: `POST`
- URL: `/api/v1/auth/login`
- Authorization: `PUBLIC`
- Success: HTTP 200

#### Request

```json
{
    "username": "member01",
    "password": "example-password"
}
```

#### Response（data）

```json
{
    "user_id": "1001",
    "username": "member01",
    "role": "MEMBER",
    "access_token": "example.jwt.token",
    "token_type": "Bearer",
    "expires_in": 900,
    "expires_at": "2026-12-03T20:15:00+08:00",
    "must_change_password": false
}
```

#### 业务规则

1. BCrypt 验证密码；签发 15 分钟 JWT（有效期可配置），不返回密码哈希。
2. 失败时不区分用户名不存在和密码错误；适用第 1.7 节公共限流。
3. 前端根据角色与 must_change_password 决定跳转，不由 API 执行页面跳转。注册账号正常登录；管理员开户、管理员重置或安全初始化产生的临时密码账号必须先调用 PATCH /api/v1/auth/password 完成首次改密。

#### 错误响应（额外）

| HTTP | Code                  | Description |
| ---- | --------------------- | ----------- |
| 401  | `INVALID_CREDENTIALS` | 用户名或密码错误    |
| 403  | `ACCOUNT_INACTIVE`    | 用户账号不可用     |

### GET /api/v1/auth/me

当前身份

- Method: `GET`
- URL: `/api/v1/auth/me`
- Authorization: `AUTHENTICATED（允许临时密码）`
- Success: HTTP 200

#### Request

无参数。

#### Response（data）

```json
{
    "id": "1001",
    "username": "member01",
    "nickname": "Member A",
    "email": "member@example.com",
    "grade": 2025,
    "team_id": null,
    "role": "MEMBER",
    "status": "ACTIVE",
    "must_change_password": false,
    "created_at": "2026-12-01T10:00:00+08:00",
    "updated_at": "2026-12-01T10:00:00+08:00"
}
```

#### 业务规则

1. 从 JWT sub 获取本人 ID，不接收 username 或 user_id。
2. 返回当前用户身份和角色，不包含训练统计。

#### 错误响应（额外）

| HTTP | Code             | Description |
| ---- | ---------------- | ----------- |
| 404  | `USER_NOT_FOUND` | 用户不存在       |

### PATCH /api/v1/auth/password

修改本人密码

- Method: `PATCH`
- URL: `/api/v1/auth/password`
- Authorization: `AUTHENTICATED（允许临时密码）`
- Success: HTTP 200

#### Request

```json
{
    "old_password": "old-example-password",
    "new_password": "new-example-password"
}
```

#### Response（data）

```json
null
```

#### 业务规则

1. 所有角色均通过 JWT sub 确定本人，不接收目标 user_id；验证 old_password、新密码规则与不相同。首次改密时 old_password 填写当前临时密码；忘记密码应联系管理员，不通过此接口跳过原密码校验。
2. 同一事务更新 password_hash、token_ver + 1、must_change_password=false；并发改密使用条件更新或行锁。
3. 成功后所有旧 JWT 失效，客户端清理令牌并重新登录。

#### 错误响应（额外）

| HTTP | Code                     | Description |
| ---- | ------------------------ | ----------- |
| 400  | `OLD_PASSWORD_INCORRECT` | 原密码错误       |
| 400  | `INVALID_PASSWORD`       | 新密码不符合密码规则  |
| 400  | `PASSWORD_UNCHANGED`     | 新旧密码相同      |

### POST /api/v1/auth/reset-password

管理员重置密码

- Method: `POST`
- URL: `/api/v1/auth/reset-password`
- Authorization: `ADMIN`
- Success: HTTP 200

#### Request

```json
{
    "user_id": "1001",
    "temp_password": "example-temporary-password"
}
```

#### Response（data）

```json
null
```

#### 业务规则

1. 用于忘记密码后的管理员协助重置。ADMIN 仅可为其他 MEMBER 重置；SUPER_ADMIN 可为其他 ADMIN/MEMBER 重置。本人改密统一使用 PATCH /api/v1/auth/password；本人目标、越权目标均返回 HTTP 403 `FORBIDDEN`。
2. 校验 temp_password 符合公共新密码规则；同一事务更新目标密码哈希、token_ver + 1、must_change_password=true，使目标账号在所有设备上的旧 JWT 失效，不影响操作者及其他账号。
3. 临时密码由管理员通过可信渠道通知本人，不写入日志，不在响应中返回。目标使用临时密码重新登录时 must_change_password=true，仅可读取本人身份、修改本人密码和退出。成功改密后旧 Token 再次失效，使用新密码重新登录恢复正常权限。

#### 错误响应（额外）

| HTTP | Code                    | Description           |
| ---- | ----------------------- | --------------------- |
| 404  | `USER_NOT_FOUND`        | 用户不存在                 |
| 400  | `INVALID_PASSWORD`      | 新密码不符合密码规则            |
| 403  | `FORBIDDEN`             | 不允许重置本人或目标超出角色授权范围 |

### POST /api/v1/auth/logout

统一退出登录。

- Authorization: `AUTHENTICATED`，所有角色共用，允许尚未修改临时密码的账号退出。
- Request: 本人 Bearer JWT，无请求体。
- Success: HTTP 204，无响应体。

服务端验证 Token，从 `sub` 取得本人 ID，按 `ver` 有条件地递增该账号的 `token_ver`。此前为该账号签发的 Token 即失效，包含其他设备的 Token。以已失效 Token 重试时返回 HTTP 401 `TOKEN_REVOKED`；不得再次递增版本。

### Auth 验收场景

以下为接口契约验收要求，实际实现与执行结果由统一 Auth PR 验收确认。

| 场景 | 预期结果 |
| --- | --- |
| 无 Token 注册合法队员 | HTTP 201、公共信封；data 与 /auth/me 同形，固定 MEMBER/ACTIVE/must_change_password=false，不返回 Token；随后可登录 |
| email 省略、null 或空字符串 | 均可注册，响应 email=null，不因其他账号也未填邮箱而冲突 |
| 重复用户名或重复非空邮箱（含并发） | HTTP 409，分别为 USERNAME_ALREADY_EXISTS 或 EMAIL_ALREADY_EXISTS，不产生重复账号 |
| 提交 role（含 MEMBER）、status、must_change_password 或其他服务端字段 | HTTP 400 INVALID_REQUEST，不创建账号 |
| 缺少必填字段、非法类型/格式、密码超过 BCrypt 字节上限 | HTTP 400；密码规则错误为 INVALID_PASSWORD，其他非法输入为 INVALID_REQUEST |
| 同一实例、同一客户端地址在同一 60 秒固定窗口内，对登录或注册入口发送第 100 次请求 | 仍进入正常业务处理；响应由凭据、资料等业务校验决定，不因达到第 100 次而限流 |
| 上述入口在同一窗口内收到第 101 次及后续请求 | HTTP 429 RATE_LIMITED，公共错误信封，data=null |
| 同一实例、同一客户端地址的登录入口耗尽 100 次额度后，请求尚未使用的注册入口（反向也验证） | 另一入口仍有独立的 100 次额度，正常处理其第 100 次，第 101 次限流 |
| 某入口已限流后进入新的 60 秒固定窗口 | 该入口额度恢复，新窗口第 1 次请求进入正常业务处理 |
| 本人输入错误原密码，或尝试直接修改他人密码 | 错误原密码为 HTTP 400 OLD_PASSWORD_INCORRECT；本人接口不接受目标 user_id |
| ADMIN 重置 MEMBER、SUPER_ADMIN 重置 ADMIN/MEMBER | 重置成功；目标全部旧 Token 为 HTTP 401 TOKEN_REVOKED；管理员及其他账号的 Token 不受影响 |
| MEMBER 调用重置、ADMIN 重置其他管理员或超级管理员、管理员重置本人 | HTTP 403 FORBIDDEN |
| 管理员重置后以临时密码登录 | must_change_password=true；/auth/me、本人改密、退出可用，其他受保护接口为 HTTP 403 PASSWORD_CHANGE_REQUIRED |
| 临时密码完成首次改密 | must_change_password=false；原临时密码不能登录，全部旧 Token 为 HTTP 401 TOKEN_REVOKED，使用新密码重新登录后恢复权限 |
| 退出后使用本账号另一设备的旧 Token，再重复退出 | 均为 HTTP 401 TOKEN_REVOKED；重复退出不再递增版本，其他账号不受影响 |
| 匿名访问 Compose 健康端点 | 保持原有健康检查可用 |

## 3. User 模块

本节 `POST /api/v1/users` 是授权管理员开户入口，保留角色层级和初始必须改密约定；第 2 节公开注册仅创建队员，两者不能混用。

### GET /api/v1/users

成员列表

- Method: `GET`
- URL: `/api/v1/users`
- Authorization: `ADMIN`
- Success: HTTP 200

#### Request

Query（均可选）：page、page_size、keyword（用户名/昵称）、grade（整数）、status、role。

#### Response（data）

```json
{
    "items": [
        {
            "id": "1001",
            "username": "member01",
            "nickname": "Member A",
            "email": "member@example.com",
            "grade": 2025,
            "team_id": null,
            "role": "MEMBER",
            "status": "ACTIVE",
            "must_change_password": false,
            "created_at": "2026-12-01T10:00:00+08:00",
            "updated_at": "2026-12-01T10:00:00+08:00"
        }
    ],
    "page": 1,
    "page_size": 20,
    "total": 1,
    "total_pages": 1,
    "summary": {
        "total": 1,
        "active": 1,
        "retired": 0,
        "disabled": 0
    }
}
```

#### 业务规则

1. 分页 total 对应筛选结果；summary 为全队未筛选成员数量。
2. 不查询实时外部 OJ 数据；训练统计走 Analytics。

#### 错误响应（额外）

| HTTP | Code             | Description |
| ---- | ---------------- | ----------- |
| 400  | `INVALID_STATUS` | 状态枚举非法      |
| 400  | `INVALID_ROLE`   | 角色枚举非法      |

### GET /api/v1/users/{user_id}

用户详情

- Method: `GET`
- URL: `/api/v1/users/{user_id}`
- Authorization: `SELF_OR_ADMIN`
- Success: HTTP 200

#### Request

Path: user_id（字符串 ID）。

#### Response（data）

```json
{
    "id": "1001",
    "username": "member01",
    "nickname": "Member A",
    "email": "member@example.com",
    "grade": 2025,
    "team_id": null,
    "role": "MEMBER",
    "status": "ACTIVE",
    "must_change_password": false,
    "created_at": "2026-12-01T10:00:00+08:00",
    "updated_at": "2026-12-01T10:00:00+08:00"
}
```

#### 业务规则

1. 返回基础资料；账号绑定与周期训练走独立 API。

#### 错误响应（额外）

| HTTP | Code             | Description |
| ---- | ---------------- | ----------- |
| 404  | `USER_NOT_FOUND` | 用户不存在       |

### POST /api/v1/users

创建用户

- Method: `POST`
- URL: `/api/v1/users`
- Authorization: `ADMIN`
- Success: HTTP 201

#### Request

```json
{
    "username": "member01",
    "nickname": "Member A",
    "password": "example-temporary-password",
    "email": "member@example.com",
    "grade": 2025,
    "role": "MEMBER"
}
```

#### Response（data）

```json
{
    "id": "1001",
    "username": "member01",
    "nickname": "Member A",
    "email": "member@example.com",
    "grade": 2025,
    "team_id": null,
    "role": "MEMBER",
    "status": "ACTIVE",
    "must_change_password": true,
    "created_at": "2026-12-01T10:00:00+08:00",
    "updated_at": "2026-12-01T10:00:00+08:00"
}
```

#### 业务规则

1. id 由数据库生成；status 默认 ACTIVE，team_id 暂为空。
2. ADMIN 只能创建 MEMBER；SUPER_ADMIN 可创建 ADMIN 或 MEMBER。
3. 密码哈希保存，初始必须改密。邮箱可选、非空时唯一；OJ 绑定由创建成功后独立调用。

#### 错误响应（额外）

| HTTP | Code                      | Description |
| ---- | ------------------------- | ----------- |
| 409  | `USERNAME_ALREADY_EXISTS` | 登录用户名重复     |
| 409  | `CONTEST_ALREADY_REPORTED`    | 账号、参赛方式和外部比赛 ID 的手填补录重复 |
| 409  | `EMAIL_ALREADY_EXISTS`    | 邮箱重复        |
| 400  | `INVALID_PASSWORD`        | 新密码不符合密码规则  |
| 400  | `INVALID_ROLE`            | 角色枚举非法      |

### PATCH /api/v1/users/{user_id}

修改资料

- Method: `PATCH`
- URL: `/api/v1/users/{user_id}`
- Authorization: `SELF_OR_ADMIN`
- Success: HTTP 200

#### Request

Path: user_id。Body 可选字段：nickname、email、grade（至少一个）。

```json
{
    "nickname": "Member B"
}
```

#### Response（data）

```json
{
    "id": "1001",
    "username": "member01",
    "nickname": "Member B",
    "email": "member@example.com",
    "grade": 2025,
    "team_id": null,
    "role": "MEMBER",
    "status": "ACTIVE",
    "must_change_password": false,
    "created_at": "2026-12-01T10:00:00+08:00",
    "updated_at": "2026-12-01T10:00:00+08:00"
}
```

#### 业务规则

1. 本人仅修改 nickname、email；管理员可修改 grade。
2. email 可显式 null 清空；其他字段不可空。role/status/password/username/team_id 不在此接口修改。
3. 修改邮箱暂不验证归属，不作为找回密码凭证。

#### 错误响应（额外）

| HTTP | Code                   | Description |
| ---- | ---------------------- | ----------- |
| 404  | `USER_NOT_FOUND`       | 用户不存在       |
| 409  | `EMAIL_ALREADY_EXISTS` | 邮箱重复        |

### PATCH /api/v1/users/{user_id}/status

修改用户状态

- Method: `PATCH`
- URL: `/api/v1/users/{user_id}/status`
- Authorization: `ADMIN`
- Success: HTTP 200

#### Request

Path: user_id。

```json
{
    "new_status": "DISABLED"
}
```

#### Response（data）

```json
{
    "user_id": "1001",
    "old_status": "ACTIVE",
    "new_status": "DISABLED"
}
```

#### 业务规则

1. 禁止停用自己及唯一超级管理员；遵守角色层级。
2. 状态实际变化时递增 token_ver；保留历史数据，停用和退队账号不能登录或自动同步。

#### 错误响应（额外）

| HTTP | Code                    | Description           |
| ---- | ----------------------- | --------------------- |
| 404  | `USER_NOT_FOUND`        | 用户不存在                 |
| 400  | `INVALID_STATUS`        | 状态枚举非法                |
| 409  | `PROTECTED_SUPER_ADMIN` | 不允许修改唯一超级管理员的角色或停用其账号 |

### PATCH /api/v1/users/{user_id}/role

修改用户角色

- Method: `PATCH`
- URL: `/api/v1/users/{user_id}/role`
- Authorization: `SUPER_ADMIN`
- Success: HTTP 200

#### Request

Path: user_id。

```json
{
    "new_role": "ADMIN"
}
```

#### Response（data）

```json
{
    "user_id": "1001",
    "old_role": "MEMBER",
    "new_role": "ADMIN"
}
```

#### 业务规则

1. 只允许 ADMIN 与 MEMBER 相互转换，唯一 SUPER_ADMIN 不可修改。
2. 实际变化时递增 token_ver，保留历史。

#### 错误响应（额外）

| HTTP | Code                    | Description           |
| ---- | ----------------------- | --------------------- |
| 404  | `USER_NOT_FOUND`        | 用户不存在                 |
| 400  | `INVALID_ROLE`          | 角色枚举非法                |
| 409  | `PROTECTED_SUPER_ADMIN` | 不允许修改唯一超级管理员的角色或停用其账号 |

## 4. OJ Account 模块

首版通过 OJ Adapter 接入 Codeforces 官方公开 API。平台能力由 `GET /api/v1/oj-platforms` 发布。绑定、周期同步和统计均使用公开数据。

### Codeforces 账号字段

| API 字段                          | 来源和规则                                                      |
| ------------------------------- | ---------------------------------------------------------- |
| `identifier`                    | 绑定请求的 Handle，沿用已有字段名。去除首尾空白后长度为 1–128，拒绝空白字符、分号及完整 URL。    |
| `oj_username`                   | `user.info` 返回的规范 Handle。查重按规范 Handle 忽略大小写，回显官方大小写。       |
| `oj_user_id`                    | Codeforces `User` 无独立账号 ID，固定为 `null`。                     |
| `current_rating` / `max_rating` | `rating` / `maxRating`，JSON 整数。缺失时为 `null`。                |
| `rating_title`                  | `user.info` 返回的 `rank`，表示 Rating 称号。缺失时为 `null`。 |
| `history_complete`              | 最近一次成功发布是否完整覆盖该次目标提交窗口。初始为 `false`。查询区间完整性须结合覆盖时间和数据缺口判定。 |
| `updated_at`                    | 本地绑定记录的更新时间，对应 `oj_account.updated_at`。绑定资料或同步状态变更时均可更新，不能据此判断最近一次成功同步时间。 |

预览和绑定使用 `user.info` 验证公开 Handle，可通过 `checkHistoricHandles=true` 查找曾用 Handle。后续读取以核验后的官方 Handle 为准。系统无需用户提供 Codeforces 密码、Cookie 或 API 密钥。见 [Codeforces 用户接口](https://codeforces.com/apiHelp/methods) 和 [User 对象](https://codeforces.com/apiHelp/objects)。

### 30 日回填与每日同步

1. 首次绑定在事务提交后入队，回填上海时区最近 30 个已结束自然日。仅成员在该平台及外部账号均无历史绑定时可回填绑定前数据。重绑从新绑定生效时刻开始归集，旧账号记录保留原归属。已经解绑的绑定不再发布新结果。
2. 每天零点后运行一次定时同步，管理者手动触发沿用同一流程。每个有效绑定最多有一个待执行或运行任务。日常同步按已验证的覆盖范围增量更新，发现缺口时在 30 日范围内补齐。已发布的较早记录保留。
3. 用 `user.info` 刷新资料，`user.status` 从最新页开始取提交并按时间筛选，扫描到已验证的重叠边界、目标窗口起点或上游空页。分页保留可校验的重叠，按 `(oj_account_id, submission_id)` 去重，并复查同步重叠范围内的未终判提交。无法验证接续时，本次受影响区间标记为覆盖不足。
4. 从 `user.rating` 拉取 Rating 变化，在本地保留该绑定归集范围内的比赛记录。使用共享缓存补充比赛元数据。无开赛时间的记录可展示为时间未知，但确认归属区间前不计入日期统计及曲线。
5. 提交、Rating 历史、覆盖范围和日终快照在同一次成功同步发布，之后才推进成功边界。失败时保留上一次成功发布的数据及覆盖范围。发布前复核账号身份、绑定有效性和用户状态。查询只读取本地已发布数据。

### 上游限流与失败

预览、绑定、定时任务、手动任务、元数据及 P1 榜单共用同一个全局限流器，跨进程和实例协调。对 Codeforces 的请求至少相隔 2 秒。同步走有界队列，`user.info` 可批量查询，批量失败时拆分定位，单个 Handle 的错误不扩散到整批。保持账号间公平调度，避免单个长历史任务占满队列。见 [Codeforces API 使用限制](https://codeforces.com/apiHelp)。

Codeforces 响应成功时读取 `result`。处理限流时识别上游 `FAILED` 的 `Call limit exceeded` 或 HTTP 429，并使用全局冷却。对限流、网络异常、超时和可重试的上游故障进行有上限的退避与抖动。有可用的上游 `Retry-After` 时至少等待该时长。只有明确确认 Handle 不存在才映射为 `EXTERNAL_ACCOUNT_NOT_FOUND`。结构无法解析映射为 `OJ_INVALID_RESPONSE`，不将原始 `comment`、凭据或内部异常返回给客户端。

本系统客户端超限返回 HTTP 429 `RATE_LIMITED`。需要在 HTTP 请求内读取 Codeforces 的接口遇到上游限流且无法及时恢复时返回 HTTP 503 `OJ_RATE_LIMITED`，重试时间已知时返回 `Retry-After`。任务入队后发生的错误通过 `GET /api/v1/oj-accounts/{account_id}/sync-status` 查询。

### GET /api/v1/oj-platforms

平台元数据

- Method: `GET`
- URL: `/api/v1/oj-platforms`
- Authorization: `AUTHENTICATED`
- Success: HTTP 200

#### Request

无。

#### Response（data）

```json
[
    {
        "platform": "CODEFORCES",
        "display_name": "Codeforces",
        "identifier_type": "HANDLE",
        "identifier_label": "Handle",
        "auto_sync_supported": true,
        "capabilities": [
            "PROFILE",
            "STATISTIC",
            "SUBMISSION",
            "CONTEST",
            "RATING"
        ]
    }
]
```

#### 业务规则

1. 平台发现列表只返回 `CODEFORCES`，用于发现绑定和自动同步能力。`STATISTIC` 由系统本地聚合，`CONTEST` 对应 Rated 比赛记录，`RATING` 对应 Rating 历史。日报和比赛补录使用[填报平台枚举](#本人-oj-填报约定)。
2. 账号预览为 P1 可选入口。绑定仍使用 `PROFILE` 能力核验账号。

#### 错误响应（额外）

无额外业务错误，遵循全局规范。

### GET /api/v1/oj-platforms/{platform}/profile

预览外部账号（P1 可选）

- Method: `GET`
- URL: `/api/v1/oj-platforms/{platform}/profile`
- Authorization: `AUTHENTICATED`
- Success: HTTP 200

#### Request

Path: platform；Query: identifier（1–128 字符）。

#### Response（data）

```json
{
    "platform": "CODEFORCES",
    "oj_username": "example",
    "oj_user_id": null,
    "current_rating": 1500,
    "max_rating": 1570,
    "rating_title": "specialist"
}
```

#### 业务规则

1. P1 可选入口。使用 `user.info` 查询公开资料，`identifier` 按 Codeforces Handle 处理。核验账号存在即可返回资料，账号归属由管理者确认。

#### 错误响应（额外）

| HTTP | Code                         | Description             |
| ---- | ---------------------------- | ----------------------- |
| 400  | `INVALID_PLATFORM`           | 平台枚举不受支持                |
| 400  | `INVALID_IDENTIFIER`         | OJ 账号标识格式非法             |
| 404  | `EXTERNAL_ACCOUNT_NOT_FOUND` | 外部 OJ 明确返回账号不存在         |
| 502  | `OJ_API_ERROR`               | Codeforces 网络故障或其他上游错误  |
| 502  | `OJ_INVALID_RESPONSE`        | Codeforces 响应无法解析或结构不合法 |
| 503  | `OJ_RATE_LIMITED`            | Codeforces 限流           |
| 504  | `OJ_API_TIMEOUT`             | Codeforces 请求超时         |

### POST /api/v1/users/{user_id}/oj-accounts

绑定账号

- Method: `POST`
- URL: `/api/v1/users/{user_id}/oj-accounts`
- Authorization: `SELF_OR_ADMIN`
- Success: HTTP 201

#### Request

Path: user_id。

```json
{
    "platform": "CODEFORCES",
    "identifier": "example"
}
```

#### Response（data）

```json
{
    "id": "2001",
    "user_id": "1001",
    "platform": "CODEFORCES",
    "identifier": "example",
    "oj_username": "example",
    "oj_user_id": null,
    "current_rating": 1500,
    "max_rating": 1570,
    "rating_title": "specialist",
    "binding_status": "ACTIVE",
    "sync_status": "PENDING",
    "history_complete": false,
    "created_at": "2026-12-01T10:00:00+08:00",
    "updated_at": "2026-12-01T10:00:00+08:00"
}
```

#### 业务规则

1. 用 `user.info` 核验 Handle 后创建绑定。`identifier` 保存输入的标识，`oj_username` 保存官方返回的 Handle。
2. 每用户最多一个 ACTIVE Codeforces 账号，同一规范 Handle 不得同时归属多名成员。账号归属由管理者人工确认。
3. 相同用户重复绑定同一规范 Handle 返回 HTTP 200 和原记录。已有其他 ACTIVE 账号或该 Handle 已归属其他成员时返回相应的 HTTP 409。
4. 事务提交后安排首个窗口回填。绑定成功时的 `PENDING` 代表同步仍待完成。

#### 错误响应（额外）

| HTTP | Code                         | Description             |
| ---- | ---------------------------- | ----------------------- |
| 404  | `USER_NOT_FOUND`             | 用户不存在                   |
| 400  | `INVALID_PLATFORM`           | 平台枚举不受支持                |
| 400  | `INVALID_IDENTIFIER`         | OJ 账号标识格式非法             |
| 409  | `PLATFORM_ALREADY_BOUND`     | 用户已绑定该平台的其他账号           |
| 409  | `OJ_ACCOUNT_ALREADY_BOUND`   | 该外部账号已被其他成员绑定           |
| 404  | `EXTERNAL_ACCOUNT_NOT_FOUND` | 外部 OJ 明确返回账号不存在         |
| 502  | `OJ_API_ERROR`               | Codeforces 网络故障或其他上游错误  |
| 502  | `OJ_INVALID_RESPONSE`        | Codeforces 响应无法解析或结构不合法 |
| 503  | `OJ_RATE_LIMITED`            | Codeforces 限流           |
| 504  | `OJ_API_TIMEOUT`             | Codeforces 请求超时         |

### GET /api/v1/users/{user_id}/oj-accounts

查询绑定列表

- Method: `GET`
- URL: `/api/v1/users/{user_id}/oj-accounts`
- Authorization: `SELF_OR_ADMIN`
- Success: HTTP 200

#### Request

Path: user_id；Query: include_unbound（boolean，默认 false）。

#### Response（data）

```json
[
    {
        "id": "2001",
        "user_id": "1001",
        "platform": "CODEFORCES",
        "identifier": "example",
        "oj_username": "example",
        "oj_user_id": null,
        "current_rating": 1500,
        "max_rating": 1570,
        "rating_title": "specialist",
        "binding_status": "ACTIVE",
        "sync_status": "SUCCESS",
        "history_complete": true,
        "created_at": "2026-12-01T10:00:00+08:00",
        "updated_at": "2026-12-03T00:05:00+08:00"
    }
]
```

#### 业务规则

1. 返回本地绑定和最近发布的资料。无法获取的外部字段返回 `null`。
2. 历史账号仅在 `include_unbound=true` 时返回。

#### 错误响应（额外）

| HTTP | Code             | Description |
| ---- | ---------------- | ----------- |
| 404  | `USER_NOT_FOUND` | 用户不存在       |

### PATCH /api/v1/oj-accounts/{account_id}

修正账号标识

- Method: `PATCH`
- URL: `/api/v1/oj-accounts/{account_id}`
- Authorization: `SELF_OR_ADMIN`
- Success: HTTP 200

#### Request

Path: account_id。

```json
{
    "identifier": "renamed-handle"
}
```

#### Response（data）

```json
{
    "id": "2001",
    "user_id": "1001",
    "platform": "CODEFORCES",
    "identifier": "renamed-handle",
    "oj_username": "renamed-handle",
    "oj_user_id": null,
    "current_rating": 1500,
    "max_rating": 1570,
    "rating_title": "specialist",
    "binding_status": "ACTIVE",
    "sync_status": "SUCCESS",
    "history_complete": true,
    "created_at": "2026-12-01T10:00:00+08:00",
    "updated_at": "2026-12-03T00:05:00+08:00"
}
```

#### 业务规则

1. 仅用于同一外部账号改名或修正可验证的标识。使用历史 Handle 查找，比对旧标识与新标识解析出的规范 Handle。两者无法确认为同一账号时返回 `INVALID_STATE_TRANSITION`，需解绑后重新绑定。查证时遇到临时上游错误沿用上游错误映射。
2. 规范 Handle 若已归属其他成员，返回 `OJ_ACCOUNT_ALREADY_BOUND`。校验通过后保留本地账号 ID 与历史，更新标识及资料。`platform` 和 `user_id` 不可修改。

#### 错误响应（额外）

| HTTP | Code                         | Description             |
| ---- | ---------------------------- | ----------------------- |
| 404  | `OJ_ACCOUNT_NOT_FOUND`       | 本地 OJ 账号不存在             |
| 409  | `ACCOUNT_UNBOUND`            | 账号已解绑，不能执行写入或同步         |
| 400  | `INVALID_IDENTIFIER`         | OJ 账号标识格式非法             |
| 409  | `OJ_ACCOUNT_ALREADY_BOUND`   | 该外部账号已被其他成员绑定           |
| 409  | `INVALID_STATE_TRANSITION`   | 不允许该状态转换                |
| 502  | `OJ_API_ERROR`               | Codeforces 网络故障或其他上游错误  |
| 502  | `OJ_INVALID_RESPONSE`        | Codeforces 响应无法解析或结构不合法 |
| 503  | `OJ_RATE_LIMITED`            | Codeforces 限流           |
| 504  | `OJ_API_TIMEOUT`             | Codeforces 请求超时         |
| 404  | `EXTERNAL_ACCOUNT_NOT_FOUND` | 外部 OJ 明确返回账号不存在         |

### DELETE /api/v1/oj-accounts/{account_id}

解绑账号

- Method: `DELETE`
- URL: `/api/v1/oj-accounts/{account_id}`
- Authorization: `SELF_OR_ADMIN`
- Success: HTTP 204

#### Request

Path: account_id；无请求体。

#### Response（data）

无响应体。

#### 业务规则

1. 逻辑解绑，不物理删除；设置 `unbound_at`，状态返回 UNBOUND，停止同步。后续绑定创建新记录，不改写历史归属。
2. 重复解绑返回 204。已发布的历史统计、比赛和提交保留，进行中的同步不再发布新结果。

#### 错误响应（额外）

| HTTP | Code                   | Description |
| ---- | ---------------------- | ----------- |
| 404  | `OJ_ACCOUNT_NOT_FOUND` | 本地 OJ 账号不存在 |

### POST /api/v1/oj-accounts/{account_id}/sync

触发单账号同步

- Method: `POST`
- URL: `/api/v1/oj-accounts/{account_id}/sync`
- Authorization: `SELF_OR_ADMIN`
- Success: HTTP 202

#### Request

Path: account_id；无请求体。

#### Response（data）

```json
{
    "account_id": "2001",
    "sync_status": "PENDING"
}
```

#### 业务规则

1. 后台任务被接受后返回 HTTP 202。服务端按覆盖范围确定同步窗口，与每日任务使用同一账号互斥和上游限流规则。
2. 同一账号有 `PENDING` 或 `RUNNING` 任务时返回 HTTP 409 `SYNC_IN_PROGRESS`。客户端触发过于频繁时按全局规范返回 HTTP 429 `RATE_LIMITED`。
3. 异步成功、失败及历史覆盖通过 `GET /api/v1/oj-accounts/{account_id}/sync-status` 查询。

#### 错误响应（额外）

| HTTP | Code                   | Description     |
| ---- | ---------------------- | --------------- |
| 404  | `OJ_ACCOUNT_NOT_FOUND` | 本地 OJ 账号不存在     |
| 409  | `ACCOUNT_UNBOUND`      | 账号已解绑，不能执行写入或同步 |
| 409  | `SYNC_IN_PROGRESS`     | 账号已有同步任务        |

### GET /api/v1/oj-accounts/{account_id}/sync-status

查看同步状态

- Method: `GET`
- URL: `/api/v1/oj-accounts/{account_id}/sync-status`
- Authorization: `SELF_OR_ADMIN`
- Success: HTTP 200

#### Request

Path: account_id。

#### Response（data）

```json
{
    "account_id": "2001",
    "sync_status": "FAILED",
    "history_complete": true,
    "updated_at": "2026-12-03T00:15:00+08:00",
    "submission_covered_from": "2026-11-03T00:00:00+08:00",
    "submission_covered_until": "2026-12-03T00:00:00+08:00",
    "rating_covered_from": "2026-11-03T00:00:00+08:00",
    "rating_covered_until": "2026-12-03T00:00:00+08:00",
    "last_error_code": "OJ_API_TIMEOUT",
    "last_error_message": "Codeforces 请求超时"
}
```

#### 业务规则

1. 已授权的状态查询固定返回 HTTP 200。`sync_status` 表示最新任务状态。`updated_at` 取绑定记录的更新时间，任务状态或绑定资料变化时均可更新。
2. 最近任务为 `FAILED` 时返回业务错误码与经过处理的说明，其余状态下 `last_error_code` 和 `last_error_message` 为 `null`。异步上游失败不会更改此前的 HTTP 202。
3. `history_complete` 表示最近一次成功发布的目标提交窗口已验证完整。状态响应另含 `submission_covered_from`、`submission_covered_until`、`rating_covered_from`、`rating_covered_until`，均可空。提交与 Rating 覆盖分别判断。

#### 错误响应（额外）

| HTTP | Code                   | Description |
| ---- | ---------------------- | ----------- |
| 404  | `OJ_ACCOUNT_NOT_FOUND` | 本地 OJ 账号不存在 |

### POST /api/v1/oj-accounts/sync

触发全队同步

- Method: `POST`
- URL: `/api/v1/oj-accounts/sync`
- Authorization: `ADMIN`
- Success: HTTP 202

#### Request

请求体可省略。`platform` 可选，省略时为 `CODEFORCES`。

#### Response（data）

```json
{
    "accepted_count": 10,
    "skipped_count": 2
}
```

#### 业务规则

1. 仅为 ACTIVE 用户的 ACTIVE Codeforces 绑定入队，已有待执行或运行任务的账号计入 `skipped_count`。按账号选择窗口回填或增量。
2. HTTP 202 表示接受任务。按账号使用 `GET /api/v1/oj-accounts/{account_id}/sync-status` 查询结果。

#### 错误响应（额外）

| HTTP | Code               | Description |
| ---- | ------------------ | ----------- |
| 400  | `INVALID_PLATFORM` | 平台枚举不受支持    |

## 5. OJ Statistic / Submission 模块

### 提交字段与统计口径

| API 字段                  | Codeforces 来源和规则                                                                                                                                                                              |
| ----------------------- | --------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| `submission_id`         | `Submission.id`，以字符串传输。                                                                                                                                                                       |
| `problem_id`            | 有 `problem.contestId` 和 `problem.index` 时使用 `<contest_id>:<index>`。否则有 `problem.problemsetName` 和 `problem.index` 时使用 `<problemset_name>:<index>`。例 `1900:A`、`acmsguru:100`。无法构造稳定键时为 `null`。 |
| `contest_id`            | `Submission.contestId`，字符串或 `null`，表示提交所属比赛上下文。题目去重使用 `Problem` 对象的比赛或题库字段。                                                                                                                   |
| `problem_name` / `tags` | `problem.name` / `problem.tags`。无标签时为 `[]`。                                                                                                                                                   |
| `difficulty`            | `problem.rating`，沿用 API 字符串类型，例如 `"800"`。未知为 `null`。难度筛选和排序按整数处理。                                                                                                                             |
| `participant_type`      | `author.participantType`。`CONTESTANT` 映射 `OFFICIAL`，`VIRTUAL`、`PRACTICE`、`OUT_OF_COMPETITION`、`MANAGER` 原值映射。缺失为 `UNKNOWN`，其他为 `OTHER`。                                                       |
| `verdict`               | `OK` 映射 `ACCEPTED`，`TESTING`、`SUBMITTED` 映射 `PENDING`。`PARTIAL` 和本地已有的同名终判值原值映射。缺失为 `UNKNOWN`，其余为 `OTHER`。                                                                                    |
| `submitted_at`          | 将 `creationTimeSeconds` 从 Unix 秒转为带时区 ISO 8601。                                                                                                                                               |

`total_submissions` 按提交 ID 去重计数，包含所有评测状态。`total_solved` 只计 `ACCEPTED` 且有稳定题目标识的提交，按账号内 `problem_id` 去重。通过但无稳定 ID 的记录仍可查询，受影响的过题统计 `data_complete=false`。不同比赛收录的同一道题如果组合键不同，按不同题计。标签使用题目元数据，多标签各计一次。难度分布每道题只落一桶，未知难度归 `unknown`。见 [Codeforces 数据对象](https://codeforces.com/apiHelp/objects)。

### 每日快照与区间

本节保留历史训练查询的目标契约。OJ 日报与比赛补录的后端基线已提供下文的日终累计 `latest` 和本人日报接口。统计区间、历史提交、过题及原比赛列表和详情仍按待接入接口描述。

- 统计时区为 `Asia/Shanghai`，周从周一开始，月按自然月。日期使用左闭右开区间。当前未结束日不发布日终快照。查询当前周/月时，前端将统计结束日期截到已成功覆盖的日期边界，并标明实际截止时间。
- 快照截至 `statistic_date` 次日零点。累计过题和累计提交只反映该绑定已覆盖的数据。快照 Rating 使用截点前最后一场可归属且已结算比赛的 `new_rating`，以比赛开始时间排序。无可用基准时返回 `null`。
- `source=AUTO`。`updated_at` 是快照实际写入时间。
- 兼容字段名 `solved_change` 表示查询区间内 AC 的不同题目数，从提交明细按稳定题目标识去重。`submission_change` 表示区间内不同提交 ID 数。按成员汇总时，仅取符合其绑定归属的提交，并在成员、平台和周期内跨绑定去重。
- `data_complete` 表示请求区间所需数据覆盖可确认。无法核实覆盖时受影响字段返回 `null`，界面显示数据不足。已验证范围内确实零提交时返回 0。缺少 Rating 基准时，Rating 变化返回 `null`，提交指标仍可正常返回。

### GET /api/v1/statistics/{user_id}

周期训练统计

- Method: `GET`
- URL: `/api/v1/statistics/{user_id}`
- Authorization: `SELF_OR_ADMIN`
- Success: HTTP 200

#### Request

Path: user_id。Query: start_date、end_date（同时提供或同时省略）；platform、account_id（可选，若同时指定须一致）。

#### Response（data）

```json
{
    "user_id": "1001",
    "start_date": "2026-11-26",
    "end_date": "2026-12-03",
    "solved_change": 20,
    "submission_change": 30,
    "data_complete": true,
    "platforms": [
        {
            "account_id": "2001",
            "platform": "CODEFORCES",
            "rating_before": 1480,
            "rating_after": 1500,
            "rating_change": 20,
            "solved_change": 20,
            "submission_change": 30,
            "data_complete": true,
            "trend": [
                {
                    "statistic_date": "2026-12-02",
                    "total_solved": 350,
                    "total_submissions": 500,
                    "rating": 1500,
                    "difficulty_distribution": {
                        "800": 100,
                        "900": 50,
                        "unknown": 200
                    },
                    "source": "AUTO",
                    "data_complete": true,
                    "updated_at": "2026-12-03T00:05:00+08:00"
                }
            ]
        }
    ]
}
```

#### 业务规则

1. 日、周、月共用此接口。响应中的 `start_date` 和 `end_date` 标明统计边界。过题和提交按请求区间直接统计明细。`rating_before` 和 `rating_after` 为区间起点和终点前最近的已知 Rating，涨幅要求两者都已知。
2. 趋势按日升序。缺失日以该日 `statistic_date`、其余快照字段 `null` 和 `data_complete=false` 返回。累计值不按日求和，未完成的当日不使用实时值代替日终数据。
3. `platforms` 保留原数组结构。指定 `account_id` 时按该账号统计；未指定时，已解绑账号只参与其原绑定期间。按 30 日回填和绑定生效时间规则确定可用范围，同一天的不同绑定以实际归集时间切分。历史数据保留在原账号下。
4. 区间总量只使用可确认覆盖的绑定时段并跨绑定去重，Rating 分账号展示。请求范围存在未知时段时，受影响总量为 `null` 且 `data_complete=false`。无符合条件的账号时 `platforms=[]` 且总指标为 `null`。

#### 错误响应（额外）

| HTTP | Code                   | Description   |
| ---- | ---------------------- | ------------- |
| 404  | `USER_NOT_FOUND`       | 用户不存在         |
| 400  | `INVALID_DATE_RANGE`   | 日期区间非法或超过允许范围 |
| 400  | `INVALID_PLATFORM`     | 平台枚举不受支持      |
| 404  | `OJ_ACCOUNT_NOT_FOUND` | 本地 OJ 账号不存在   |

### GET /api/v1/statistics/{user_id}/latest

最新累计统计

- Method: `GET`
- URL: `/api/v1/statistics/{user_id}/latest`
- Authorization: `SELF_OR_ADMIN`
- Success: HTTP 200

#### Request

Path: user_id；Query: platform（可选）。

#### Response（data）

```json
{
    "user_id": "1001",
    "platforms": [
        {
            "statistic_date": "2026-12-02",
            "total_solved": 350,
            "total_submissions": 500,
            "rating": 1500,
            "difficulty_distribution": {
                "800": 100,
                "900": 50,
                "unknown": 200
            },
            "source": "AUTO",
            "data_complete": true,
            "updated_at": "2026-12-03T00:05:00+08:00",
            "account_id": "2001",
            "platform": "CODEFORCES"
        }
    ],
    "total_solved": 350,
    "total_submissions": 500,
    "data_complete": true
}
```

#### 业务规则

1. 读取当前 ACTIVE Codeforces 绑定最新已发布的日终快照，保留实际 `statistic_date`。无快照时 `platforms=[]`、累计总量为 `null`、`data_complete=false`。
2. 数据仅反映该绑定已确认覆盖的累计训练量。对应快照累计字段无法确认时返回 `null`。查询只选已有累计来源 `oj_statistic.source` 的行，仅含日报或刷新占位的统计日不参与选择。

#### 错误响应（额外）

| HTTP | Code               | Description |
| ---- | ------------------ | ----------- |
| 404  | `USER_NOT_FOUND`   | 用户不存在       |
| 400  | `INVALID_PLATFORM` | 平台枚举不受支持    |

### GET /api/v1/oj-accounts/{account_id}/statistics

单账号每日快照

- Method: `GET`
- URL: `/api/v1/oj-accounts/{account_id}/statistics`
- Authorization: `SELF_OR_ADMIN`
- Success: HTTP 200

#### Request

Path: account_id；Query: start_date、end_date（遵循全局日期规范）。

#### Response（data）

```json
[
    {
        "statistic_date": "2026-12-02",
        "total_solved": 350,
        "total_submissions": 500,
        "rating": 1500,
        "difficulty_distribution": {
            "800": 100,
            "900": 50,
            "unknown": 200
        },
        "source": "AUTO",
        "data_complete": true,
        "updated_at": "2026-12-03T00:05:00+08:00"
    }
]
```

#### 业务规则

1. 返回已结束日期的已发布快照，按日期升序，也包含通过历史回填或重算生成的快照。无快照的日期不返回记录，调用方可用 `statistic_date` 识别缺口。
2. 使用 `data_complete` 判断该日累计统计覆盖。

#### 错误响应（额外）

| HTTP | Code                   | Description   |
| ---- | ---------------------- | ------------- |
| 404  | `OJ_ACCOUNT_NOT_FOUND` | 本地 OJ 账号不存在   |
| 400  | `INVALID_DATE_RANGE`   | 日期区间非法或超过允许范围 |

### GET /api/v1/submissions

提交记录与筛选

- Method: `GET`
- URL: `/api/v1/submissions`
- Authorization: `SELF_OR_ADMIN（按 account_id）`
- Success: HTTP 200

#### Request

Query: account_id（必填）；start_date、end_date、difficulty（整数字符串，如 `800`）、verdict、tag、contest_id、participant_type、page、page_size（可选）。

#### Response（data）

```json
{
    "items": [
        {
            "id": "3001",
            "account_id": "2001",
            "submission_id": "987654",
            "problem_id": "1900:A",
            "problem_name": "Example problem",
            "contest_id": "1900",
            "participant_type": "PRACTICE",
            "difficulty": "800",
            "tags": [
                "math"
            ],
            "verdict": "ACCEPTED",
            "submitted_at": "2026-12-02T15:00:00+08:00"
        }
    ],
    "page": 1,
    "page_size": 20,
    "total": 1,
    "total_pages": 1,
    "data_complete": true
}
```

#### 业务规则

1. 查询本地已发布的提交，按提交时间降序，同时间按提交 ID 数值降序。`total` 为筛选后可见的提交记录数。
2. 历史未同步或请求范围覆盖无法确认时 `data_complete=false`，仍可返回已发布记录。缺少题目 ID 的提交保留在列表内。

#### 错误响应（额外）

| HTTP | Code                   | Description   |
| ---- | ---------------------- | ------------- |
| 404  | `OJ_ACCOUNT_NOT_FOUND` | 本地 OJ 账号不存在   |
| 400  | `INVALID_DATE_RANGE`   | 日期区间非法或超过允许范围 |

### GET /api/v1/oj-accounts/{account_id}/solved-problems

区间通过题目列表

- Method: `GET`
- URL: `/api/v1/oj-accounts/{account_id}/solved-problems`
- Authorization: `SELF_OR_ADMIN`
- Success: HTTP 200

#### Request

Path: account_id；Query: start_date、end_date、difficulty、tag、page、page_size（可选）。

#### Response（data）

```json
{
    "items": [
        {
            "problem_id": "1900:A",
            "problem_name": "Example problem",
            "difficulty": "800",
            "tags": [
                "math"
            ],
            "first_ac_in_range_at": "2026-12-02T15:00:00+08:00"
        }
    ],
    "page": 1,
    "page_size": 20,
    "total": 1,
    "total_pages": 1,
    "data_complete": true
}
```

#### 业务规则

1. 先按请求日期和账号归属筛选 `ACCEPTED` 提交，再按稳定 `problem_id` 去重。取区间内最早通过时间作为 `first_ac_in_range_at`。时间相同取数值较小的提交 ID。难度筛选沿用整数字符串，标签可重叠。
2. 请求区间覆盖可验证时返回 `data_complete=true`。覆盖不足时仅显示已知结果，标记 `data_complete=false`。无法构造稳定题目 ID 的通过记录不参与去重，受影响范围标记不完整。

#### 错误响应（额外）

| HTTP | Code                   | Description   |
| ---- | ---------------------- | ------------- |
| 404  | `OJ_ACCOUNT_NOT_FOUND` | 本地 OJ 账号不存在   |
| 400  | `INVALID_DATE_RANGE`   | 日期区间非法或超过允许范围 |

### 本人 OJ 填报约定

日报和比赛补录的 `platform` 采用以下区分大小写的枚举。

| 值 | 显示名称 |
| --- | --- |
| `CODEFORCES` | Codeforces |
| `LUOGU` | 洛谷 |
| `NOWCODER` | 牛客 |
| `ATCODER` | AtCoder |
| `LEETCODE` | LeetCode |
| `HUTOJ` | HUTOJ |
| `QOJ` | QOJ |
| `OTHER` | 其他 |

`OTHER` 统一显示为「其他」，请求无需也不能附加自定义平台名。以上枚举用于手工填报及其列表筛选，平台发现、自动核验绑定和自动同步目前覆盖 Codeforces。

六个接口均需有效的 Bearer JWT，使用 JWT 中的成员 ID 查询和写入。管理员也只操作自己的填报。内部 ID 使用正十进制 BIGINT 字符串。JSON 请求和响应使用蛇形字段。

`PUT daily` 和 `POST contests` 通过 `platform`、`oj_username` 选择填报账号。用户名去首尾空白后为 1–128 个字符，不允许内部空白、控制字符、冒号、分号、斜杠或反斜杠。同一成员若有匹配 Handle 的有效核验绑定，优先复用其 ID。否则按成员、平台和用户名复用或创建手填账号。Codeforces 匹配忽略大小写，其他平台手填用户名区分大小写。既有手填记录及旧绑定历史仍归原账号 ID。

两个 GET 列表均返回 `data` 数组，无分页。以下筛选项各自可选，可以组合使用。

| 参数 | 说明 |
| --- | --- |
| `platform` | 上表枚举。 |
| `account_id` | 本人账号的内部 ID，可筛选自己的历史绑定。没有符合条件的记录时返回 `[]`，包括 ID 不存在或归属其他成员。 |
| `date_from` | 最早日期，包含该日。 |
| `date_to` | 最晚日期，包含该日。可以和 `date_from` 相等，以查询单日。 |

日期格式为 `YYYY-MM-DD`，年份范围为 1000–9999。两个日期筛选项均提供时，`date_from > date_to` 返回 HTTP 400 `INVALID_DATE_RANGE`。日期格式、年份或 ID 非法返回 HTTP 400 `INVALID_REQUEST`，平台枚举非法返回 HTTP 400 `INVALID_PLATFORM`。

### GET /api/v1/oj-reports/daily

HTTP 200。使用上述筛选项，日期匹配 `statistic_date`，按日期降序、同日按账号 ID 升序返回。每个账号、每个统计日最多一条生效日报。

#### Response（data）

```json
[
    {
        "account_id": "2001",
        "platform": "CODEFORCES",
        "oj_username": "example_handle",
        "statistic_date": "2026-12-10",
        "daily_submissions": 5,
        "daily_solved": 2,
        "rating": null,
        "source": "MANUAL",
        "updated_at": "2026-12-11T03:20:00Z",
        "coverage": "COMPLETE"
    }
]
```

- `daily_submissions` 为当日提交数，`daily_solved` 为当日去重通过题数。`rating` 为截至该日的 Rating，可独立为 `null`。`source` 为 `MANUAL` 或 `AUTO`，`updated_at` 是日报更新时间。
- `COMPLETE` 表示两个计数均有值，手填的两个有效计数也属于此状态。`PARTIAL` 表示提交数可用，但存在缺少稳定题目 ID 的 AC 提交，`daily_solved` 返回 `null`。`MISSING` 表示旧快照缺少可确认的整日提交覆盖，两个计数、`rating`、`source` 和 `updated_at` 均为 `null`。
- 旧快照没有日报来源时，只有在提交覆盖包含整个上海自然日（当日零点含、次日零点不含）时，才从本地已去重提交明细派生日报。Rating 覆盖也包含整日时使用旧快照的累计 Rating。派生记录的来源为 `AUTO`，更新时间取旧快照的写入时间。整日覆盖且确无提交时计数为 0。
- 没有日报或累计快照的日期不会生成列表项，仅有刷新占位的行也不返回。今天只接受手填，自动同步只发布已结束自然日的数据。首次回填、普通手动同步及定时同步继续更新日终累计并保留已有手填日报。跨账号记录在统计中的取值规则见[有效日报与覆盖](#有效日报与覆盖)。

### PUT /api/v1/oj-reports/daily

HTTP 200。按账号和统计日整行覆盖日报。成功后 `data` 为一个与上方单项同结构的对象，`source` 为 `MANUAL`。

#### Request

```json
{
    "platform": "CODEFORCES",
    "oj_username": "example_handle",
    "statistic_date": "2026-12-10",
    "daily_submissions": 5,
    "daily_solved": 2,
    "rating": null
}
```

- `statistic_date` 省略或为 `null` 时取当前上海日期。可保存今天及历史日期，未来日期返回 HTTP 400 `INVALID_REQUEST`。
- 两个计数均为必填整数，满足 `0 ≤ daily_solved ≤ daily_submissions`。`rating` 必须出现，可为整数或显式 `null`。缺失或非法 JSON 字段返回 HTTP 400 `INVALID_REQUEST`，非法账号标识返回 HTTP 400 `INVALID_IDENTIFIER`，非法平台返回 HTTP 400 `INVALID_PLATFORM`。
- 再次保存覆盖当日手填或自动日报，并清除该日尚有效的主动获取标记。无待刷新标记时，相同手填值重放保留原更新时间。

### POST /api/v1/oj-reports/daily/refresh

对本人的有效核验 Codeforces 绑定提交指定日主动获取。目标必须是已结束的上海自然日。

#### Request

```json
{
    "account_id": "2001",
    "statistic_date": "2026-12-10"
}
```

#### Response（data，HTTP 202）

```json
{
    "account_id": "2001",
    "sync_status": "PENDING"
}
```

- 同一账号同日仍在排队或执行且请求标记有效时，重复提交返回 HTTP 202 和当前 `PENDING` 或 `RUNNING` 状态。账号已有其他日期任务或普通同步时返回冲突。
- 复用 `GET /api/v1/oj-accounts/{account_id}/sync-status` 查询绑定级任务状态。任务结束后，用同一个账号 ID 和日期重读日报。若用户在任务期间重新手填，即使同步状态最终为 `SUCCESS`，生效日报也可以仍为 `MANUAL`。
- 仅在任务仍匹配该次请求、账号有效且本次确认了目标日完整提交覆盖并可计算两个计数时，才原子写入该日的 `AUTO` 日报。Rating 仍可为 `null`。同一事务清除本成员、同平台、同一规范 Handle、同一日期在其他账号记录上的旧手填日报字段。累计快照沿原流程更新，其他日期和不同 Handle 的有效日报继续保留。
- 获取失败、覆盖不足、账号标识不匹配、解绑或同日后续手填时，保留有效日报。上游及覆盖错误在状态接口的 `last_error_code`、`last_error_message` 查看。绑定标识更正使旧请求失效时，任务状态为 `FAILED`，错误码为 `INVALID_STATE_TRANSITION`。

#### 错误响应（额外）

| HTTP | Code | 情形 |
| --- | --- | --- |
| 400 | `INVALID_DATE_RANGE` | 日期缺失、为 `null`、年份小于 1000，或为当天及以后。日期格式非法时使用 `INVALID_REQUEST`。 |
| 404 | `OJ_ACCOUNT_NOT_FOUND` | 账号不存在、属于他人，或只是手填账号。 |
| 409 | `ACCOUNT_UNBOUND` | 本人的核验绑定已解绑。 |
| 409 | `SYNC_IN_PROGRESS` | 绑定已有同步任务且无法复用该日请求。 |
| 429 | `RATE_LIMITED` | 达到手动同步触发限额。 |

后台判断目标日超出绑定归集窗口或无法计算完整计数时，状态可为 `FAILED` 且 `last_error_code=DAILY_COVERAGE_INCOMPLETE`，状态查询的 HTTP 响应仍为 200。

## 6. OJ Contest 模块

### 首版比赛来源与字段

下文原比赛列表、详情和训练分析的自动参赛记录只覆盖 `user.rating` 返回的 Rated 参赛记录，包括 Rating 差值恰好为 0 的记录。未产生 Rating 记录的比赛、虚拟参赛、Gym 和私有赛事不在原自动参赛记录范围内。训练概览可为覆盖可确认的公开 Rated 比赛补充赛中和赛后通过题数，条件见[近期比赛](#近期比赛)。Rating 历史由比赛列表分页提供，曲线使用 `contest_start_at` 归属上海时区的比赛日期。比赛开始时间缺失时暂缓绘制该点。见 [Codeforces Rating 历史接口](https://codeforces.com/apiHelp/methods) 和 [RatingChange 对象](https://codeforces.com/apiHelp/objects)。

| API 字段                                                 | 来源和首版规则                                                                                                                           |
| ------------------------------------------------------ | --------------------------------------------------------------------------------------------------------------------------------- |
| `contest_id` / `contest_name`                          | `user.rating` 的 `contestId` / `contestName`，外部 ID 为字符串。                                                                           |
| `contest_rank`                                         | `user.rating` 的 `rank`，为 Rating 结算时的排名。                                                                                           |
| `old_rating` / `new_rating` / `rating_change`          | `oldRating` / `newRating` / `newRating - oldRating`。保留上游 `oldRating` 原值。                                                          |
| `rating_updated_at`                                    | `ratingUpdateTimeSeconds` 转为带时区 ISO 8601，映射 `oj_contests.updated_at`，用于记录结算时间。                                                                                         |
| `participant_type`                                     | 首版 Rated 记录为 `OFFICIAL`。                                                                                                          |
| `contest_start_at` / `contest_end_at` / `contest_type` | 共享 `contest.list?gym=false` 元数据按 `contest_id` 匹配。开始时间取 `startTimeSeconds`，结束时间为开始时间加 `durationSeconds`，类型取 `type`。各字段缺失时为 `null`。 |
| `solved_count` / `score` / `penalty`                   | `user.rating` 无这些值，原比赛列表和详情保留可空字段。训练概览的 `solved_count` 可由题单和提交覆盖推导。                                                                                 |

### GET /api/v1/contests

个人比赛记录

- Method: `GET`
- URL: `/api/v1/contests`
- Authorization: `SELF_OR_ADMIN（按 account_id）`
- Success: HTTP 200

#### Request

Query: account_id（必填）；start_date、end_date（成对可选）；participant_type（可选，首版仅 `OFFICIAL`）；page、page_size（可选）。省略日期时分页查询全部已同步 Rated 历史。

#### Response（data）

```json
{
    "items": [
        {
            "id": "4001",
            "account_id": "2001",
            "platform": "CODEFORCES",
            "contest_id": "1900",
            "contest_name": "Example Round",
            "contest_type": "CF",
            "participant_type": "OFFICIAL",
            "solved_count": null,
            "contest_rank": 1200,
            "penalty": null,
            "score": null,
            "old_rating": 1480,
            "new_rating": 1500,
            "rating_change": 20,
            "contest_start_at": "2026-12-02T14:00:00+08:00",
            "contest_end_at": "2026-12-02T16:00:00+08:00",
            "rating_updated_at": "2026-12-02T20:00:00+08:00"
        }
    ],
    "page": 1,
    "page_size": 20,
    "total": 1,
    "total_pages": 1,
    "data_complete": true
}
```

#### 业务规则

1. 默认按 `contest_start_at` 降序，未知时间置后，时间相同按 `contest_id` 的数值降序。有日期筛选时按 `contest_start_at` 归属。待补开始时间的记录可在无日期筛选的列表查看，涉及这些记录的日期筛选标记 `data_complete=false`。
2. `data_complete` 只说明已同步的 Rated 记录能否覆盖本次查询，和提交历史同步完整性分别判定。成功同步后确认无 Rated 记录时可返回空列表且 `data_complete=true`。

#### 错误响应（额外）

| HTTP | Code                        | Description        |
| ---- | --------------------------- | ------------------ |
| 404  | `OJ_ACCOUNT_NOT_FOUND`      | 本地 OJ 账号不存在        |
| 400  | `INVALID_DATE_RANGE`        | 日期区间非法或超过允许范围      |
| 422  | `OJ_CAPABILITY_UNSUPPORTED` | 首版仅支持 Rated 正式参赛记录 |

### GET /api/v1/contests/{record_id}

单场个人比赛详情

- Method: `GET`
- URL: `/api/v1/contests/{record_id}`
- Authorization: `SELF_OR_ADMIN`
- Success: HTTP 200

#### Request

Path: record_id（本地 oj_contest_record.id，非外部比赛 ID）。

#### Response（data）

```json
{
    "id": "4001",
    "account_id": "2001",
    "platform": "CODEFORCES",
    "contest_id": "1900",
    "contest_name": "Example Round",
    "contest_type": "CF",
    "participant_type": "OFFICIAL",
    "solved_count": null,
    "contest_rank": 1200,
    "penalty": null,
    "score": null,
    "old_rating": 1480,
    "new_rating": 1500,
    "rating_change": 20,
    "contest_start_at": "2026-12-02T14:00:00+08:00",
    "contest_end_at": "2026-12-02T16:00:00+08:00",
    "rating_updated_at": "2026-12-02T20:00:00+08:00"
}
```

#### 业务规则

1. 按本地记录 ID 查询并检查账号归属。数据范围与 `GET /api/v1/contests` 相同，缺失的元数据和详细比赛成绩按上表返回 `null`。

#### 错误响应（额外）

| HTTP | Code                | Description |
| ---- | ------------------- | ----------- |
| 404  | `CONTEST_REPORT_NOT_FOUND`    | 本人的比赛补录不存在 |
| 404  | `CONTEST_NOT_FOUND` | 本地未找到指定比赛记录 |

### GET /api/v1/oj-platforms/{platform}/contests/{contest_id}/standings

同场比赛队内对比（P1）

- Method: `GET`
- URL: `/api/v1/oj-platforms/{platform}/contests/{contest_id}/standings`
- Authorization: `ADMIN`
- Success: HTTP 200

#### Request

Path: platform、contest_id（外部字符串标识）；Query: participant_type（可选，仅 `OFFICIAL`）、page、page_size。

#### Response（data）

```json
{
    "items": [
        {
            "user_id": "1001",
            "nickname": "Member A",
            "account_id": "2001",
            "contest_rank": 1200,
            "solved_count": 4,
            "score": 1500.0,
            "penalty": null,
            "rating_change": 20
        }
    ],
    "page": 1,
    "page_size": 20,
    "total": 1,
    "total_pages": 1
}
```

#### 业务规则

1. P1 扩展，用于同场公开常规比赛的队内对比。首版的队员排名使用 `GET /api/v1/analytics/rankings`，同场榜单路由不在首版开放。
2. Codeforces 普通常规公开比赛榜单只能匿名调用 `contest.standings?contestId=<id>`，查询参数仅 `contestId`。上游返回完整正式公开榜单，服务端按成员的已核验 Handle 本地筛选并分页。按比赛 ID 按需请求、合并并发并缓存，禁止为每个账号和每场历史比赛批量拉榜。Gym、Mashup 和隐藏榜单超出此功能覆盖。参见 [Codeforces API 方法](https://codeforces.com/apiHelp/methods)。
3. 榜单 `contest_rank` 为缓存中的官方 `RanklistRow.rank`，可能与个人记录的结算排名不同。`score` 取 `points`，`penalty` 只在可解释为 ICPC 罚时时返回。只有能确认正式比赛中完全通过的题目才计入 `solved_count`。部分得分、练习、虚拟参赛和赛后补题不计，无法可靠判断时返回 `null`。`rating_change` 关联本地 Rated 记录，无记录时为 `null`。
4. 成员结果按官方排名升序，同排名按 `user_id` 稳定排序。可访问的公开榜单无匹配队员时返回空列表。榜单确定不可访问和查询暂时失败使用对应错误码。

#### 错误响应（额外）

| HTTP | Code                        | Description         |
| ---- | --------------------------- | ------------------- |
| 400  | `INVALID_PLATFORM`          | 平台枚举不受支持            |
| 404  | `CONTEST_NOT_FOUND`         | 本地未找到指定比赛记录         |
| 422  | `OJ_CAPABILITY_UNSUPPORTED` | 所请求的榜单类型或参赛类型超出功能范围 |
| 502  | `OJ_STANDINGS_UNAVAILABLE`  | 符合功能范围的官方榜单不可访问     |
| 502  | `OJ_API_ERROR`              | 上游网络或其他服务错误         |
| 502  | `OJ_INVALID_RESPONSE`       | 上游响应无法解析或结构不合法      |
| 503  | `OJ_RATE_LIMITED`           | Codeforces 限流       |
| 504  | `OJ_API_TIMEOUT`            | Codeforces 请求超时     |

### GET /api/v1/oj-reports/contests

HTTP 200。使用[本人填报筛选项](#本人-oj-填报约定)，日期匹配 `contest_date`。只返回本人的 `MANUAL` 比赛补录，按比赛日期降序、同日按内部记录 ID 降序。

#### Response（data）

```json
[
    {
        "report_id": "3010",
        "account_id": "2001",
        "platform": "CODEFORCES",
        "oj_username": "example_handle",
        "contest_id": null,
        "contest_name": "训练赛",
        "contest_date": "2026-12-10",
        "contest_start_at": null,
        "contest_end_at": null,
        "participant_type": "UNKNOWN",
        "solved_count": 2,
        "total_problems": 5,
        "contest_rank": null,
        "penalty": null,
        "score": null,
        "old_rating": null,
        "new_rating": null,
        "contest_url": "https://example.org/contests/training",
        "upsolved_count": 0,
        "source": "MANUAL",
        "updated_at": "2026-12-11T03:23:00Z"
    }
]
```

`report_id` 是补录的系统主键，用于更正；`contest_id` 是可空的外部赛事标识。`updated_at` 是补录写入时间。

### POST /api/v1/oj-reports/contests

HTTP 201。通过 `platform`、`oj_username` 确定填报账号。成功后 `data` 为一个与上方单项同结构的对象。

#### Request

```json
{
    "platform": "CODEFORCES",
    "oj_username": "example_handle",
    "contest_name": "训练赛",
    "contest_date": "2026-12-10",
    "solved_count": 2,
    "total_problems": 5,
    "contest_url": "https://example.org/contests/training"
}
```

| 比赛字段 | 校验与缺省值 |
| --- | --- |
| `contest_name` | 必填字符串，去首尾空白后 1–256 个字符。 |
| `contest_date` | 必填上海比赛日期，`YYYY-MM-DD`，年份 1000–9999。 |
| `contest_id` | 可空外部 ID，提供时去首尾空白后 1–128 个字符。 |
| `contest_start_at`、`contest_end_at` | 可空的带时区 ISO 8601 时间。开始时刻的上海日期须与 `contest_date` 一致，结束时刻不得早于开始时刻，保存到毫秒。 |
| `participant_type` | 取公共 `ParticipantType` 枚举，省略或为 `null` 时使用 `UNKNOWN`。 |
| `solved_count`、`total_problems`、`penalty` | 可空的非负整数。 |
| `upsolved_count` | 非负整数，省略或为 `null` 时取 0。已知总题数时，赛中通过数（未知时按 0 校验）加赛后补题数不得超过总题数。 |
| `contest_rank` | 可空，提供时为大于等于 1 的整数。 |
| `score` | 可空数字，绝对值小于 100000000，最多 4 位小数（不计末尾的零）。 |
| `old_rating`、`new_rating` | 可空整数。 |
| `contest_url` | 可空，若提供则须为去首尾空白后最多 2048 个字符、含主机且不含用户信息的绝对 HTTP(S) URL。 |

相同账号、同参赛方式的同一非空外部 ID 只能有一条手填比赛。外部 ID 缺失时，同名同日可以分别创建。赛后补题数独立于赛中成绩，保存时不会叠加到日报。自动 Rating 采集仅使用自动比赛。

### PATCH /api/v1/oj-reports/contests/{report_id}

HTTP 200。路径使用 `report_id`。只接受上表中的比赛字段，按合并后的完整记录执行同一校验。省略字段保留原值，显式 `null` 清空可空字段或恢复上表缺省值。`account_id`、`platform`、`oj_username`、`report_id`、`source` 和 `updated_at` 均不可写。成功后 `data` 为更新后的完整补录对象。规范化后的值无变化时保留原更新时间。

#### Request

```json
{
    "upsolved_count": 1,
    "contest_url": null
}
```

#### 比赛写入错误

| HTTP | Code | 情形 |
| --- | --- | --- |
| 400 | `INVALID_REQUEST` | 请求字段、类型、路径 ID 或合并后的比赛数据非法。 |
| 400 | `INVALID_IDENTIFIER` | 创建时 OJ 用户名格式非法。 |
| 400 | `INVALID_PLATFORM` | 创建时平台不在填报枚举中。 |
| 404 | `CONTEST_REPORT_NOT_FOUND` | 更正目标不存在、属于其他成员或是自动比赛记录。 |
| 409 | `CONTEST_ALREADY_REPORTED` | 同账号、参赛方式和非空外部 ID 已有手填补录。 |

## 7. Attendance 考勤模块

### POST /api/v1/attendance-sessions

创建考勤场次

- Method: `POST`
- URL: `/api/v1/attendance-sessions`
- Authorization: `ADMIN`
- Success: HTTP 201

#### Request

```json
{
    "title": "晚间训练",
    "description": "日常集训",
    "start_at": "2026-12-03T19:00:00+08:00",
    "late_at": "2026-12-03T19:10:00+08:00",
    "end_at": "2026-12-03T19:30:00+08:00",
    "participant_user_ids": [
        "1001"
    ]
}
```

#### Response（data）

```json
{
    "id": "5001",
    "title": "晚间训练",
    "description": "日常集训",
    "created_by": "1002",
    "start_at": "2026-12-03T19:00:00+08:00",
    "late_at": "2026-12-03T19:10:00+08:00",
    "end_at": "2026-12-03T19:30:00+08:00",
    "status": "ACTIVE",
    "expected_count": 1
}
```

#### 业务规则

1. title 1–128 字符，description 可空至 512；late_at 可空。end_at > start_at，late_at 位于 [start_at,end_at)，end_at 必须晚于当前时间。
2. participant_user_ids 可省略（默认所有 ACTIVE 成员，不含管理员除非显式选择）；非空、去重，全部为有效用户。
3. 同事务创建场次及参与者 PENDING 记录；状态按时间确定，历史参与名单固定。

#### 错误响应（额外）

| HTTP | Code                      | Description |
| ---- | ------------------------- | ----------- |
| 400  | `INVALID_ATTENDANCE_TIME` | 考勤时间关系不合法   |
| 404  | `USER_NOT_FOUND`          | 用户不存在       |

### GET /api/v1/attendance-sessions

考勤场次列表

- Method: `GET`
- URL: `/api/v1/attendance-sessions`
- Authorization: `AUTHENTICATED`
- Success: HTTP 200

#### Request

Query: start_date、end_date、status、page、page_size（可选）。

#### Response（data）

```json
{
    "items": [
        {
            "id": "5001",
            "title": "晚间训练",
            "description": "日常集训",
            "created_by": "1002",
            "start_at": "2026-12-03T19:00:00+08:00",
            "late_at": "2026-12-03T19:10:00+08:00",
            "end_at": "2026-12-03T19:30:00+08:00",
            "status": "ACTIVE",
            "my_record": {
                "id": "6001",
                "user_id": "1001",
                "session_id": "5001",
                "status": "PRESENT",
                "check_in_at": "2026-12-03T19:05:00+08:00"
            }
        }
    ],
    "page": 1,
    "page_size": 20,
    "total": 1,
    "total_pages": 1
}
```

#### 业务规则

1. 普通成员只看自己参与的场次，管理员看全队；my_record 仅含本人记录，无则 null。
2. 以场次 start_at 的业务日期筛选；状态按服务端时间及提前关闭/取消状态确定。

#### 错误响应（额外）

| HTTP | Code                 | Description   |
| ---- | -------------------- | ------------- |
| 400  | `INVALID_DATE_RANGE` | 日期区间非法或超过允许范围 |
| 400  | `INVALID_STATUS`     | 状态枚举非法        |

### GET /api/v1/attendance-sessions/{session_id}

场次详情

- Method: `GET`
- URL: `/api/v1/attendance-sessions/{session_id}`
- Authorization: `AUTHENTICATED`
- Success: HTTP 200

#### Request

Path: session_id。

#### Response（data）

```json
{
    "id": "5001",
    "title": "晚间训练",
    "description": "日常集训",
    "created_by": "1002",
    "start_at": "2026-12-03T19:00:00+08:00",
    "late_at": "2026-12-03T19:10:00+08:00",
    "end_at": "2026-12-03T19:30:00+08:00",
    "status": "ACTIVE",
    "expected_count": 1,
    "present_count": 1,
    "late_count": 0,
    "absent_count": 0,
    "leave_count": 0,
    "my_record": {
        "id": "6001",
        "user_id": "1001",
        "session_id": "5001",
        "status": "PRESENT",
        "check_in_at": "2026-12-03T19:05:00+08:00"
    }
}
```

#### 业务规则

1. 普通成员须属于场次；仅返回本人考勤与场次汇总，不暴露他人请假理由。
2. 汇总实时从记录计算，不另存场次人数。取消场次汇总不进入出勤率。

#### 错误响应（额外）

| HTTP | Code                | Description  |
| ---- | ------------------- | ------------ |
| 404  | `SESSION_NOT_FOUND` | 考勤场次不存在      |
| 403  | `NOT_PARTICIPANT`   | 用户不是该考勤场次参与者 |

### POST /api/v1/attendance-sessions/{session_id}/check-in

本人签到

- Method: `POST`
- URL: `/api/v1/attendance-sessions/{session_id}/check-in`
- Authorization: `AUTHENTICATED`
- Success: HTTP 200

#### Request

Path: session_id；无请求体。

#### Response（data）

```json
{
    "id": "6001",
    "user_id": "1001",
    "session_id": "5001",
    "status": "PRESENT",
    "check_in_at": "2026-12-03T19:05:00+08:00"
}
```

#### 业务规则

1. 从 JWT 取本人 ID；服务端时间 [start_at,end_at) 内才允许签到。
2. late_at 非空且 now >= late_at 判迟到，否则正常；不接收客户端时间。
3. 已签到重复请求返回原签到结果，不更新 check_in_at；已登记请假者仍可在有效时段签到。
4. 事务锁定场次和考勤记录或等价原子条件更新，防止与场次结案并发冲突。

#### 错误响应（额外）

| HTTP | Code                          | Description  |
| ---- | ----------------------------- | ------------ |
| 404  | `SESSION_NOT_FOUND`           | 考勤场次不存在      |
| 403  | `NOT_PARTICIPANT`             | 用户不是该考勤场次参与者 |
| 409  | `SESSION_NOT_STARTED`         | 考勤尚未开始       |
| 409  | `SESSION_CLOSED`              | 考勤已截止或提前结束   |
| 409  | `SESSION_CANCELLED`           | 考勤已取消        |
| 409  | `ATTENDANCE_ALREADY_RECORDED` | 当前考勤结果不允许该操作 |

### POST /api/v1/attendance-leaves

登记本人按日请假。

- Authorization: `AUTHENTICATED`
- Success: HTTP 201（首次登记），HTTP 200（相同请求重试）。

请求仅接受 `leave_date`（上海时区日期，YYYY-MM-DD）和 `reason`（1～512 字符）。用户 ID 取自 JWT。响应返回 `id`、`user_id`、`leave_date`、`reason` 和 `created_at`。

每人每天一条，请假覆盖本人应参加且登记时尚未结案的同日场次。相同日期和理由重试返回原记录，同日另填理由返回 HTTP 409 `LEAVE_ALREADY_REQUESTED`。保留已签到结果，未签到场次在结案时记为 `LEAVE`。

### GET /api/v1/users/{user_id}/attendance-leaves

查询按日请假登记。

- Authorization: `SELF_OR_ADMIN`
- Success: HTTP 200。
- Query: `start_date`、`end_date`、`page`、`page_size`（可选，沿用公共规则）。

返回登记记录分页，字段同登记响应，按请假日期降序，同日按 ID 排序。理由仅本人和授权管理员可查。

### GET /api/v1/attendance-sessions/{session_id}/records

场次考勤明细

- Method: `GET`
- URL: `/api/v1/attendance-sessions/{session_id}/records`
- Authorization: `ADMIN`
- Success: HTTP 200

#### Request

Path: session_id；Query: status、page、page_size（可选）。

#### Response（data）

```json
{
    "items": [
        {
            "id": "6001",
            "user_id": "1001",
            "session_id": "5001",
            "status": "PRESENT",
            "check_in_at": "2026-12-03T19:05:00+08:00"
        }
    ],
    "page": 1,
    "page_size": 20,
    "total": 1,
    "total_pages": 1
}
```

#### 业务规则

1. 返回已固定参与人员的全部记录，可按考勤状态筛选；请假理由通过登记查询接口按权限获取。

#### 错误响应（额外）

| HTTP | Code                | Description |
| ---- | ------------------- | ----------- |
| 404  | `SESSION_NOT_FOUND` | 考勤场次不存在     |
| 400  | `INVALID_STATUS`    | 状态枚举非法      |

### POST /api/v1/attendance-sessions/{session_id}/close

提前结束考勤

- Method: `POST`
- URL: `/api/v1/attendance-sessions/{session_id}/close`
- Authorization: `ADMIN`
- Success: HTTP 200

#### Request

Path: session_id；无请求体。

#### Response（data）

```json
{
    "id": "5001",
    "title": "晚间训练",
    "description": "日常集训",
    "created_by": "1002",
    "start_at": "2026-12-03T19:00:00+08:00",
    "late_at": "2026-12-03T19:10:00+08:00",
    "end_at": "2026-12-03T19:30:00+08:00",
    "status": "CLOSED"
}
```

#### 业务规则

1. 允许已开始且未取消的场次提前结束，定时任务在截止时用同一规则结案。锁定场次并写入 `closed_at`。结案时间取提前关闭时间与签到截止时间中的较早者。保留已签到结果；未签到的参与者若在结案前已有同日登记则记 `LEAVE`，否则记 `ABSENT`。
2. 允许截止后补做结束操作；重复关闭幂等。

#### 错误响应（额外）

| HTTP | Code                  | Description |
| ---- | --------------------- | ----------- |
| 404  | `SESSION_NOT_FOUND`   | 考勤场次不存在     |
| 409  | `SESSION_NOT_STARTED` | 考勤尚未开始      |
| 409  | `SESSION_CANCELLED`   | 考勤已取消       |

### POST /api/v1/attendance-sessions/{session_id}/cancel

取消考勤

- Method: `POST`
- URL: `/api/v1/attendance-sessions/{session_id}/cancel`
- Authorization: `ADMIN`
- Success: HTTP 200

#### Request

Path: session_id；无请求体。

#### Response（data）

```json
{
    "id": "5001",
    "title": "晚间训练",
    "description": "日常集训",
    "created_by": "1002",
    "start_at": "2026-12-03T19:00:00+08:00",
    "late_at": "2026-12-03T19:10:00+08:00",
    "end_at": "2026-12-03T19:30:00+08:00",
    "status": "CANCELLED"
}
```

#### 业务规则

1. 仅尚未开始或进行中且未截止的场次可取消；重复取消幂等。
2. 保留已有签到和请假登记；取消场次不允许签到，也不进入出勤统计。

#### 错误响应（额外）

| HTTP | Code                       | Description |
| ---- | -------------------------- | ----------- |
| 404  | `SESSION_NOT_FOUND`        | 考勤场次不存在     |
| 409  | `SESSION_CLOSED`           | 考勤已截止或提前结束  |
| 409  | `INVALID_STATE_TRANSITION` | 不允许该状态转换    |

### PATCH /api/v1/attendance-records/{record_id}

管理员修正记录

- Method: `PATCH`
- URL: `/api/v1/attendance-records/{record_id}`
- Authorization: `ADMIN`
- Success: HTTP 200

#### Request

Path: record_id。

```json
{
    "status": "PRESENT",
    "check_in_at": "2026-12-03T19:05:00+08:00",
    "reason": "补录现场签到"
}
```

#### Response（data）

```json
{
    "id": "6001",
    "user_id": "1001",
    "session_id": "5001",
    "status": "PRESENT",
    "check_in_at": "2026-12-03T19:05:00+08:00"
}
```

#### 业务规则

1. 可修正为 PRESENT、LATE、ABSENT 或 LEAVE；修正考勤结果时保留按日请假登记。仅已结案场次可修正为 ABSENT 或 LEAVE。
2. 正常或迟到必须提供实际签到时间且符合场次时间规则；ABSENT 或 LEAVE 时 check_in_at=null。
3. 取消场次不可修正。`reason` 必填，1～512 字符。记录修正操作人、时间与原因，避免将请假理由写入操作日志。

#### 错误响应（额外）

| HTTP | Code                       | Description |
| ---- | -------------------------- | ----------- |
| 404  | `RECORD_NOT_FOUND`         | 考勤记录不存在     |
| 409  | `SESSION_CANCELLED`        | 考勤已取消       |
| 409  | `INVALID_STATE_TRANSITION` | 不允许该状态转换    |
| 400  | `INVALID_ATTENDANCE_TIME`  | 考勤时间关系不合法   |

### GET /api/v1/users/{user_id}/attendance-records

个人考勤历史

- Method: `GET`
- URL: `/api/v1/users/{user_id}/attendance-records`
- Authorization: `SELF_OR_ADMIN`
- Success: HTTP 200

#### Request

Path: user_id；Query: start_date、end_date、status、page、page_size（可选）。

#### Response（data）

```json
{
    "items": [
        {
            "id": "6001",
            "user_id": "1001",
            "session_id": "5001",
            "status": "PRESENT",
            "check_in_at": "2026-12-03T19:05:00+08:00",
            "session_title": "晚间训练",
            "session_start_at": "2026-12-03T19:00:00+08:00",
            "session_status": "ACTIVE"
        }
    ],
    "page": 1,
    "page_size": 20,
    "total": 1,
    "total_pages": 1
}
```

#### 业务规则

1. 通过 session.start_at 筛选统计区间；保留取消场次但标记，不纳入统计。
2. 请假理由通过按日登记接口查询。

#### 错误响应（额外）

| HTTP | Code                 | Description   |
| ---- | -------------------- | ------------- |
| 404  | `USER_NOT_FOUND`     | 用户不存在         |
| 400  | `INVALID_DATE_RANGE` | 日期区间非法或超过允许范围 |
| 400  | `INVALID_STATUS`     | 状态枚举非法        |

## 8. Analytics 训练分析模块

### 队内只读训练查询

以下三个接口使用 `Authorization: Bearer <token>`，成功返回 HTTP 200 和统一响应信封。调用方须为 `ACTIVE`。普通队员可查看本人和其他 `ACTIVE` 成员的公开训练数据，排行和趋势也只包含当前 `ACTIVE` 成员。

队内投影只返回成员 ID、昵称、训练计数与覆盖、排行、Rating 和可公开展示的比赛信息。联系方式、凭证、外部账号绑定详情及原始提交均排除在投影之外。改密码、改资料、绑定或解绑、同步和填报继续按各原接口的身份与资源归属校验。本节后续的旧版个人分析契约沿用 `SELF_OR_ADMIN`，旧版全队概览和同平台排行契约沿用 `ADMIN`。旧版 `solved_change` 仍按请求区间内的稳定题目标识去重。

#### 日期与错误响应

三个接口的 `start_date`、`end_date` 均可省略，默认值由各接口定义。显式传参时必须成对提供，格式为 `YYYY-MM-DD`，年份范围为 1000–9999。按 `Asia/Shanghai` 自然日计算 `[start_date, end_date)`，开始日计入，结束日排除，最多 366 天。前端日期选择包含结束日，发送时将所选结束日加一个自然日。例如界面选择 12 月 10 日至 12 月 12 日，查询传 `start_date=2026-12-10&end_date=2026-12-13`。

| HTTP | Code | 适用情况 |
| --- | --- | --- |
| 400 | `INVALID_DATE_RANGE` | 日期只提供一端、格式或日期非法、开始日不早于结束日，或区间超过 366 天。 |
| 400 | `INVALID_REQUEST` | 路径或筛选中的成员 ID 非法，或排行分页参数非法。 |
| 400 | `INVALID_PLATFORM` | 趋势的 `platform` 不是支持的枚举值。 |
| 401 | `UNAUTHORIZED`、`TOKEN_EXPIRED`、`TOKEN_REVOKED` | 缺少或无法校验 Token、Token 过期或被撤销。 |
| 403 | `ACCOUNT_INACTIVE`、`PASSWORD_CHANGE_REQUIRED` | 调用方非 `ACTIVE`，或须先修改临时密码。 |
| 404 | `USER_NOT_FOUND` | 概览目标不存在或非 `ACTIVE`。 |
| 500 | `INTERNAL_ERROR` | 未预期内部错误。 |
| 503 | `SERVICE_UNAVAILABLE` | 服务或数据库暂不可用。 |

成员 ID 使用无前导零的正十进制整数，最大为有符号 BIGINT 上限，JSON 响应以字符串返回。错误信封的 `data` 为 `null`。查询只读取本地已发布数据，OJ 取数失败和覆盖不足通过已知小计、缺值和覆盖字段体现。

#### 有效日报与覆盖

按成员、平台、外部账号标识和上海统计日选一份有效日报。Codeforces Handle 忽略大小写。同一组记录优先使用现存有效手填，其次使用可用自动日报（包括可派生的旧记录）。同等优先级取更新时间较新的记录，仍相同时取账号 ID 较大的记录。不同账号标识、平台和成员各自处理。没有独立日报的旧快照只有在整日提交覆盖可确认时，才从本地已去重的提交派生该日计数。若有缺少稳定题目 ID 的 AC，仍保留提交数，该账号的 AC 数为 `null`。累计快照的累计计数不参与日报加总。

手填保存覆盖同账号同日的旧日报。首次绑定回填和普通同步保留手填，包括绑定前以相同 Handle 手填的记录。仅当本人对当前有效 Codeforces 绑定发起[指定日主动获取](#post-apiv1oj-reportsdailyrefresh)，目标自然日已经结束，本次能确认整日覆盖并得到两项计数，且请求仍有覆盖资格时，才原子发布该日自动值并清除本成员同平台、同一 Handle 当天的旧手填字段。获取失败、覆盖不足、请求绑定失效或排队后同日再次手填时，保留当时的有效值。修订前遗留的重叠记录仅有 `AUTO` 来源，无法据此确认自动值来自主动获取，统计继续优先使用有效手填。符合上述条件的日期可以重新主动获取。复用现有日报、提交和比赛数据，本次无需数据库迁移。

概览的 `today`、`daily[]` 和趋势成员的 `daily[]` 共用下列字段。

| 字段 | 类型 | 含义 |
| --- | --- | --- |
| `statistic_date` | 日期字符串 | 上海统计日。 |
| `daily_submissions`、`daily_solved` | 整数或 `null` | 将该范围内的已知日报计数相加。AC 按账号的当日报表计数相加，跨日重复通过分别计数。 |
| `coverage` | 枚举字符串 | `COMPLETE` 表示所有纳入统计的日报两项计数均完整，`PARTIAL` 表示至少一项有已知值但整体覆盖不全，`MISSING` 表示两项均未知。 |
| `solved_complete` | 布尔值 | 当天有日报，且纳入统计的每份有效日报的 AC 数均已知。用此字段计算 AC 覆盖天数。 |
| `platforms` | 数组 | 每项含 `platform`、`daily_submissions`、`daily_solved`、`coverage`，按同一规则汇总该日该平台的数据。日期无记录时为 `[]`。 |

`0` 表示该计数已知为零。部分覆盖时每项计数分别求已知小计，某项全部未知时该项为 `null`。平台数组只列有记录的来源，缺少某个平台时无需补零。日序列按日期升序，每个请求日均有一项。缺日报的日期返回 `MISSING`、两个 `null` 和 `solved_complete=false`。

### GET /api/v1/analytics/training/users/{user_id}/overview

#### Request

路径参数 `user_id` 必填。查询参数 `start_date` 和 `end_date` 只限定 `daily`。省略时返回截至上海今天的 84 天，包含今天。独立的 `today` 始终返回今天，即使今天在所查日期区间外。

#### Response（data）

`totals` 汇总截至今天的全部可用历史日报。两个总计分别加总该指标的已知日报值，全无已知值时为 `null`。`recorded_days` 统计至少一项计数已知的天数（含部分覆盖），`covered_days` 统计 `solved_complete=true` 的天数。`recent_contests` 独立于日期筛选，无符合条件记录时为 `[]`。

假设上海今天为 2026-12-13，请求 `/api/v1/analytics/training/users/1001/overview?start_date=2026-12-12&end_date=2026-12-13`。

```json
{
    "user_id": "1001",
    "nickname": "Example",
    "start_date": "2026-12-12",
    "end_date": "2026-12-13",
    "totals": {
        "total_submissions": 8,
        "total_daily_solved": 3,
        "recorded_days": 1,
        "covered_days": 0
    },
    "today": {
        "statistic_date": "2026-12-13",
        "daily_submissions": null,
        "daily_solved": null,
        "coverage": "MISSING",
        "solved_complete": false,
        "platforms": []
    },
    "daily": [
        {
            "statistic_date": "2026-12-12",
            "daily_submissions": 8,
            "daily_solved": 3,
            "coverage": "PARTIAL",
            "solved_complete": false,
            "platforms": [
                {"platform": "CODEFORCES", "daily_submissions": 3, "daily_solved": null, "coverage": "PARTIAL"},
                {"platform": "ATCODER", "daily_submissions": 5, "daily_solved": 3, "coverage": "COMPLETE"}
            ]
        }
    ],
    "recent_contests": [
        {
            "platform": "CODEFORCES",
            "contest_name": "Example Round",
            "contest_date": "2026-12-10",
            "contest_url": "https://codeforces.com/contest/1900",
            "solved_count": 2,
            "total_problems": 5,
            "upsolved_count": 1,
            "pending_count": 2,
            "contest_rank": 1200,
            "rating_change": 0,
            "upsolved_covered_until": "2026-12-12T16:00:00Z"
        }
    ]
}
```

#### 近期比赛

- 按实际比赛日期倒序，同日按已知开始时间倒序，最多三场。手填取登记的比赛日期，自动记录取开始时刻的上海日期。未来比赛排除。自动记录须为核验账号下已发布的 Rated 记录，开始时刻须落在该账号已确认的提交覆盖内且早于解绑时间。时间或归属不足以满足这些条件时，自动记录不进入列表。
- `contest_url` 为可公开展示的绝对 HTTP(S) 地址，须有有效主机且无用户凭证。没有合格地址时为 `null`。Codeforces 正式自动记录有可识别的比赛 ID 时使用官方比赛链接。
- 自动记录与手填仅在同一 Codeforces 账号记录、同一比赛日、手填链接指向对应官方比赛且已填标识相符时归并。比赛身份、名次和 Rating 沿用自动记录。自动数值不足以算出待补题数时，可采用同场手填中能计算出待补题数的一组计数。若自动赛中 AC 缺失，也可采用匹配的手填赛中 AC 及其所在的一组计数。
- `solved_count` 为赛中 AC，`upsolved_count` 为赛后新增 AC。三个计数均已知、非负且赛中与赛后 AC 之和不超过 `total_problems` 时，`pending_count = total_problems - solved_count - upsolved_count`，否则为 `null`。名次可为 `null`。有赛前和赛后 Rating 时，`rating_change` 为赛后减赛前，可为负数或 0，缺任一值时为 `null`。
- 同步对每个账号最多尝试补足最近三场符合提交覆盖条件的 Rated 公开比赛题单，沿用现有上游限流及共享缓存。有效比赛起止时间须落在同步可确认的范围内。按稳定题目 ID 去重，赛中只计正式参赛的 AC，赛后移除已在赛中 AC 的题目。题单不可用、题目归属不可确认或未终判仍影响计数时，相应指标为 `null`。自动赛后计数有值时，`upsolved_covered_until` 给出提交覆盖的排除终点，为带时区 ISO 8601 字符串。手填计数没有该自动覆盖终点，返回 `null`。

### GET /api/v1/analytics/training/rankings

#### Request

| 查询参数 | 默认值 | 规则 |
| --- | --- | --- |
| `start_date`、`end_date` | 上海当天至次日 | 可查一天或多日。 |
| `page` | `1` | 正整数，最大 2147483647。 |
| `page_size` | `20` | 1–100。 |

#### Response（data）

每名当前 `ACTIVE` 成员有一行。`daily_solved` 为区间内各日 AC 的已知小计，无已知 AC 时为 `null`。`covered_days` 为 AC 完整天数，`expected_days` 为区间日数，两者相等时 `data_complete=true` 并给出正式 `rank`。缺覆盖的成员保留已知计数和覆盖天数，`rank=null`。

完整成员排在前面。同组按 AC 降序，未知值置后，同值按成员 ID 数值升序。完整成员同分共享名次，例如 1、1、3。先对全榜排名再分页，跨页并列名次相同。`total` 和 `total_pages` 包含无正式名次的成员，越界页返回空 `items`。

以下示例含两名并列第一的成员，另一名覆盖不完整的成员在第 2 页。请求 `/api/v1/analytics/training/rankings?start_date=2026-12-12&end_date=2026-12-13&page=1&page_size=2`。

```json
{
    "start_date": "2026-12-12",
    "end_date": "2026-12-13",
    "items": [
        {"user_id": "1002", "nickname": "Member A", "daily_solved": 0, "covered_days": 1, "expected_days": 1, "data_complete": true, "rank": 1},
        {"user_id": "1003", "nickname": "Member B", "daily_solved": 0, "covered_days": 1, "expected_days": 1, "data_complete": true, "rank": 1}
    ],
    "page": 1,
    "page_size": 2,
    "total": 3,
    "total_pages": 2
}
```

### GET /api/v1/analytics/training/trends

#### Request

| 查询参数 | 默认值 | 规则 |
| --- | --- | --- |
| `start_date`、`end_date` | 最近七个已结束的上海自然日 | 排除结束日默认为上海今天。 |
| `platform` | `CODEFORCES` | 只筛选 Rating 曲线。支持 `CODEFORCES`、`LUOGU`、`NOWCODER`、`ATCODER`、`LEETCODE`、`HUTOJ`、`QOJ`、`OTHER`，区分大小写。 |
| `user_id` | 所有当前 `ACTIVE` 成员 | 重复参数可筛选多名成员，例如 `user_id=1001&user_id=1002`。重复 ID 只返回一次，不存在或非 `ACTIVE` 的 ID 跳过。 |

#### Response（data）

`members` 按成员 ID 数值升序，无匹配成员时为 `[]`。成员的 `daily` 始终汇总各 OJ，每日可查看各 OJ 的已知贡献与覆盖。

`rating_before` 为区间开始日前最近可用且归属明确的 Rating 观测值，没有基准时为 `null`。Codeforces 使用已同步的 Rated 成绩，按比赛开始日归属，使用结算后的 Rating。该观测须在其账号的 Rating 覆盖内并早于解绑，作为基准时还要求覆盖抵达区间起点。其他平台使用明确填写的日报 Rating。

`rating_trend` 每日一项，按日期升序。若有基准，只使用同一账号的观测。无基准时仍可返回当日归属明确的 `rating`，`rating_change` 为 `null`。同日有多条同账号观测时使用最新一条，有冲突的账号归属或无观测时留空。观测和基准均已知时，`rating_change` 为当日 Rating 减 `rating_before`。缺值保留为 `null`，折线不补点。

请求 `/api/v1/analytics/training/trends?start_date=2026-12-12&end_date=2026-12-13&platform=ATCODER&user_id=1004`。

```json
{
    "start_date": "2026-12-12",
    "end_date": "2026-12-13",
    "platform": "ATCODER",
    "members": [
        {
            "user_id": "1004",
            "nickname": "Member C",
            "daily": [
                {
                    "statistic_date": "2026-12-12",
                    "daily_submissions": 6,
                    "daily_solved": 2,
                    "coverage": "COMPLETE",
                    "solved_complete": true,
                    "platforms": [
                        {"platform": "CODEFORCES", "daily_submissions": 4, "daily_solved": 2, "coverage": "COMPLETE"},
                        {"platform": "ATCODER", "daily_submissions": 2, "daily_solved": 0, "coverage": "COMPLETE"}
                    ]
                }
            ],
            "rating_before": null,
            "rating_trend": [
                {"statistic_date": "2026-12-12", "rating": 1200, "rating_change": null}
            ]
        }
    ]
}
```

### GET /api/v1/analytics/users/{user_id}/overview

个人训练总览与趋势

- Method: `GET`
- URL: `/api/v1/analytics/users/{user_id}/overview`
- Authorization: `SELF_OR_ADMIN`
- Success: HTTP 200

#### Request

Path: user_id；Query: start_date、end_date（可选，遵循全局日期规则）。

#### Response（data）

```json
{
    "user_id": "1001",
    "start_date": "2026-11-26",
    "end_date": "2026-12-03",
    "solved_change": 20,
    "submission_change": 30,
    "data_complete": true,
    "platforms": [
        {
            "account_id": "2001",
            "platform": "CODEFORCES",
            "rating_before": 1480,
            "rating_after": 1500,
            "rating_change": 20,
            "solved_change": 20,
            "submission_change": 30,
            "data_complete": true,
            "trend": [
                {
                    "statistic_date": "2026-12-02",
                    "total_solved": 350,
                    "total_submissions": 500,
                    "rating": 1500,
                    "difficulty_distribution": {
                        "800": 100,
                        "900": 50,
                        "unknown": 200
                    },
                    "source": "AUTO",
                    "data_complete": true,
                    "updated_at": "2026-12-03T00:05:00+08:00"
                }
            ]
        }
    ],
    "contest_count": 2,
    "contest_data_complete": true,
    "attendance": {
        "expected_count": 7,
        "present_count": 4,
        "late_count": 1,
        "absent_count": 1,
        "leave_count": 1,
        "attendance_rate": 0.714286,
        "on_time_rate": 0.571429,
        "leave_rate": 0.142857,
        "absence_rate": 0.142857
    }
}
```

#### 业务规则

1. 复用 `GET /api/v1/statistics/{user_id}` 的统计及完整性口径，附加比赛数量与考勤统计。前端切换日、周、月只需变更日期区间。
2. 考勤按已结束且未取消场次计算，出勤率=(PRESENT+LATE)/应到次数，请假计入应到次数。准时率、请假率、缺勤率分别由正常、请假、缺勤次数除以应到次数。分母为零时，各比率均返回 null。
3. `contest_count` 仅统计 `user.rating` 中的 Rated 记录，按比赛开始时间归属。Rating 历史或相关时间未确认时，返回 `contest_count=null` 与 `contest_data_complete=false`。此覆盖单独于提交统计的 `data_complete`。
4. 返回结构固定，不直接请求外部 OJ。

#### 错误响应（额外）

| HTTP | Code                 | Description   |
| ---- | -------------------- | ------------- |
| 404  | `USER_NOT_FOUND`     | 用户不存在         |
| 400  | `INVALID_DATE_RANGE` | 日期区间非法或超过允许范围 |

### GET /api/v1/analytics/training/weekly-report

管理员全队训练周报

- Method: `GET`
- URL: `/api/v1/analytics/training/weekly-report`
- Authorization: Bearer，当前状态为 `ACTIVE` 的 `ADMIN` 或 `SUPER_ADMIN`，且已完成首次改密
- Success: HTTP 200

#### Request

| Query | 类型 | 必填 | 说明 |
| --- | --- | --- | --- |
| `week_start` | string | 否 | 上海时间自然周的周一，格式为 `YYYY-MM-DD`，年份为 1000–9999。可查询已结束的历史周。省略参数时取最近一个已结束的自然周。 |

服务端按 `Asia/Shanghai` 时钟判断所选周是否结束。统计从周一 00:00（含）到下周一 00:00（不含）。例如上海时间 2026-12-13 的默认周为 2026-11-30 至 2026-12-06，到 2026-12-14 00:00 时切换为 2026-12-07 至 2026-12-13。

#### Response（data）

HTTP 200 使用第 1.3 节的 JSON 信封。下例为 `?week_start=2026-11-30` 的 `data` 示例。

```json
{
    "week_start": "2026-11-30",
    "week_end": "2026-12-06",
    "time_zone": "Asia/Shanghai",
    "team_size": 2,
    "members_with_reports": 1,
    "totals": {"submissions": 3, "daily_solved": 0, "coverage": {"recorded_slots": 2, "expected_slots": 14, "complete_slots": 1, "partial_slots": 1, "missing_slots": 12}},
    "daily": [
        {"statistic_date": "2026-11-30", "totals": {"submissions": 0, "daily_solved": 0, "coverage": {"recorded_slots": 1, "expected_slots": 2, "complete_slots": 1, "partial_slots": 0, "missing_slots": 1}}},
        {"statistic_date": "2026-12-01", "totals": {"submissions": 3, "daily_solved": null, "coverage": {"recorded_slots": 1, "expected_slots": 2, "complete_slots": 0, "partial_slots": 1, "missing_slots": 1}}},
        {"statistic_date": "2026-12-02", "totals": {"submissions": null, "daily_solved": null, "coverage": {"recorded_slots": 0, "expected_slots": 2, "complete_slots": 0, "partial_slots": 0, "missing_slots": 2}}},
        {"statistic_date": "2026-12-03", "totals": {"submissions": null, "daily_solved": null, "coverage": {"recorded_slots": 0, "expected_slots": 2, "complete_slots": 0, "partial_slots": 0, "missing_slots": 2}}},
        {"statistic_date": "2026-12-04", "totals": {"submissions": null, "daily_solved": null, "coverage": {"recorded_slots": 0, "expected_slots": 2, "complete_slots": 0, "partial_slots": 0, "missing_slots": 2}}},
        {"statistic_date": "2026-12-05", "totals": {"submissions": null, "daily_solved": null, "coverage": {"recorded_slots": 0, "expected_slots": 2, "complete_slots": 0, "partial_slots": 0, "missing_slots": 2}}},
        {"statistic_date": "2026-12-06", "totals": {"submissions": null, "daily_solved": null, "coverage": {"recorded_slots": 0, "expected_slots": 2, "complete_slots": 0, "partial_slots": 0, "missing_slots": 2}}}
    ],
    "members": [
        {"user_id": "1001", "nickname": "小林", "totals": {"submissions": 3, "daily_solved": 0, "coverage": {"recorded_slots": 2, "expected_slots": 7, "complete_slots": 1, "partial_slots": 1, "missing_slots": 5}}},
        {"user_id": "1002", "nickname": "小吴", "totals": {"submissions": null, "daily_solved": null, "coverage": {"recorded_slots": 0, "expected_slots": 7, "complete_slots": 0, "partial_slots": 0, "missing_slots": 7}}}
    ],
    "metric_description": "提交量与 AC 分别按各 OJ 有效日报相加。同一道题在不同日期通过时分别计入。",
    "summary": "已知提交 3 次，已知逐日 AC 合计 0 题次。1/2 名在队成员有日报数据，覆盖 2/14 个成员日。"
}
```

| 字段 | 说明 |
| --- | --- |
| `week_start`、`week_end`、`time_zone` | 周一和周日的日期，均含当天。时区固定为 `Asia/Shanghai`。 |
| `team_size`、`members_with_reports` | 当前在队人数，以及该周至少有一个完整或部分覆盖成员日的在队人数。 |
| `totals` | 全队全周汇总，含可空的 `submissions`、`daily_solved` 和覆盖对象 `coverage`。 |
| `daily` | 按日期升序的 7 项全队汇总。每项含 `statistic_date` 及同结构的 `totals`。 |
| `members` | 按用户 ID 升序的当前在队成员，包含整周无数据者。每项含字符串 `user_id`、`nickname` 及同结构的 `totals`。 |
| `metric_description`、`summary` | 中文统计口径及根据已知计数和覆盖生成的中文摘要。 |

#### 业务规则

1. 只读汇总本地已发布的训练日报，以查询时的 `ACTIVE` 名单为准，含在队管理员和超级管理员。沿用训练统计的日报归属、去重和历史兼容规则。同一日期、平台和账号仍有有效手填记录时，手填优先于普通自动同步。
2. 提交数与逐日 AC 分别按各 OJ 的有效日报累加。部分覆盖也计入已知值，同一题在不同日期通过时分别计入逐日 AC 合计。对每项指标，`null` 表示汇总范围内没有可确认值，`0` 表示已知小计为零，整周是否完整需结合覆盖判断。
3. 一个成员在一个日期占一个成员日。`expected_slots` 在全队周汇总中为 `team_size × 7`，在全队日汇总中为 `team_size`，在成员周汇总中为 7。两项指标均无可确认值时，该成员日计入 `missing_slots`。有效日报汇总为完整覆盖时计入 `complete_slots`，其余有已知值的成员日计入 `partial_slots`。因此 `recorded_slots = complete_slots + partial_slots`，`missing_slots = expected_slots - recorded_slots`。

#### 错误响应

| HTTP | Code | Description |
| --- | --- | --- |
| 400 | `INVALID_DATE_RANGE` | `week_start` 为空字符串、日期非法、日期并非周一，或所选周尚未结束。 |
| 403 | `FORBIDDEN` | 当前账号为普通队员。 |
| 403 | `ACCOUNT_INACTIVE` | 当前账号不可用。 |
| 403 | `PASSWORD_CHANGE_REQUIRED` | 当前账号须先修改临时密码。 |

缺少、无效、已过期或已撤销的会话沿用公共 HTTP 401 认证错误。错误信封的 `data` 为 `null`。

### GET /api/v1/analytics/overview

全队训练总览

- Method: `GET`
- URL: `/api/v1/analytics/overview`
- Authorization: `ADMIN`
- Success: HTTP 200

#### Request

Query: start_date、end_date（可选）。

#### Response（data）

```json
{
    "start_date": "2026-11-26",
    "end_date": "2026-12-03",
    "active_member_count": 30,
    "solved_change": null,
    "attendance": {
        "expected_count": 7,
        "present_count": 4,
        "late_count": 1,
        "absent_count": 1,
        "leave_count": 1,
        "attendance_rate": 0.714286,
        "on_time_rate": 0.571429,
        "leave_rate": 0.142857,
        "absence_rate": 0.142857
    },
    "platforms": [
        {
            "platform": "CODEFORCES",
            "covered_member_count": 20,
            "average_rating": 1500.0,
            "rated_member_count": 18,
            "solved_change": 200,
            "data_complete": false
        }
    ]
}
```

#### 业务规则

1. 默认当前 ACTIVE 成员；历史考勤按这些成员的场次记录计算，页面标明当前成员口径。
2. Codeforces 平均 Rating 只计算有已知期末 Rating 的成员。`rated_member_count` 为参加平均值计算的人数。
3. 顶层 `solved_change` 仅在成员范围完整时返回总量，否则为 `null`。平台项 `solved_change` 为可确认的覆盖成员小计，无可确认成员时为 `null`。同时返回覆盖人数与完整性。

#### 错误响应（额外）

| HTTP | Code                 | Description   |
| ---- | -------------------- | ------------- |
| 400  | `INVALID_DATE_RANGE` | 日期区间非法或超过允许范围 |

### GET /api/v1/analytics/rankings

同平台成员排名

- Method: `GET`
- URL: `/api/v1/analytics/rankings`
- Authorization: `ADMIN`
- Success: HTTP 200

#### Request

Query: platform（必填），start_date、end_date、metric（RATING/SOLVED_CHANGE/RATING_CHANGE，默认 RATING）、page、page_size（可选）。

#### Response（data）

```json
{
    "items": [
        {
            "user_id": "1001",
            "nickname": "Member A",
            "account_id": "2001",
            "rating": 1500,
            "rating_change": 20,
            "solved_change": 20,
            "rank": 1,
            "data_complete": true
        }
    ],
    "page": 1,
    "page_size": 20,
    "total": 1,
    "total_pages": 1
}
```

#### 业务规则

1. 比较当前 ACTIVE 成员的 Codeforces 数据。使用本地已发布快照的期末 Rating 或周期增量，沿用周期统计的边界与完整性口径。
2. 未知指标排名为 null、置后；相同数值并列名次，user_id 用作稳定次序。未绑定者也可返回 account_id=null。

#### 错误响应（额外）

| HTTP | Code                 | Description   |
| ---- | -------------------- | ------------- |
| 400  | `INVALID_PLATFORM`   | 平台枚举不受支持      |
| 400  | `INVALID_DATE_RANGE` | 日期区间非法或超过允许范围 |

### GET /api/v1/analytics/users/{user_id}/abilities

算法训练画像（P1）

- Method: `GET`
- URL: `/api/v1/analytics/users/{user_id}/abilities`
- Authorization: `SELF_OR_ADMIN`
- Success: HTTP 200

#### Request

Path: user_id；Query: platform（必填）、start_date、end_date（可选）。

#### Response（data）

```json
{
    "platform": "CODEFORCES",
    "data_complete": true,
    "tags": [
        {
            "tag": "math",
            "solved_count": 10
        }
    ],
    "difficulty_distribution": {
        "800": 10,
        "900": 5
    }
}
```

#### 业务规则

1. 按区间通过题目统计标签、难度；多标签允许重复归类，不代表实际能力评分。
2. P1 画像使用 Codeforces 原始题目 `tags` 和 `problem.rating`。纳入区间内已通过并按题目标识去重的题目，未知难度归 `unknown`。数据不足时 `data_complete=false`。

#### 错误响应（额外）

| HTTP | Code                 | Description   |
| ---- | -------------------- | ------------- |
| 404  | `USER_NOT_FOUND`     | 用户不存在         |
| 400  | `INVALID_PLATFORM`   | 平台枚举不受支持      |
| 400  | `INVALID_DATE_RANGE` | 日期区间非法或超过允许范围 |

## 9. Report 报告模块

### GET /api/v1/reports/users/{user_id}

实时个人训练报告

- Method: `GET`
- URL: `/api/v1/reports/users/{user_id}`
- Authorization: `SELF_OR_ADMIN`
- Success: HTTP 200

#### Request

Path: user_id；Query: start_date、end_date（必填）。

#### Response（data）

```json
{
    "title": "个人训练报告",
    "generated_at": "2026-12-03T20:00:00+08:00",
    "report": {
        "user_id": "1001",
        "start_date": "2026-11-26",
        "end_date": "2026-12-03",
        "solved_change": 20,
        "submission_change": 30,
        "data_complete": true,
        "platforms": [
            {
                "account_id": "2001",
                "platform": "CODEFORCES",
                "rating_before": 1480,
                "rating_after": 1500,
                "rating_change": 20,
                "solved_change": 20,
                "submission_change": 30,
                "data_complete": true,
                "trend": [
                    {
                        "statistic_date": "2026-12-02",
                        "total_solved": 350,
                        "total_submissions": 500,
                        "rating": 1500,
                        "difficulty_distribution": {
                            "800": 100,
                            "900": 50,
                            "unknown": 200
                        },
                        "source": "AUTO",
                        "data_complete": true,
                        "updated_at": "2026-12-03T00:05:00+08:00"
                    }
                ]
            }
        ],
        "contest_count": 2,
        "contest_data_complete": true,
        "attendance": {
            "expected_count": 7,
            "present_count": 4,
            "late_count": 1,
            "absent_count": 1,
            "leave_count": 1,
            "attendance_rate": 0.714286,
            "on_time_rate": 0.571429,
            "leave_rate": 0.142857,
            "absence_rate": 0.142857
        }
    },
    "summary": "本周期记录显示训练量有所增长。"
}
```

#### 业务规则

1. 复用 `GET /api/v1/analytics/users/{user_id}/overview` 的数据聚合，生成确定性文本总结。报告继承 Codeforces Rated 比赛范围和完整性口径，不要求接入 AI。
2. 不入库、不创建 user_docu；后续若需要归档再增加实体。
3. 首版返回 JSON，由前端打印或复制；PDF/Excel 导出作为 P1 扩展，不承诺当前已实现。

#### 错误响应（额外）

| HTTP | Code                 | Description   |
| ---- | -------------------- | ------------- |
| 404  | `USER_NOT_FOUND`     | 用户不存在         |
| 400  | `INVALID_DATE_RANGE` | 日期区间非法或超过允许范围 |

## 10. 全局业务错误码字典

| HTTP | Code                          | Description             |
| ---- | ----------------------------- | ----------------------- |
| 400  | `INVALID_ATTENDANCE_TIME`     | 考勤时间关系不合法               |
| 400  | `INVALID_DATE_RANGE`          | 日期区间非法或超过允许范围           |
| 400  | `INVALID_IDENTIFIER`          | OJ 账号标识格式非法             |
| 400  | `INVALID_PASSWORD`            | 新密码不符合密码规则              |
| 400  | `INVALID_PLATFORM`            | 平台枚举不受支持                |
| 400  | `INVALID_REQUEST`             | 请求体、查询参数或路径参数非法         |
| 400  | `INVALID_ROLE`                | 角色枚举非法                  |
| 400  | `INVALID_STATISTIC`           | 训练统计值不合法                |
| 400  | `INVALID_STATUS`              | 状态枚举非法                  |
| 400  | `OLD_PASSWORD_INCORRECT`      | 原密码错误                   |
| 400  | `PASSWORD_UNCHANGED`          | 新旧密码相同                  |
| 401  | `INVALID_CREDENTIALS`         | 用户名或密码错误                |
| 401  | `TOKEN_EXPIRED`               | JWT 已过期                 |
| 401  | `TOKEN_REVOKED`               | JWT 版本已失效               |
| 401  | `UNAUTHORIZED`                | 缺少或无法验证 JWT             |
| 403  | `ACCOUNT_INACTIVE`            | 用户账号不可用                 |
| 403  | `FORBIDDEN`                   | 权限不足                    |
| 403  | `NOT_PARTICIPANT`             | 用户不是该考勤场次参与者            |
| 403  | `PASSWORD_CHANGE_REQUIRED`    | 必须先修改临时密码               |
| 404  | `CONTEST_NOT_FOUND`           | 本地未找到指定比赛记录             |
| 404  | `EXTERNAL_ACCOUNT_NOT_FOUND`  | 外部 OJ 明确返回账号不存在         |
| 404  | `OJ_ACCOUNT_NOT_FOUND`        | 本地 OJ 账号不存在             |
| 404  | `RECORD_NOT_FOUND`            | 考勤记录不存在                 |
| 404  | `SESSION_NOT_FOUND`           | 考勤场次不存在                 |
| 404  | `USER_NOT_FOUND`              | 用户不存在                   |
| 409  | `ACCOUNT_UNBOUND`             | 账号已解绑，不能执行写入或同步         |
| 409  | `ATTENDANCE_ALREADY_RECORDED` | 当前考勤结果不允许该操作            |
| 409  | `EMAIL_ALREADY_EXISTS`        | 邮箱重复                    |
| 409  | `INVALID_STATE_TRANSITION`    | 不允许该状态转换                |
| 409  | `LEAVE_ALREADY_REQUESTED`     | 已有同日请假登记且理由不同                |
| 409  | `OJ_ACCOUNT_ALREADY_BOUND`    | 该外部账号已被其他成员绑定           |
| 409  | `PLATFORM_ALREADY_BOUND`      | 用户已绑定该平台的其他账号           |
| 409  | `PROTECTED_SUPER_ADMIN`       | 不允许修改唯一超级管理员的角色或停用其账号   |
| 409  | `SESSION_CANCELLED`           | 考勤已取消                   |
| 409  | `SESSION_CLOSED`              | 考勤已截止或提前结束              |
| 409  | `SESSION_NOT_STARTED`         | 考勤尚未开始                  |
| 409  | `SYNC_IN_PROGRESS`            | 账号已有同步任务                |
| 409  | `USERNAME_ALREADY_EXISTS`     | 登录用户名重复                 |
| 422  | `OJ_CAPABILITY_UNSUPPORTED`   | 参数有效，请求能力或参赛类型超出已开放功能范围 |
| 429  | `RATE_LIMITED`                | 客户端请求触发本系统的限流           |
| 500  | `INTERNAL_ERROR`              | 未预期的内部错误                |
| 502  | `OJ_API_ERROR`                | Codeforces 网络故障或其他上游错误  |
| 502  | `OJ_INVALID_RESPONSE`         | Codeforces 响应无法解析或结构不合法 |
| 502  | `OJ_STANDINGS_UNAVAILABLE`    | 符合范围的官方榜单不可访问（P1）       |
| 503  | `OJ_RATE_LIMITED`             | Codeforces 上游限流         |
| 503  | `SERVICE_UNAVAILABLE`         | 服务或任务队列暂不可用             |
| 504  | `OJ_API_TIMEOUT`              | Codeforces 请求超时         |

## 11. 数据库设计及待确认项

已确认的字段与约束见 [数据库设计](database.md)。认证使用 `user.token_ver`，数据库约束限制唯一 `SUPER_ADMIN`。考勤按日请假保存在 `attendance_leave`，由场次结案时匹配。有效绑定约束、解绑时间、覆盖区间和 Rating 结算时间均以数据库设计为准。

后续需确认共享比赛元数据的存储方式、P1 榜单字段的精度和同步失败重试的具体配置。

## 12. 实施与验收顺序

1. Auth 与 User：公开队员注册及登录衔接、重复注册和越权字段拒绝、管理员开户与重置权限、本人改密、角色层级、退出及两条密码路径的旧 JWT 失效、临时密码限制；具体场景见第 2 节。
2. Attendance：场次、预创建记录、签到、按日请假、截止任务、并发幂等。
3. OJ Account：验证 Codeforces 有效绑定唯一性、解绑和重绑的归属、全局限流和异步失败状态。
4. Statistic / Submission：验证组合题目 ID、区间内过题去重、重评修正、日期边界、30 日回填及覆盖不足。
5. Contest / Analytics / Report：验证 Rated 记录覆盖、可空比赛元数据、Rating 历史、日周月统计、本地成员排名及报告复用。
6. P1 扩展包括公开官方榜单的同场队内对比、算法训练画像和可选账号预览。

全局验收：所有接口权限测试、无效 JWT、路径越权、重复请求、并发状态更新、时间边界、数据缺失、外部 API 超时、数据库约束异常映射；实际 OpenAPI 描述必须与确认后的本文一致。
