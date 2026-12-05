# ACM 集训队管理系统 API 接口文档

## 1. 全局规范

### 1.1 Base URL

统一 `/api/v1`，以下接口标题和 URL 均使用完整路由。HTTP JSON 请求使用 `Content-Type: application/json`，GET 请求仅使用路径和查询参数，不使用请求体。路径不带末尾斜杠。HTTPS 部署，Nginx 反代保留前缀。

### 1.2 Authorization

`Authorization: Bearer <token>`。JWT 校验签名、算法白名单、exp、issuer、audience；从 sub 获取用户 ID，从 ver 校验用户表 token_ver（实际字段名以数据库文档为准）。每次鉴权查询当前账号状态、角色和 token_ver；JWT 不持久化。首版仅 Access Token，过期重新登录。登录接口公开，其他接口默认需要认证。

| 权限            | 说明                          |
| ------------- | --------------------------- |
| PUBLIC        | 无需 JWT                      |
| AUTHENTICATED | 已认证、有效账号                    |
| SELF_OR_ADMIN | 资源所属本人或 ADMIN / SUPER_ADMIN |
| ADMIN         | ADMIN 或 SUPER_ADMIN         |
| SUPER_ADMIN   | 唯一超级管理员                     |

仅 SUPER_ADMIN 管理普通管理员角色；ADMIN 不得修改其他管理员或超级管理员的账号、密码、状态或绑定，SUPER_ADMIN 可管理 ADMIN/MEMBER。唯一超级管理员通过安全初始化创建，不可停用、退队或降级，不在代码或迁移脚本硬编码密码。所有本人操作取 JWT 身份；路径指定目标时必须验证资源归属。临时密码强制修改期间仅允许登录、auth/me、修改密码。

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
- 所有 start_date/end_date 使用左闭右开区间；日期区间须同时提供，start_date < end_date，默认最近 7 个自然日（含今天），最多 366 天。历史全量查询可分页，不直接返回无限数组。
- 新密码建议至少 12 字符，BCrypt UTF-8 长度不得超过 72 字节，不截断、不记录；登录密码不做新密码长度规则以外的强度判断。用户名 1–64 字符，邮箱符合格式且不超过 255，昵称 1–64 字符。grade 为入学年份。

### 1.6 公共枚举

| 枚举               | 值                                                                                                                                      |
| ---------------- | -------------------------------------------------------------------------------------------------------------------------------------- |
| UserRole         | SUPER_ADMIN, ADMIN, MEMBER                                                                                                             |
| UserStatus       | ACTIVE, DISABLED, RETIRED                                                                                                              |
| OjPlatform       | CODEFORCES                                                                                                                             |
| SyncStatus       | PENDING, RUNNING, SUCCESS, FAILED                                                                                                      |
| SyncMode         | FULL, INCREMENTAL                                                                                                                      |
| BindingStatus    | ACTIVE, UNBOUND                                                                                                                        |
| StatisticSource  | AUTO（首版）；MANUAL（P1 预留）                                                                                                                 |
| SnapshotType     | CAPTURED, RECONSTRUCTED（P1 手动快照为 null）                                                                                                 |
| Verdict          | ACCEPTED, WRONG_ANSWER, TIME_LIMIT_EXCEEDED, MEMORY_LIMIT_EXCEEDED, RUNTIME_ERROR, COMPILATION_ERROR, PENDING, PARTIAL, OTHER, UNKNOWN |
| ParticipantType  | OFFICIAL, VIRTUAL, PRACTICE, OUT_OF_COMPETITION, MANAGER, OTHER, UNKNOWN                                                               |
| ContestType      | CF, ICPC, IOI                                                                                                                          |
| SessionStatus    | SCHEDULED, ACTIVE, CLOSED, CANCELLED                                                                                                   |
| AttendanceStatus | PENDING, PRESENT, LATE, ABSENT, LEAVE                                                                                                  |
| LeaveStatus      | NONE, PENDING, APPROVED, REJECTED                                                                                                      |

### 1.7 公共错误与接口描述

所有接口默认适用 INVALID_REQUEST、RATE_LIMITED、INTERNAL_ERROR、SERVICE_UNAVAILABLE；认证接口另适用 UNAUTHORIZED、TOKEN_EXPIRED、TOKEN_REVOKED、ACCOUNT_INACTIVE、PASSWORD_CHANGE_REQUIRED（允许改密的接口除外）、FORBIDDEN。各接口下只列额外业务错误，完整映射见末尾。Req 中的字段若未注明可选则为必填。响应示例中的数组仅展示结构，不代表实际数据。

### 1.8 数据一致性

创建、更新必须由 Service 控制事务；唯一冲突转为 409。外部 HTTP 请求不放入长数据库事务。OJ 同步幂等，定时任务和手动入口共享 Service，不经内部 HTTP 自调用。禁止直接将数据库 Entity 作为响应。所有写接口检查账号及资源权限。

## 2. Auth 认证模块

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
2. 失败时不区分用户名不存在和密码错误；限流。
3. 前端根据角色与 must_change_password 决定跳转，不由 API 执行页面跳转。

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

1. 验证原密码、新密码规则与不相同。
2. 同一事务更新 password_hash、tokenver + 1、must_change_password=false；并发改密使用条件更新或行锁。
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

1. 检查目标角色和权限；不用于修改本人密码。
2. 更新密码哈希、tokenver、must_change_password=true，旧 JWT 失效。
3. 临时密码通过可信渠道通知本人，不通过日志返回。

#### 错误响应（额外）

| HTTP | Code                    | Description           |
| ---- | ----------------------- | --------------------- |
| 404  | `USER_NOT_FOUND`        | 用户不存在                 |
| 400  | `INVALID_PASSWORD`      | 新密码不符合密码规则            |
| 409  | `PROTECTED_SUPER_ADMIN` | 不允许修改唯一超级管理员的角色或停用其账号 |

## 3. User 模块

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
2. 状态实际变化时递增 tokenver；保留历史数据，停用和退队账号不能登录或自动同步。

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
2. 实际变化时递增 tokenver，保留历史。

#### 错误响应（额外）

| HTTP | Code                    | Description           |
| ---- | ----------------------- | --------------------- |
| 404  | `USER_NOT_FOUND`        | 用户不存在                 |
| 400  | `INVALID_ROLE`          | 角色枚举非法                |
| 409  | `PROTECTED_SUPER_ADMIN` | 不允许修改唯一超级管理员的角色或停用其账号 |

## 4. OJ Account 模块

接入 Codeforces 官方公开 API。平台能力由 `GET /api/v1/oj-platforms` 发布。绑定、周期同步和统计均使用公开数据。

### Codeforces 账号字段

| API 字段                          | 来源和规则                                                      |
| ------------------------------- | ---------------------------------------------------------- |
| `identifier`                    | 绑定请求的 Handle，沿用已有字段名。去除首尾空白后长度为 1–128，拒绝空白字符、分号及完整 URL。    |
| `oj_username`                   | `user.info` 返回的规范 Handle。查重按规范 Handle 忽略大小写，回显官方大小写。       |
| `oj_user_id`                    | Codeforces `User` 无独立账号 ID，固定为 `null`。                     |
| `current_rating` / `max_rating` | `rating` / `maxRating`，JSON 整数。缺失时为 `null`。                |
| `rating_title` / `avatar_url`   | `rank` / `avatar`。前者是 Rating 称号，后者是头像 URL。缺失时为 `null`。     |
| `history_complete`              | 是否已完成当前绑定的可访问提交历史全量覆盖。初始为 `false`。只凭最新提交 ID 或最近同步时间无法确认覆盖。 |
| `last_synced_at`                | 最近一次成功发布该账号同步结果的时间。首次成功前为 `null`。                          |

预览和绑定使用 `user.info` 验证公开 Handle，可通过 `checkHistoricHandles=true` 查找曾用 Handle。后续读取以核验后的官方 Handle 为准。系统无需用户提供 Codeforces 密码、Cookie 或 API 密钥。见 [Codeforces 用户接口](https://codeforces.com/apiHelp/methods) 和 [User 对象](https://codeforces.com/apiHelp/objects)。

### 全量与增量同步

1. 首次绑定在事务提交后入队。未确认完整历史时执行 `FULL`。确认后，每日任务在统计时区次日零点后排队，和手动触发走同一增量流程。每个账号最多有一个待执行或运行中的任务。提交结果前复核账号身份、绑定状态及本地用户状态。
2. 全量同步用 `user.info` 更新资料，用 `user.status` 从 `from=1` 按页读取公开提交，扫至成功返回空页，再复扫首页变化并核验分页接续。上游以提交 ID 降序返回，偏移分页会因新提交移动。分页保留重叠并校验相邻页锚点，重复提交按 `(account_id, submission_id)` 幂等更新。锚点丢失时从可验证位置重扫，无法验证时继续全量补齐。仅在覆盖确认后设置 `history_complete=true`。错误、超时或达任务预算时保留可恢复进度，不能视为扫完。
3. 增量从最新页开始，扫描至上次成功同步的已知边界，并继续读取重叠范围以更新近期评测结果。到不了可信边界时回到全量补齐流程。按数值比较上游提交 ID，API 仍以字符串传输。定期复查未终判提交和较早的历史区间。重新评测改变首 AC 或题目难度时重算受影响快照。超出复查范围的旧评测变化可能稍后才反映。
4. 全量与增量均刷新 `user.rating` 的可访问 Rating 历史，按账号与比赛 ID 更新，只有完整成功的结果才能用于修订已发布记录。`contest.list?gym=false` 的比赛元数据为全队共享缓存，元数据暂缺时仍可发布 Rating 记录，比赛时间及类型字段返回 `null`。
5. 提交、Rating 历史及快照按同一次成功同步发布，之后才推进成功边界和 `last_synced_at`。部分成功或失败时保留上一次成功发布的数据。任务失败不抹掉已验证的旧覆盖，发现历史缺口时撤销受影响范围的完整性。统计、训练分析和报告从本地已发布结果读取。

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

1. 首版列表只有 `CODEFORCES`。`STATISTIC` 由系统本地聚合，`CONTEST` 对应 Rated 比赛记录，`RATING` 对应 Rating 历史。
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
    "rating_title": "specialist",
    "avatar_url": "https://example.com/codeforces-avatar.png"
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
    "avatar_url": "https://example.com/codeforces-avatar.png",
    "binding_status": "ACTIVE",
    "sync_status": "PENDING",
    "history_complete": false,
    "last_synced_at": null,
    "created_at": "2026-12-01T10:00:00+08:00",
    "updated_at": "2026-12-01T10:00:00+08:00"
}
```

#### 业务规则

1. 用 `user.info` 核验 Handle 后创建绑定。`identifier` 保存输入的标识，`oj_username` 保存官方返回的 Handle。
2. 每用户最多一个 ACTIVE Codeforces 账号，同一规范 Handle 不得同时归属多名成员。账号归属由管理者人工确认。
3. 相同用户重复绑定同一规范 Handle 返回 HTTP 200 和原记录。已有其他 ACTIVE 账号或该 Handle 已归属其他成员时返回相应的 HTTP 409。
4. 事务提交后安排首次全量同步。绑定成功时的 `PENDING` 代表同步仍待完成。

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
        "avatar_url": "https://example.com/codeforces-avatar.png",
        "binding_status": "ACTIVE",
        "sync_status": "SUCCESS",
        "history_complete": true,
        "last_synced_at": "2026-12-03T00:05:00+08:00",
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
    "avatar_url": "https://example.com/codeforces-avatar.png",
    "binding_status": "ACTIVE",
    "sync_status": "SUCCESS",
    "history_complete": true,
    "last_synced_at": "2026-12-03T00:05:00+08:00",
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

1. 逻辑解绑，不物理删除；绑定状态改为 UNBOUND，记录解绑时间，停止同步。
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

1. 后台任务被接受后返回 HTTP 202。服务端按历史覆盖选择 `FULL` 或 `INCREMENTAL`，与每日任务使用同一账号互斥和上游限流规则。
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
    "sync_mode": "INCREMENTAL",
    "history_complete": true,
    "last_synced_at": "2026-12-03T00:05:00+08:00",
    "last_error_code": "OJ_API_TIMEOUT",
    "last_error_message": "Codeforces 请求超时"
}
```

#### 业务规则

1. 已授权的状态查询固定返回 HTTP 200。`sync_status` 表示最新任务状态，`sync_mode` 在任务模式未确定时为 `null`。`last_synced_at` 始终是最近一次成功发布时间。
2. 最近任务为 `FAILED` 时返回业务错误码与经过处理的说明，其余状态下 `last_error_code` 和 `last_error_message` 为 `null`。异步上游失败不会更改此前的 HTTP 202。
3. `history_complete` 只表示已验证的可访问提交历史覆盖，不代表当前任务成功，也不表示每项资料或比赛元数据都可获取。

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

1. 仅为 ACTIVE 用户的 ACTIVE Codeforces 绑定入队，已有待执行或运行任务的账号计入 `skipped_count`。按账号选择全量或增量。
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

- 统计时区为 `Asia/Shanghai`。单日为当日零点至次日零点，周从周一开始，月按自然月。调用方使用同一 `start_date` / `end_date` 契约传入日、周或月的左闭右开区间。
- 快照以 `statistic_date` 次日零点为截点。累计提交与过题使用截点前数据，历史 Rating 取截点前最后一条 `RatingChange.newRating`，按 `rating_updated_at` 定位。首次 Rating 结算之前返回 `null`，不使用当前 Rating 或首条记录的 `oldRating` 倒填。没有 Rated 历史的账号 Rating 为 `null`，其他指标仍可完整。
- `source=AUTO` 保留原有来源枚举。`snapshot_type=CAPTURED` 表示每日任务按当日截点发布的快照。`RECONSTRUCTED` 表示之后根据提交和 Rating 历史回填或重算的快照。`updated_at` 是实际写入时间。重建使用同步时可获取的终判和题目元数据，过去的评测和难度可能与原日采集结果不同。
- 首次全量同步完成后，首版默认回填最近 90 个已结束自然日，并生成首日前一天的累计基线。累计量仍使用早于回填窗口的可访问历史。更早区间若有已验证的本地历史，可按同一规则重建，无法确认覆盖时按缺失返回。当前未结束日不发布日终快照。
- `data_complete` 表示当前接口范围内计算所需的数据已发布且覆盖可确认，周期累计变化需要区间边界和累计基线可用。快照可带已知字段，口径无法确认的统计字段返回 `null`。未经同步的空结果与已确认的零通过数用 `data_complete` 和 `null` 区分。已知没有 Rating 或某题难度未知并不单独构成历史缺口。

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
                    "snapshot_type": "CAPTURED",
                    "data_complete": true,
                    "updated_at": "2026-12-03T00:05:00+08:00"
                }
            ]
        }
    ]
}
```

#### 业务规则

1. 日、周、月共用此接口与响应结构。`solved_change`、`submission_change` 分别使用 `end_date` 前一日与 `start_date` 前一日的累计值差，`rating_before` 和 `rating_after` 为对应的账号边界 Rating。任一所需边界无法确认时，受影响差值为 `null`。Rating 涨幅要求两个 Rating 都已知。
2. 趋势按日升序。缺失日以该日 `statistic_date`、其余快照字段 `null` 和 `data_complete=false` 返回。累计值不按日求和，未完成的当日不使用实时值代替日终数据。
3. `platforms` 保留原数组结构。指定 `account_id` 时按该账号统计；未指定时，已解绑账号只参与其原绑定期间。首次绑定的可访问历史可回溯至绑定日前，后续重绑不得把同一自然日或旧账号历史重复计入。历史数据保留在原账号下。
4. 总增量只汇总已覆盖且无重叠的账号时段，Rating 分账号展示。存在未知时段时，总增量为 `null` 且 `data_complete=false`。无符合条件的账号时 `platforms=[]` 且总指标为 `null`。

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
            "snapshot_type": "CAPTURED",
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
2. 数据是该 Codeforces 账号的累计公开训练量，包含可确认的绑定日前历史。对应快照累计字段无法确认时返回 `null`。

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
        "snapshot_type": "CAPTURED",
        "data_complete": true,
        "updated_at": "2026-12-03T00:05:00+08:00"
    }
]
```

#### 业务规则

1. 返回已结束日期的已发布快照，按日期升序，包含采集快照和历史重建快照。无快照的日期不返回记录，调用方可用 `statistic_date` 识别缺口。
2. 使用 `snapshot_type` 识别来源细分，使用 `data_complete` 判断该日累计统计覆盖。

#### 错误响应（额外）

| HTTP | Code                   | Description   |
| ---- | ---------------------- | ------------- |
| 404  | `OJ_ACCOUNT_NOT_FOUND` | 本地 OJ 账号不存在   |
| 400  | `INVALID_DATE_RANGE`   | 日期区间非法或超过允许范围 |

### PUT /api/v1/oj-accounts/{account_id}/statistics/{date}

手动填报日快照

- Method: `PUT`
- URL: `/api/v1/oj-accounts/{account_id}/statistics/{date}`
- Authorization: `SELF_OR_ADMIN`
- Success: HTTP 201（创建）/ 200（更新，P1 预留）

本路由为 P1 预留。首版不开放手动填报，日快照由自动同步与历史回填提供。

#### Request

Path: account_id、date（YYYY-MM-DD）。Body 为完整快照，未知值显式 null；至少一项有效。

```json
{
    "total_solved": 350,
    "total_submissions": 500,
    "rating": 1500,
    "difficulty_distribution": {
        "800": 100,
        "unknown": 250
    }
}
```

#### Response（data）

```json
{
    "statistic_date": "2026-12-02",
    "total_solved": 350,
    "total_submissions": 500,
    "rating": 1500,
    "difficulty_distribution": {
        "800": 100,
        "unknown": 250
    },
    "source": "MANUAL",
    "snapshot_type": null,
    "data_complete": false,
    "updated_at": "2026-12-03T00:05:00+08:00"
}
```

#### 业务规则

1. 按账号、日期唯一键 Upsert，首次创建 201，覆盖手动记录 200。
2. 只接受累计数据；非负整数、难度分布为非负整数映射，已知难度总和不得超过 total_solved；Rating 可空。
3. 不可填未来日期或不属于绑定有效期的日期，不覆盖 AUTO 记录；自动采集可在有效采集后替换 MANUAL，但不得累加。
4. 历史计数可能因平台修正下降，保留事实值并标记异常，不默默钳制为零。

#### 错误响应（额外）

| HTTP | Code                       | Description     |
| ---- | -------------------------- | --------------- |
| 404  | `OJ_ACCOUNT_NOT_FOUND`     | 本地 OJ 账号不存在     |
| 409  | `ACCOUNT_UNBOUND`          | 账号已解绑，不能执行写入或同步 |
| 400  | `INVALID_STATISTIC`        | 训练统计值不合法        |
| 409  | `AUTO_STATISTIC_PROTECTED` | 不能覆盖自动采集的统计记录   |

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

首次通过题目统计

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
            "first_ac_at": "2026-12-02T15:00:00+08:00"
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

1. 先按账号和稳定 `problem_id` 在全历史找最早的 `ACCEPTED` 提交，再按 `first_ac_at` 使用请求日期筛选。时间相同取数值较小的提交 ID。重复通过不增加题数。难度筛选沿用整数字符串，标签可重叠。
2. 只有可验证所需提交历史及首次通过时才返回 `data_complete=true`。历史未完整时列表仅显示已知结果，`first_ac_at` 可能在补齐后提前。无法构造稳定题目 ID 的通过记录不参与去重，受影响范围标记不完整。

#### 错误响应（额外）

| HTTP | Code                   | Description   |
| ---- | ---------------------- | ------------- |
| 404  | `OJ_ACCOUNT_NOT_FOUND` | 本地 OJ 账号不存在   |
| 400  | `INVALID_DATE_RANGE`   | 日期区间非法或超过允许范围 |

## 6. OJ Contest 模块

### 首版比赛来源与字段

首版个人比赛列表、详情和训练分析中的比赛计数只覆盖 `user.rating` 返回的 Rated 参赛记录，包括 Rating 差值恰好为 0 的记录。未产生 Rating 记录的比赛、虚拟参赛、赛后补题、Gym 和私有赛事不在首版个人比赛覆盖内。Rating 历史由比赛列表分页提供，`rating_updated_at` 是绘制 Rating 曲线的时间轴。见 [Codeforces Rating 历史接口](https://codeforces.com/apiHelp/methods) 和 [RatingChange 对象](https://codeforces.com/apiHelp/objects)。

| API 字段                                                 | 来源和首版规则                                                                                                                           |
| ------------------------------------------------------ | --------------------------------------------------------------------------------------------------------------------------------- |
| `contest_id` / `contest_name`                          | `user.rating` 的 `contestId` / `contestName`，外部 ID 为字符串。                                                                           |
| `contest_rank`                                         | `user.rating` 的 `rank`，为 Rating 结算时的排名。                                                                                           |
| `old_rating` / `new_rating` / `rating_change`          | `oldRating` / `newRating` / `newRating - oldRating`。保留上游 `oldRating` 原值。                                                          |
| `rating_updated_at`                                    | `ratingUpdateTimeSeconds` 转为带时区 ISO 8601。                                                                                         |
| `participant_type`                                     | 首版 Rated 记录为 `OFFICIAL`。                                                                                                          |
| `contest_start_at` / `contest_end_at` / `contest_type` | 共享 `contest.list?gym=false` 元数据按 `contest_id` 匹配。开始时间取 `startTimeSeconds`，结束时间为开始时间加 `durationSeconds`，类型取 `type`。各字段缺失时为 `null`。 |
| `solved_count` / `score` / `penalty`                   | `user.rating` 无这些值，首版保留字段并返回 `null`。P1 榜单按下文契约补充。                                                                                 |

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

1. 默认按 `rating_updated_at` 降序，时间相同按 `contest_id` 的数值降序。有日期筛选时按 `contest_start_at` 归属。待补开始时间的记录可在无日期筛选的列表查看，涉及这些记录的日期筛选标记 `data_complete=false`。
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
                "check_in_at": "2026-12-03T19:05:00+08:00",
                "leave_status": "NONE",
                "leave_reason": null,
                "leave_requested_at": null,
                "reviewed_by": null,
                "reviewed_at": null,
                "review_comment": null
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
    "pending_count": 0,
    "my_record": {
        "id": "6001",
        "user_id": "1001",
        "session_id": "5001",
        "status": "PRESENT",
        "check_in_at": "2026-12-03T19:05:00+08:00",
        "leave_status": "NONE",
        "leave_reason": null,
        "leave_requested_at": null,
        "reviewed_by": null,
        "reviewed_at": null,
        "review_comment": null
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
    "check_in_at": "2026-12-03T19:05:00+08:00",
    "leave_status": "NONE",
    "leave_reason": null,
    "leave_requested_at": null,
    "reviewed_by": null,
    "reviewed_at": null,
    "review_comment": null
}
```

#### 业务规则

1. 从 JWT 取本人 ID；服务端时间 [start_at,end_at) 内才允许签到。
2. late_at 非空且 now >= late_at 判迟到，否则正常；不接收客户端时间。
3. 已签到重复请求返回原签到结果，不更新 check_in_at；已批准或待审批请假不能签到。
4. 事务锁定场次和考勤记录或等价原子条件更新，防止与关闭、审批并发冲突。

#### 错误响应（额外）

| HTTP | Code                          | Description  |
| ---- | ----------------------------- | ------------ |
| 404  | `SESSION_NOT_FOUND`           | 考勤场次不存在      |
| 403  | `NOT_PARTICIPANT`             | 用户不是该考勤场次参与者 |
| 409  | `SESSION_NOT_STARTED`         | 考勤尚未开始       |
| 409  | `SESSION_CLOSED`              | 考勤已截止或提前结束   |
| 409  | `SESSION_CANCELLED`           | 考勤已取消        |
| 409  | `LEAVE_ALREADY_APPROVED`      | 请假已批准，不能签到   |
| 409  | `LEAVE_PENDING`               | 请假等待审批，不能签到  |
| 409  | `ATTENDANCE_ALREADY_RECORDED` | 当前考勤结果不允许该操作 |

### POST /api/v1/attendance-sessions/{session_id}/leave

本人请假

- Method: `POST`
- URL: `/api/v1/attendance-sessions/{session_id}/leave`
- Authorization: `AUTHENTICATED`
- Success: HTTP 200

#### Request

Path: session_id。

```json
{
    "leave_reason": "个人事务"
}
```

#### Response（data）

```json
{
    "id": "6001",
    "user_id": "1001",
    "session_id": "5001",
    "status": "PENDING",
    "check_in_at": null,
    "leave_status": "PENDING",
    "leave_reason": "个人事务",
    "leave_requested_at": "2026-12-03T18:30:00+08:00",
    "reviewed_by": null,
    "reviewed_at": null,
    "review_comment": null
}
```

#### 业务规则

1. 截止前可申请（包括尚未开始）；理由 1–512 字符。
2. 仅 PENDING 考勤允许申请；首版每场最多一份申请，重复同内容返回原结果，不同内容冲突。
3. 审批前不改变考勤结果；截止后待审批者可暂记 ABSENT，审批通过可改为 LEAVE。

#### 错误响应（额外）

| HTTP | Code                          | Description  |
| ---- | ----------------------------- | ------------ |
| 404  | `SESSION_NOT_FOUND`           | 考勤场次不存在      |
| 403  | `NOT_PARTICIPANT`             | 用户不是该考勤场次参与者 |
| 409  | `SESSION_CLOSED`              | 考勤已截止或提前结束   |
| 409  | `SESSION_CANCELLED`           | 考勤已取消        |
| 409  | `ATTENDANCE_ALREADY_RECORDED` | 当前考勤结果不允许该操作 |
| 409  | `LEAVE_ALREADY_REQUESTED`     | 已经提交请假申请     |

### GET /api/v1/attendance-sessions/{session_id}/records

场次考勤明细

- Method: `GET`
- URL: `/api/v1/attendance-sessions/{session_id}/records`
- Authorization: `ADMIN`
- Success: HTTP 200

#### Request

Path: session_id；Query: status、leave_status、page、page_size（可选）。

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
            "leave_status": "NONE",
            "leave_reason": null,
            "leave_requested_at": null,
            "reviewed_by": null,
            "reviewed_at": null,
            "review_comment": null
        }
    ],
    "page": 1,
    "page_size": 20,
    "total": 1,
    "total_pages": 1
}
```

#### 业务规则

1. 返回已固定参与人员的全部记录，可过滤未签到及待审批；敏感请假理由仅授权管理员查看。

#### 错误响应（额外）

| HTTP | Code                | Description |
| ---- | ------------------- | ----------- |
| 404  | `SESSION_NOT_FOUND` | 考勤场次不存在     |
| 400  | `INVALID_STATUS`    | 状态枚举非法      |

### GET /api/v1/attendance-records/leaves

请假审批队列

- Method: `GET`
- URL: `/api/v1/attendance-records/leaves`
- Authorization: `ADMIN`
- Success: HTTP 200

#### Request

Query: leave_status（默认 PENDING）、session_id、page、page_size（可选）。

#### Response（data）

```json
{
    "items": [
        {
            "id": "6001",
            "user_id": "1001",
            "session_id": "5001",
            "status": "PENDING",
            "check_in_at": null,
            "leave_status": "PENDING",
            "leave_reason": "个人事务",
            "leave_requested_at": null,
            "reviewed_by": null,
            "reviewed_at": null,
            "review_comment": null
        }
    ],
    "page": 1,
    "page_size": 20,
    "total": 1,
    "total_pages": 1
}
```

#### 业务规则

1. 按申请时间升序，排除已取消场次，支持查看历史审批。

#### 错误响应（额外）

| HTTP | Code                | Description |
| ---- | ------------------- | ----------- |
| 400  | `INVALID_STATUS`    | 状态枚举非法      |
| 404  | `SESSION_NOT_FOUND` | 考勤场次不存在     |

### POST /api/v1/attendance-records/{record_id}/review

审批请假

- Method: `POST`
- URL: `/api/v1/attendance-records/{record_id}/review`
- Authorization: `ADMIN`
- Success: HTTP 200

#### Request

Path: record_id。

```json
{
    "decision": "APPROVED",
    "review_comment": "同意"
}
```

#### Response（data）

```json
{
    "id": "6001",
    "user_id": "1001",
    "session_id": "5001",
    "status": "LEAVE",
    "check_in_at": null,
    "leave_status": "APPROVED",
    "leave_reason": "个人事务",
    "leave_requested_at": null,
    "reviewed_by": "1002",
    "reviewed_at": "2026-12-03T19:00:00+08:00",
    "review_comment": "同意"
}
```

#### 业务规则

1. decision 为 APPROVED 或 REJECTED，comment 可空、最长 512。只审批 PENDING 申请，取消场次不可审批。
2. 批准将考勤改为 LEAVE；驳回根据是否已截止设置 PENDING 或 ABSENT。
3. 同事务写审批状态、人员、时间、意见与考勤结果；重复审批相同决定返回现有结果，不同决定冲突。

#### 错误响应（额外）

| HTTP | Code                       | Description  |
| ---- | -------------------------- | ------------ |
| 404  | `RECORD_NOT_FOUND`         | 考勤记录不存在      |
| 409  | `LEAVE_NOT_PENDING`        | 请假申请不处于待审批状态 |
| 409  | `SESSION_CANCELLED`        | 考勤已取消        |
| 409  | `INVALID_STATE_TRANSITION` | 不允许该状态转换     |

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

1. 只允许已开始且未取消场次结束；锁定场次，批量将 PENDING 改为 ABSENT（含待审批请假）；已签到及已批准请假保持不变。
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
2. 保留已有签到和申请记录，不再允许签到、审批；不进入出勤统计。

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
    "check_in_at": "2026-12-03T19:05:00+08:00"
}
```

#### Response（data）

```json
{
    "id": "6001",
    "user_id": "1001",
    "session_id": "5001",
    "status": "PRESENT",
    "check_in_at": "2026-12-03T19:05:00+08:00",
    "leave_status": "NONE",
    "leave_reason": null,
    "leave_requested_at": null,
    "reviewed_by": null,
    "reviewed_at": null,
    "review_comment": null
}
```

#### 业务规则

1. status 仅 PRESENT/LATE/ABSENT；LEAVE 走审批。已批准或待审批请假不能直接覆盖。
2. 正常或迟到必须提供实际签到时间且符合场次时间规则；ABSENT 时 check_in_at=null。
3. 取消场次不可修正；未结束场次不手工标记 ABSENT；管理员操作记录安全日志（不含请假理由）。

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
            "leave_status": "NONE",
            "leave_reason": null,
            "leave_requested_at": null,
            "reviewed_by": null,
            "reviewed_at": null,
            "review_comment": null,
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
2. 本人和授权管理者可查看自己的或目标用户请假信息。

#### 错误响应（额外）

| HTTP | Code                 | Description   |
| ---- | -------------------- | ------------- |
| 404  | `USER_NOT_FOUND`     | 用户不存在         |
| 400  | `INVALID_DATE_RANGE` | 日期区间非法或超过允许范围 |
| 400  | `INVALID_STATUS`     | 状态枚举非法        |

## 8. Analytics 训练分析模块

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
                    "snapshot_type": "CAPTURED",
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
        "pending_count": 0,
        "attendance_rate": 0.714286
    }
}
```

#### 业务规则

1. 复用 `GET /api/v1/statistics/{user_id}` 的统计及完整性口径，附加比赛数量与考勤统计。前端切换日、周、月只需变更日期区间。
2. 考勤按已结束且未取消场次计算，出勤率=(PRESENT+LATE)/应到次数，批准请假仍计入分母（暂定）；分母为零返回 null。待审批需额外标记，后续审批可修正历史。
3. `contest_count` 仅统计 `user.rating` 中的 Rated 记录，按比赛开始时间归属。Rating 历史或相关时间未确认时，返回 `contest_count=null` 与 `contest_data_complete=false`。此覆盖单独于提交统计的 `data_complete`。
4. 返回结构固定，不直接请求外部 OJ。

#### 错误响应（额外）

| HTTP | Code                 | Description   |
| ---- | -------------------- | ------------- |
| 404  | `USER_NOT_FOUND`     | 用户不存在         |
| 400  | `INVALID_DATE_RANGE` | 日期区间非法或超过允许范围 |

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
        "pending_count": 0,
        "attendance_rate": 0.714286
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

1. 按首次 AC 题目统计标签、难度；多标签允许重复归类，不代表实际能力评分。
2. P1 画像使用 Codeforces 原始题目 `tags` 和 `problem.rating`。只纳入全历史首次通过落入区间的题目，未知难度归 `unknown`。数据不足时 `data_complete=false`。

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
                        "snapshot_type": "CAPTURED",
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
            "pending_count": 0,
            "attendance_rate": 0.714286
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
| 409  | `AUTO_STATISTIC_PROTECTED`    | 不能覆盖自动采集的统计记录           |
| 409  | `EMAIL_ALREADY_EXISTS`        | 邮箱重复                    |
| 409  | `INVALID_STATE_TRANSITION`    | 不允许该状态转换                |
| 409  | `LEAVE_ALREADY_APPROVED`      | 请假已批准，不能签到              |
| 409  | `LEAVE_ALREADY_REQUESTED`     | 已经提交请假申请                |
| 409  | `LEAVE_NOT_PENDING`           | 请假申请不处于待审批状态            |
| 409  | `LEAVE_PENDING`               | 请假等待审批，不能签到             |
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

## 11. 数据库设计待确认项

下表供后续数据库设计确认。字段类型、存储位置和索引方案由数据库设计决定。

| 对象                                     | 建议增量或确认事项                                                                                                               |
| -------------------------------------- | ----------------------------------------------------------------------------------------------------------------------- |
| user                                   | tokenver INT DEFAULT 0；must_change_password BOOLEAN DEFAULT FALSE；角色增加 SUPER_ADMIN；用户名唯一、非空邮箱唯一                         |
| oj_account                             | 确认 `identifier`、规范 Handle、解绑和同步状态的存储方案。`oj_user_id` 可空。确定是否缓存 `max_rating`、`rating_title` 和 `avatar_url`。               |
| oj_account 唯一约束                        | 原 UNIQUE(user_id, platform) 与保留解绑历史冲突；建议仅 ACTIVE 绑定唯一（MySQL 可用生成列 + UNIQUE，非 ACTIVE 映射 NULL），并在事务中处理并发；同一外部账号历史归属不随重绑迁移 |
| oj_statistic                           | 确认按账号与日期唯一、Rating 和累计字段可空、日期截点、`snapshot_type`、覆盖标记，以及实际写入时间与采集时间的保存方式。                                                 |
| oj_submission                          | 确认组合 `problem_id` 的长度、可空性、历史键迁移及索引。确认账号内提交唯一键、重评更新、`contest_id` 与 `participant_type` 的保存方式。难度字符串或数值存储待定，API 对外保持字符串。    |
| oj_contest_record / oj_contests        | 确认实际表名、账号与外部比赛 ID 唯一约束、Rating 结算时间与排名、共享比赛元数据的存储方式，以及 `contest_type`、开赛时间和 P1 成绩字段的可空性及得分精度。                            |
| attendance_session                     | created_by BIGINT；id 或 session_id 以数据库文档为准；时间约束；若提前结束需要真实关闭时间，建议 closed_at（可空）                                          |
| attendance_record / attendance_records | 统一实际表名；请假审批字段、理由、时间、审批人、意见；UNIQUE(session_id,user_id)                                                                   |
| 同步状态及完整性                               | 确认任务互斥、断点、最近成功的数值提交边界、`history_complete`、提交和 Rating 各自的覆盖范围、失败码以及一致发布所需的持久化或推导方案。                                       |

原有待确认项包括管理员是否参加默认考勤、请假是否剔除出勤率分母、是否允许重新请假。还需确认账号改名或重绑的历史归属与落库方式、P1 手动快照替换规则、默认统计区间和历史回填窗口的配置方式。

## 12. 实施与验收顺序

1. Auth 与 User：认证、角色层级、旧 JWT 失效、临时密码限制。
2. Attendance：场次、预创建记录、签到、请假、审批、截止任务、并发幂等。
3. OJ Account：验证 Codeforces 绑定、全量续跑、增量接续、全局限流和异步失败状态。
4. Statistic / Submission：验证组合题目 ID、首次 AC、重评修正、日期边界、90 日回填及缺失基线。
5. Contest / Analytics / Report：验证 Rated 记录覆盖、可空比赛元数据、Rating 历史、日周月统计、本地成员排名及报告复用。
6. P1 扩展包括公开官方榜单的同场队内对比、算法训练画像、可选账号预览和手动日快照。

全局验收：所有接口权限测试、无效 JWT、路径越权、重复请求、并发状态更新、时间边界、数据缺失、外部 API 超时、数据库约束异常映射；实际 OpenAPI 描述必须与确认后的本文一致。
