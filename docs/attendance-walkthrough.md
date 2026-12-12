# 考勤模块实现导读

本文面向熟悉 Go、初学 Java 的课设读者。阅读顺序是：先沿用户操作走通调用链，再看前端、认证、控制器、业务服务和数据库，最后用时间例子解释边界并完成演示。

本文以考勤 PR #5 的后端提交 `4625b61d9ab3ab5d5bf06dd00bb5bcdd4fcf11ae` 为实现基线。[PR #5](https://github.com/IzayoiSakuye/ATMS/pull/5) · [API 第 7 节](api.md#7-attendance-考勤模块) · [数据库设计](database.md)

## 1. 先走通一次操作

核心单位是“场次”。管理员建场时就生成每名参与者的 `PENDING` 记录；队员签到会更新自己的这条记录；结案只把剩余 `PENDING` 归为 `LEAVE` 或 `ABSENT`。

```mermaid
sequenceDiagram
    participant A as 管理员 /admin/attendance
    participant M as 队员 /attendance
    participant F as 前端 API 与 Bearer 请求
    participant G as AuthSecurity 认证主体
    participant C as AttendanceController
    participant T as Spring 定时调度器
    participant S as AttendanceService / AttendanceClosing
    participant R as AttendanceRepository
    participant D as MySQL
    A->>F: 创建场次和参与范围
    F->>G: HTTP + Bearer Token
    G->>C: 已认证 Session
    C->>S: create(actor, request)
    S->>R: 选定有效参与者、插入场次及 PENDING
    R->>D: 同一事务提交
    D-->>A: 经各层返回场次和 expected_count
    M->>F: 按上海日期查询、本人签到或按日请假
    F->>G: 每次请求重新认证
    G->>C: Session 提供本人 ID 和当前角色
    C->>S: sessions / checkIn / requestLeave
    S->>R: 校验可见性；签到先锁场次再更新本人记录
    R->>D: 查询或事务写入
    D-->>M: 经各层返回本人记录，页面回显
    A->>F: 手动结束
    F->>G: 手动请求鉴权
    G->>C: 管理员 Session
    C->>S: close
    S->>R: 场次锁内结算剩余 PENDING，写 closed_at
    R->>D: 原子提交 CLOSED 与结果
    T->>S: closeDueSessions（后台独立触发）
    S->>R: finishExpired 开启事务、锁内重查到期并结算
    R->>D: 原子提交 CLOSED 与结果
    M->>F: 查询本人历史
    F->>G: Bearer Token
    G->>C: 本人 Session
    C->>S: history
    S->>R: 必要时补结，再查历史
    R->>D: 按场次开始日期查询
    D-->>M: 经各层返回最终结果及场次状态
```

图中返回箭头是各层响应的简写，浏览器不直接连接数据库。取消和修正也经过相同认证链，但调用不同业务方法：

| 用户动作 | 前端入口和实际请求函数 | 服务端入口 → 持久化动作 | 页面如何变化 |
| --- | --- | --- | --- |
| 管理员建场 | `AdminSessionForm.submit` → `createSession` | `AttendanceController.create` → `AttendanceService.create` → `activeParticipants`、`insertSession` | `AdminAttendanceView.created` 切到新场次上海日期，刷新列表 |
| 队员查看、签到 | `AttendanceView` → `listSessions`；`submitCheckIn` → `checkIn` | `sessions` 查询本人参与场次；`checkIn` 锁场次、读本人记录、`updateEntry` | 用响应中的状态和签到时间替换当前记录 |
| 按日请假 | `MemberLeaveDialog.submit` → `registerLeave` | `requestLeave` → `insertLeave`、`leave` | 成功后提示登记日期；此时不立即改场次记录 |
| 查询本人记录 | `MemberHistoryDialog` → `listHistory` / `listLeaves` | `history` / `leaves` → 权限检查、分页查询 | 弹窗切换考勤记录与请假登记 |
| 手动结束 | `AdminSessionAction.submit` → `changeSessionState(..., 'close')` | `close` → `settleLocked` → `closeSession` | 响应确认结束后更新列表并刷新 |
| 到期自动结束 | 无需浏览器请求 | `closeDueSessions` → `finishExpired` → `settleLocked` | 页面再次查询取得结果；部分查询也会主动补结 |
| 取消场次 | `AdminSessionAction.submit` → `changeSessionState(..., 'cancel')` | `cancel` → `cancelSession` | 场次显示取消，历史记录保留 |
| 修正记录 | `AdminSessionRecords.submit` → `correctRecord` | `AttendanceController.correct` → `AttendanceService.correct`（锁场次、必要时结案、`validateCorrection`）→ `AttendanceRepository.correctEntry` | 用响应替换该记录，显示修正成功 |

## 2. 前端：从路由到请求，再回到页面

### 2.1 路由与会话

[router.ts](../frontend/src/router.ts) 的 `createAppRouter` 创建路由，内部 `redirectFor` 同时供导航守卫和会话变化监听使用：

- 登录后进入 `/me`，在 [AccountView.vue](../frontend/src/views/AccountView.vue) 点击“我的考勤”进入 `/attendance`。该路由要求已登录、已取得本人身份且无需首改。
- 管理员从 `/me` 进入 `/admin/users`，再从 [AdminUsersView.vue](../frontend/src/views/AdminUsersView.vue) 进入 `/admin/attendance`。后台路由还要求 `canManageUsers`。
- 退出、身份或首改标记变化时，路由监听重新决定可访问入口。令牌仅保留在前端内存，刷新页面需重新登录。

[useAuthSession.ts](../frontend/src/composables/useAuthSession.ts) 中 `signIn` 登录并调用 `loadIdentity` 读取 `/auth/me`；`canManageUsers` 使用这个接口确认的角色。业务页面通过 `withSession(operation)` 取得当前 Token 执行请求。它拒绝缺少身份或待首改的会话，也丢弃退出、换会话后才返回的旧响应。`handleSessionFailure` 处理 401、账号停用和必须改密。

这些判断用于页面导流、减少误操作。服务端仍逐次检查身份和业务权限，修改地址栏或请求参数不能代替服务端授权。

### 2.2 请求复用与数据类型

[api/attendance.ts](../frontend/src/api/attendance.ts) 定义 `AttendanceSession`、`AttendanceRecord`、`AttendanceLeave` 和 `Page<T>`，并集中封装上一节列出的请求函数。它没有独立的出勤判定算法。

内部 `attendanceRequest<T>` 调用共用 [request.ts](../frontend/src/api/request.ts) 的 `request<T>`，要求响应必须有 `data`。后者拼接 `/api/v1`，添加 `Authorization: Bearer ...`，为 JSON 请求体添加 Content-Type，合并调用方取消信号和 10 秒超时，检查 HTTP 状态与 `code/message/data` 信封，最后返回 `data`。`attendanceErrorMessage` 将业务错误码转成中文提示，其他错误沿用认证模块。

主键始终用字符串传输，避免 JavaScript `number` 无法精确表示全部 BIGINT。前端请求中用户 ID 只用于授权查询；签到和登记请假的本人 ID 由后端安全主体提供。

[useAttendanceList.ts](../frontend/src/views/attendance/useAttendanceList.ts) 的 `useAttendanceList(load, query)` 共用分页、刷新、loading 和错误处理。筛选变化清除旧结果并回第 1 页；`watch` 清理回调中断旧请求，避免快速切换日期后旧响应覆盖新列表。`refresh` 增加修订计数重新触发加载。[AttendancePagination.vue](../frontend/src/views/attendance/AttendancePagination.vue) 提供分页按钮。

### 2.3 日期、个人页与弹窗

[dates.ts](../frontend/src/views/attendance/dates.ts) 的 `shanghaiDate` 按上海时区初始化当天；`dayRange(day)` 返回当天到次日的日期字符串，次日为排他上界；`displayTime` 固定显示上海时间；`shanghaiTimestamp` 将 datetime-local 的墙上时间加上 `+08:00`。日期筛选不依赖浏览器本地时区。

[AttendanceView.vue](../frontend/src/views/AttendanceView.vue) 使用 `listSessions` 查询选中日期。管理员的列表 API 可看所有场次，但这个个人页面会过滤没有 `my_record` 的场次，只留下自己参与的场次。

`canCheckIn` 控制按钮显示，`submitCheckIn` 防止页面重复提交，成功后按响应更新记录，失败则提示并刷新。有未开始或进行中的场次时，页面每 30 秒重新查询一次；离开页面清除计时器。按钮条件中允许 `LEAVE`，但服务端实际要求未签到记录为 `PENDING`：登记请假本身不会把记录改成 `LEAVE`，已经结案的请假记录也不会因此获准签到。

[MemberLeaveDialog.vue](../frontend/src/views/attendance/MemberLeaveDialog.vue) 的 `submit` 发送日期和理由，只有服务端确认才发出 `saved` 并关闭；失败保留输入。[MemberHistoryDialog.vue](../frontend/src/views/attendance/MemberHistoryDialog.vue) 按传入日期分别调用 `listHistory` 和 `listLeaves`，显示结果、取消标记或本人请假理由。

共用 [AttendanceDialog.vue](../frontend/src/views/attendance/AttendanceDialog.vue) 在挂载时调用原生 `showModal()`，提供模态焦点范围和标题关联。`close` 供保存成功后关闭，`cancel` 在 busy 时阻止 Esc 关闭；通常关闭后焦点回到触发按钮。

### 2.4 管理页的职责

[AdminAttendanceView.vue](../frontend/src/views/AdminAttendanceView.vue) 按日期及场次状态查询。`openSession` 保存所选场次；`created` 定位新场次；`changed` 处理关闭、取消后的响应；`closeDialog` 清理选择、刷新列表，并在操作按钮可能消失时把焦点交回状态筛选框。

| 组件 | 核心方法与行为 |
| --- | --- |
| [AdminSessionForm.vue](../frontend/src/views/attendance/AdminSessionForm.vue) | `submit` 校验时间关系；默认省略名单，指定参与者则把逗号或空白分隔的字符串 ID 去重后提交。成功发出 `saved`，失败保留表单 |
| [AdminSessionAction.vue](../frontend/src/views/attendance/AdminSessionAction.vue) | `submit` 在确认弹窗中调用关闭或取消接口；busy 时阻止重复提交 |
| [AdminSessionRecords.vue](../frontend/src/views/attendance/AdminSessionRecords.vue) | `listSessionRecords` 加载固定名单；`edit` 初始化行内修正表单并移动焦点；`finishEdit` 恢复焦点；`submit` 提交状态、实际时间、原因并替换返回记录 |

修正选项根据页面已知场次状态提供：未结案只提供正常、迟到，已结案再提供缺勤、请假，取消场次隐藏修正入口。前端只能做初步校验，服务端还会检查提前结案时间和未来时间等边界。

## 3. 认证怎样把“当前用户”交给考勤

[AuthSecurity.java](../src/main/java/org/atms/auth/AuthSecurity.java) 的 `authFilterChain` 配置无状态 Spring Security 过滤器链，考勤接口均需认证，不创建传统 HTTP Session。

1. Bearer 过滤器提取 Token，`authManager` 调用 [AuthTokens.java](../src/main/java/org/atms/auth/AuthTokens.java) 的 `read` 验证并解析 JWT。
2. [AuthService.java](../src/main/java/org/atms/auth/AuthService.java) 的 `authenticate` 从数据库读取账号；`validateSession` 校验启用状态和 `token_ver`。角色使用当前数据库资料。
3. 待首改账号仅能查本人、改密、退出，访问考勤会得到 `PASSWORD_CHANGE_REQUIRED`。
4. 认证成功后以 `AuthService.Session(identity, profile)` 作为安全主体。`userId()` 给出本人 ID，`isAdministrator()` 同时认可 ADMIN、SUPER_ADMIN。
5. Controller 参数上的 `@AuthenticationPrincipal` 取得这个主体，再交给 Service。

Java 这里的 `Session` 是一个身份数据 `record`，与浏览器 Cookie 会话无关。对 Go 读者，可把过滤器理解为认证 middleware，把安全主体理解为 middleware 放入请求上下文的已验证身份。考勤管理员权限主要由 Service 的 `requireAdministrator` 检查，并非只靠路由或安全链中的角色匹配。

## 4. 控制器：把 HTTP 契约交给业务层

[AttendanceController.java](../src/main/java/org/atms/attendance/AttendanceController.java) 不写 SQL，也不自行决定签到结果。`@RestController` 让返回对象序列化为 JSON；类上的 `@RequestMapping` 定义 `/api/v1` 前缀，方法上的 `@GetMapping`、`@PostMapping`、`@PatchMapping` 类似 Go 路由注册。

`@PathVariable`、`@RequestParam`、`@RequestBody` 分别绑定路径、查询参数和 JSON。Controller 先用 `AttendanceInput.id`、`pagination` 校验公共输入，再调用同名业务方法，用 `ApiResponse.success` 包装返回。创建用 `@ResponseStatus` 返回 201；请假通过 `ResponseEntity` 区分首次 201 与相同请求重试 200。

下面覆盖 API 第 7 节的全部路由；路径均省略 `/api/v1` 前缀。“管理员”包含超级管理员。

| 请求 | Controller → Service 方法 | 输入、权限和输出 |
| --- | --- | --- |
| `POST /attendance-sessions` | `create` → `create` | 管理员；标题、说明、带偏移时间、可选名单；返回场次和 `expected_count`，201 |
| `GET /attendance-sessions` | `sessions` → `sessions` | 已认证；日期、场次状态、分页；成员限本人参与场次，管理员可看全队；每项只附本人 `my_record` |
| `GET /attendance-sessions/{session_id}` | `details` → `details` | 管理员或该场参与者；返回场次、实时计数、本人记录，不返回他人理由 |
| `POST /attendance-sessions/{session_id}/check-in` | `checkIn` → `checkIn` | 已认证且在名单内；无请求体、不接收客户端时间；返回本人记录 |
| `POST /attendance-leaves` | `requestLeave` → `requestLeave` | 已认证；本人日期、理由；返回登记，首次 201、同理由重试 200 |
| `GET /users/{user_id}/attendance-leaves` | `leaves` → `leaves` | 本人或管理员；日期、分页；返回含理由的登记列表 |
| `GET /attendance-sessions/{session_id}/records` | `records` → `records` | 管理员；考勤状态、分页；返回固定名单记录，不含请假理由 |
| `POST /attendance-sessions/{session_id}/close` | `close` → `close` | 管理员；无请求体；返回已结案场次 |
| `POST /attendance-sessions/{session_id}/cancel` | `cancel` → `cancel` | 管理员；无请求体；返回已取消场次 |
| `PATCH /attendance-records/{record_id}` | `correct` → `correct` | 管理员；状态、可空签到时间、必填原因；返回更新记录 |
| `GET /users/{user_id}/attendance-records` | `history` → `history` | 本人或管理员；日期、考勤状态、分页；返回带场次标题、开始时间、取消标记的个人历史 |

详情接口已实现；当前页面主要使用列表和场次记录接口，前端没有单独封装详情请求函数。

## 5. 业务服务：每个核心方法解决什么问题

### 5.1 输入和输出模型

[AttendanceInput.java](../src/main/java/org/atms/attendance/AttendanceInput.java) 的 `Creation`、`LeaveRequest`、`Correction` 是请求 `record`，类似字段明确的 Go struct。`record` 自动提供构造器与 `title()` 这样的字段访问方法，不是 Go 的公开字段访问语法。

- `id` 接受有符号 BIGINT 范围内的正整数字符串；`pagination` 默认第 1 页、每页 20，最多 100。
- `participantIds` 区分省略名单和显式名单：省略返回 Java `null`，显式必须是非空字符串 ID 数组，JSON null、空数组、数字 ID 均非法，重复 ID 去重。
- `time` 要求 ISO 带偏移时间，归一到 UTC 并截断到毫秒；不带偏移的本地时间不合法。
- `range` 两个日期都省略时取上海最近 7 个已结束自然日；显式查询须同时传起止日期，左闭右开且最长 366 天。
- `text` 按 Unicode 码点计长度，必填值不能全空白；`status` 只接受对应枚举值。

[AttendanceData.java](../src/main/java/org/atms/attendance/AttendanceData.java) 将内部 `SessionSnapshot`、`Entry` 与对外 `SessionView`、`RecordView` 分开。`view` 把 long ID 变成字符串，`apiTime` 给 UTC 时间加偏移。`@JsonUnwrapped` 将组合对象字段展开到同一层；JSON 下划线命名由 [application.yaml](../src/main/resources/application.yaml) 配置。`Page<T>` 是泛型分页记录，类似 Go 的 `Page[T]`。

### 5.2 创建、签到和请假

以下方法都在 [AttendanceService.java](../src/main/java/org/atms/attendance/AttendanceService.java)。

`create(actor, request)` 先要求管理员，再校验标题、时间与名单。要求 `start < end`，可选 `late` 落在 `[start,end)`，且截止晚于当前时间。省略名单时 `activeParticipants` 选择所有 ACTIVE MEMBER；显式名单可以包含有效管理员，并要求全部账号存在且启用。随后调用 `insertSession` 同时保存场次和每人一条 `PENDING`，返回实际应参加人数。这个事务固定的是用户 ID 名单，之后新注册、角色变化不重算历史名单；停用账号仍受认证限制。

`checkIn(actor, id)` 的顺序决定了重复请求行为：先锁场次，确认本人在名单内，取得服务端时间；取消场次直接拒绝；已有 `check_in_at` 则返回原记录；否则检查未开始、已截止以及记录是否仍为 `PENDING`。通过后用 `checkInStatus` 判正常或迟到，`updateEntry` 更新现有记录并返回。它不会新建第二条记录，也不会因重试更新签到时间。

`requestLeave(actor, request)` 只登记本人的上海日期和理由，不改场次结果，也没有请假审批步骤。调用 `insertLeave`；唯一键冲突时读取已有登记，相同理由返回原记录，不同理由抛 `LEAVE_ALREADY_REQUESTED`。服务端保留理由原文，只有完全相同才视为同一请求；表单会先去掉首尾空白。接口可以保存过去日期的登记，但晚于结案的登记不会反改已结案结果。

### 5.3 查询与权限

`sessions` 将日期和状态转成内部类型，未筛场次状态或筛 CLOSED 时先补结可见范围的到期场次，再调用 Repository。`details` 对成员检查参与资格，按需补结后读取场次与实时计数。`records` 先要求管理员，补结后查固定名单。

`history`、`leaves` 先调用 `requireUserAccess`：用户 ID 必须是本人或操作者是管理员，然后再检查目标账号存在。`history` 补结本人范围后查带场次信息的记录；`leaves` 按 `leave_date` 查询登记。普通队员不能通过换 URL 中的 ID 读取别人记录或理由。

### 5.4 手动、自动和查询补结

`close` 要求管理员并锁定场次。持久化状态已 CLOSED 时直接返回；未开始和已取消报错；其他情况调用共用 `settleLocked`，允许到期后补结。`cancel` 同样在场次锁内执行，未开始、进行中才允许取消；已取消重试返回原状态，到期或已结案则拒绝。取消只改场次状态，不删除签到、名单或按日请假。

[AttendanceClosing.java](../src/main/java/org/atms/attendance/AttendanceClosing.java) 的职责是共用结案规则：

| 方法 | 调用时机及下一层 |
| --- | --- |
| `closeDueSessions` | `@Scheduled(fixedDelay = 1000)` 在上次执行结束后延迟 1 秒再次执行；`dueSessions` 每批取最多 100 个到期开放场次，逐场处理；失败记录类型和场次 ID，后续周期可再尝试 |
| `finishExpired(DateRange, Long, LocalDateTime)` | 列表或历史查询时，查指定区间及可选参与者范围的到期场次，再逐场补结 |
| `finishExpired(SessionSnapshot, LocalDateTime)` | 详情和明细查询时检查 `hasExpired`，需要才补结 |
| 私有 `finishExpired(long, LocalDateTime)` | `TransactionTemplate` 开启事务，重新以 `FOR UPDATE` 读场次，锁内再次确认到期，避免重复结算 |
| `hasExpired` | 排除 CLOSED、CANCELLED，并判断当前时间是否达到截止 |
| `settleLocked` | 调用方已持场次锁；取 `min(当前时间, end_at)` 为 cutoff，按开始时间的上海日期调用 `closeSession` |

`closeSession` 只更新 `PENDING`：存在同用户、同上海日期且 `created_at < cutoff` 的登记则 LEAVE，否则 ABSENT；最后写 CLOSED 和 `closed_at`。已签到结果不会被覆盖。自然截止采用原定截止时刻，即使后台稍后执行，也不把这段延迟中的请假算进去。

### 5.5 管理员修正

`correct(actor, recordId, request)` 要求管理员，先校验原因和状态，查记录得到所属场次，再锁该场次。取消场次拒绝；到期但尚未落库的场次先结案，然后由 `validateCorrection` 检查：

- 不能改回 `PENDING`。
- ABSENT、LEAVE 只用于已结案场次，签到时间必须为 null。
- PRESENT、LATE 必须提供实际签到时间，位于 `[start_at, closed_at 或 end_at)`，不能晚于当前时间，且必须符合迟到阈值。

通过后，`correct` 在同一事务中调用 `correctEntry`。它用一个 `UPDATE` 写入 `status`、`check_in_at`、认证主体的 ID（`corrected_by`）、服务端 UTC 时间（`corrected_at`）和原因（`correction_reason`）。再次成功修正时，这三项被新值覆盖。Service 仍通过 `Entry.view()` 返回原有的 `RecordView`，页面用其中的结果更新该行，三项修正信息留在数据库。按日请假登记与修正独立。

## 6. Java 分层、JDBC 和事务怎样配合

Controller、`@Service`、`@Repository` 都由 Spring 管理。构造器参数声明依赖，容器注入实例，类似在 Go 启动代码中 `NewHandler(service)`、`NewService(repo)` 的显式组装；不需要手工到处 new 服务。这里使用具体类，没有为每层再造接口。

[AttendanceRepository.java](../src/main/java/org/atms/attendance/AttendanceRepository.java) 注入 `JdbcTemplate`。它仍执行手写 SQL，负责连接、语句与资源管理，不是 ORM。`?` 绑定用户值，`RowMapper` 把结果行变成 `record`，作用类似 `database/sql` 的 Query 和 Scan。

| Repository 方法 | SQL 职责和设计理由 |
| --- | --- |
| `activeParticipants` | 用 `FOR SHARE` 读取有效账号，创建事务内固定名单；动态 IN 只生成占位符，ID 仍绑定 |
| `insertSession` | `GeneratedKeyHolder` 取自增主键，再 `batchUpdate` 插入名单；避免只有场次没有名单的半成品 |
| `session(id, lock)` | 按需追加 `FOR UPDATE`；修改同一场次前取得互斥行锁 |
| `participation`、`entry` | 分别按场次与用户、按记录 ID 读取；缺少 participation 表示不在名单内 |
| `updateEntry` | 写入签到结果。调用方持有场次行锁 |
| `correctEntry` | 在场次行锁和事务内用同一个 `UPDATE` 保存修正结果及最近一次修正信息 |
| `cancelSession`、`closeSession` | 由业务事务调用，写入取消状态或结案结果 |
| `sessions`、`history` | 按场次开始 UTC 区间查询，稳定排序；历史附场次状态，保留取消标记 |
| `details` | 用 COUNT 从记录实时统计应参加、正常、迟到、缺勤、请假；PENDING 计入应参加但不计入四种完成结果 |
| `sessionRecords`、`leaves` | 查询固定名单结果或授权用户的按日登记；请假理由通过独立接口读取 |
| `page`、`readSession`、`readEntry`、`readLeave` | 公共计数、LIMIT/OFFSET 与行映射；越界页返回空 items，排序和投影来自代码定义 |

`@Transactional` 由 Spring 代理包围一次方法调用：正常完成提交，运行时异常回滚。创建、请假、手动关闭、修正显式使用 READ_COMMITTED；签到和取消使用事务默认隔离级别。只读分页及详情方法使用 `readOnly = true`。Controller 调用注入的 Service，因此可经过事务代理。

写 SQL 虽然分散在 Repository 方法中，却参加外层 Service 的同一事务。可类比 Go 中让多个 SQL 操作共用同一个 `sql.Tx`，这里连接的事务归属由 Spring 管理。自动结案和查询补结经 `finishExpired` 使用 `TransactionTemplate`；自动结案时每场独立执行事务，避免一场异常回滚整批，查询补结时模板默认参与已有事务。修正方法 `correct` 已有外层事务和场次锁，直接调用 `settleLocked`，不经过 `finishExpired` 或 `TransactionTemplate`；先结案再修正处于同一个外层事务，校验失败会一并回滚。

并发控制的关键是所有签到、关闭、取消、修正及自动结案都遵守同一个场次行锁协议。锁一直持有到提交或回滚，保护该场次状态和记录更新，而非依赖浏览器按钮禁用。不同场次可独立处理，同一场次请求会串行等待。

## 7. 数据层与迁移

应用启动时，Flyway 执行尚未应用的迁移。V1 提供用户与身份基础。V2 创建四张考勤表，作为历史迁移保留。已有 V2 数据库可继续升级到 V3。V3 为主表添加三个可空字段，按记录回填修正时间最新的一笔，同毫秒取较大的历史审计 ID。回填保留主表原有的 `updated_at`，最后删除旧表 `attendance_record_correction`。下表列出 V3 完成后的三张考勤表。[V1](../src/main/resources/db/migration/V1__create_user.sql) · [V2](../src/main/resources/db/migration/V2__create_attendance.sql) · [V3](../src/main/resources/db/migration/V3__move_attendance_correction_to_records.sql)

| 表 | 保存什么 | 关键约束 |
| --- | --- | --- |
| `attendance_session` | 时间窗口、创建者、场次状态、实际结案 cutoff | `end > start`；late 可空或位于窗口内；CLOSED 必须有范围内的 closed_at；开始时间索引 |
| `attendance_records` | 固定名单、每人的考勤结果和最近一次修正的三项信息 | `UNIQUE(session_id,user_id)`，用户与场次索引。PRESENT/LATE 必须有签到时间，其余状态的签到时间为空。从未修正时三项均为 `NULL` |
| `attendance_leave` | 用户、上海日期、理由、登记时刻 | `UNIQUE(user_id,leave_date)`；支持同日多场共用一条登记 |

关联字段均有外键。日期时间为 `DATETIME(3)`，应用按 UTC 解释和保存；`leave_date` 是上海业务日 `DATE`。DATETIME 本身不携带时区，不能只看库内数字就当作上海时间。

## 8. 用一个训练日解释时间、幂等和冲突

假设 2026-12-08 上海晚训 A：19:00 开始、19:10 迟到、19:30 截止，B 场同日 20:00 开始。名单都有甲、乙、丙。

### 8.1 日期区间与状态

查询 12 月 8 日要传 `start_date=2026-12-08&end_date=2026-12-09`。`DateRange.utcStart/utcEnd` 将其转成 UTC `[2026-12-07 16:00, 2026-12-08 16:00)`，SQL 按 `start_at >= 起点 AND start_at < 终点` 筛选。A 的开始、迟到、截止分别保存为 UTC 11:00、11:10、11:30。跨午夜场次仍归到其开始时间的上海日期，请假也按这个日期匹配。

| A 场服务端上海时间 | 尚未签到者的行为 |
| --- | --- |
| 18:59:59.999 | SCHEDULED，拒绝签到 |
| 19:00:00.000 | ACTIVE，可以签到，PRESENT |
| 19:09:59.999 | PRESENT |
| 19:10:00.000 | LATE，阈值本身算迟到 |
| 19:30:00.000 | CLOSED，拒绝首次签到 |

late 为空时，整个有效窗口都算 PRESENT；late 等于 start 时，窗口内都算 LATE。时间以取得场次锁后的服务端时间为准，客户端点击时刻不作为依据。

`SessionStatus.at` 每次按时间推导开放场次的 SCHEDULED、ACTIVE、CLOSED，Repository 的状态过滤 SQL 采用相同判断。数据库不必在开始瞬间把 SCHEDULED 改为 ACTIVE。CLOSED、CANCELLED 是优先采用的持久化终态；结案还会实际写入 CLOSED、closed_at 和剩余考勤结果。因而“已到截止”与“后台已完成结算落库”是两件事，定时任务和查询补结负责弥合它们。

### 8.2 名单、重试与结案竞争

建场时甲乙丙已经有各自唯一记录；之后新注册的丁不会自动加入 A。甲在 19:05 签到为 PRESENT。12 个重复请求也只能依次取得同一个场次锁，后续读到已有签到时间便返回首次结果。截止后重试仍返回甲的首次结果，但取消状态优先，取消后即使签过到也拒绝重试。

若甲签到与管理员提前结束竞争，先获得场次锁的操作先处理：签到先提交则结案保留它；结案先提交则首次签到被拒绝。自动补结拿锁后会重读状态，另一请求已结案就无需再结。数据库唯一键兜住每人每场只有一条记录，事务确保 CLOSED 与 LEAVE/ABSENT 一起提交。

### 8.3 请假何时真正影响结果

乙 18:00 登记当天请假，仍可在窗口内签到；若乙 19:05 签到，A 结案保留 PRESENT，不会改成 LEAVE。乙若不参加 B，且其登记早于 B 的 cutoff，则 B 结案为 LEAVE。

丙若在 A 自然截止之后才登记，A 不受影响，即使定时任务还没运行。判断是登记 `created_at < cutoff`，等于 cutoff 的同一毫秒也不生效。若 A 在 19:20 提前结束，cutoff 就是 19:20，之后登记同样不影响 A，但可能影响尚未结案的 B。

请假事务没有取得场次锁；结算以当次 SQL 可见、且严格早于 cutoff 的登记为准。不能把“用户点击登记早于点击结束”当作跨请求提交顺序保证。同日期同理由的重试返回原登记和原时间，换理由得到 409，并非修改原理由。

### 8.4 取消和修正

另建 C 场取消：只持久化 CANCELLED，保留 PENDING、已签到记录和独立请假，停止后续签到、结案和修正。历史 API 仍带 `session_status=CANCELLED` 供识别。契约要求取消场次不进入出勤统计，但此基线没有实现出勤率汇总页面或跨成员统计接口。

A 结案后若要把丙的 ABSENT 改为 PRESENT，管理员必须填写原因及实际签到时间，例如 19:05。若填 19:25 而 A 实际 19:20 提前结束，则服务端拒绝。填 19:15 却选择 PRESENT 也不符合迟到规则。修正成功后，结果与修正信息在主表同一行一起提交。若管理员随后用 19:15 修正为 LATE，主表保存第二次的修正人、时间和原因。按日请假登记独立保留。

## 9. 错误怎样回到页面

Service 抛出 [AuthError.java](../src/main/java/org/atms/auth/AuthError.java) 定义的业务异常，由 [AuthAdvice.java](../src/main/java/org/atms/auth/AuthAdvice.java) 的 `businessError` 转成 HTTP 状态和统一信封。非法 JSON 等经 `invalidInput` 变成 400；暂时数据库或事务故障经 `unavailable` 返回 503；未知异常隐藏细节返回 500。过滤器中的认证错误由 `AuthSecurity.writeError` 直接写响应。

| 常见情况 | HTTP / 业务码 | 操作提示 |
| --- | --- | --- |
| 未认证或 Token 已撤销 | 401，相应认证错误码 | 重新登录 |
| 越权、不是参与者 | 403 `FORBIDDEN` / `NOT_PARTICIPANT` | 核对角色和建场名单 |
| 找不到场次、用户、记录 | 404 对应 NOT_FOUND 码 | 核对 ID |
| 日期、状态或时间非法 | 400 `INVALID_DATE_RANGE` / `INVALID_STATUS` / `INVALID_ATTENDANCE_TIME` | 检查范围、枚举及时间偏移 |
| 场次尚未开始、已截止、已取消 | 409 `SESSION_NOT_STARTED` / `SESSION_CLOSED` / `SESSION_CANCELLED` | 刷新场次状态 |
| 同日请假更换理由 | 409 `LEAVE_ALREADY_REQUESTED` | 查看已有登记 |
| 非法修正目标、非待签到记录 | 409 `INVALID_STATE_TRANSITION` / `ATTENDANCE_ALREADY_RECORDED` | 核对当前状态 |

前端 `request` 抛 `ApiError`，页面经 `attendanceErrorMessage` 显示，不把请求失败当成功。后端错误日志不写请假理由、凭证或完整请求。

## 10. 课设短演示与已验证范围

### 10.1 准备

按 [根 README](../README.md) 配置本地环境并启动后端、MySQL，再按 [前端 README](../frontend/README.md) 启动 Vite。需要 Docker Compose；本地前端使用 Node.js 24.23.0；独立运行 Maven 使用 Java 27。开发代理把 `/api/v1` 转到 `127.0.0.1:8080`。

准备已完成首改的超级管理员和至少三名 ACTIVE 队员，使用不同浏览器会话，避免互相退出。默认名单不含管理员。指定参与者时，可由队员在个人主页核对本人 ID；当前后台没有可用用户列表，不能把选择名单演示成已实现的用户选择器。

### 10.2 从建场到查结果

1. 管理员登录，经“进入后台 → 考勤管理”建 A 场。选当前上海日期，开始设为刚过去的分钟、迟到设为约 2 分钟后、截止约 5 分钟后，使用全体有效队员或指定已核对的 ID。打开参与明细，确认 PENDING 人数。
2. 甲从“个人主页 → 我的考勤”选择同一天，在迟到阈值前签到，查看正常及服务端签到时间；点击页面“刷新场次”，核对结果保持。浏览器整页刷新会丢失内存会话，重新登录后仍可查询该结果。乙在迟到阈值后签到，查看迟到。重复 API 请求的原结果行为见下一节验收证据，页面已签到后不再显示按钮。
3. 丙为同一天登记请假，在“查看本人记录 → 请假登记”核对理由。此时场次明细仍为 PENDING，说明登记与结案结果分开保存。
4. 管理员对 A 提前结束，确认甲乙保留正常、迟到，丙变为请假；保留一名无请假且未签到的队员时可看到缺勤。另建短 B 场不手动结束，截止后刷新核对自动或查询补结结果。
5. 在 A 明细修正一条记录，填写符合窗口与阈值的时间及原因，保存后核对回显。用不同原因再次修正同一条记录，可在隔离演示库中分别查询两次，观察主表上的原因更新为第二次填写的内容。
6. 另建 C 场后取消，核对停止签到、明细保留；队员在本人记录中看到取消标记。最后返回个人主页，再验证退出后的路由保护。

在仓库根目录运行 `docker compose exec db mysql -u atms -p atms`，提示时输入本地数据库密码，再执行：

```sql
SELECT id, session_id, user_id, status, check_in_at,
       corrected_by, corrected_at, correction_reason
FROM attendance_records
WHERE corrected_at IS NOT NULL
ORDER BY corrected_at DESC, id DESC
LIMIT 10;
```

### 10.3 实测证据及范围限制

以下结果对应 OWN-20 验收过的旧提交 `16e774f47d3e85b4a60ac9472d861f11005bcb1b`，当时使用 V2 独立修正表。工单附件 `ATMS-OWN-20-16e774f-QA.zip` 保存脚本、命令和原始结果。V3 与连续修正覆盖另有回归验收。[OWN-20 考勤模块整体验收](mention://issue/01a25313-16c3-7c42-bbf2-57cb51a54f00)

- 真实 API / MySQL 9 组通过：三类角色、本人数据隔离、同日多场、上海午夜边界、正常与迟到、12 路并发重复签到、签到与结案竞争、请假优先级、自然和提前结案、取消留痕、修正审计。到截止后，未签到者得到 409 SESSION_CLOSED，已签到者重试返回首次结果。
- 真实 Chromium 浏览器 3 组通过：360px 窄屏，个人主页到考勤、签到回显、日期筛选、请假及本人记录弹窗、键盘焦点与 Esc、后台创建/结束/取消/明细/修正、返回、退出和首改保护；个人主页和用户管理的临时密码重置也通过。
- 空库 Compose/MySQL 启动健康，V1 数据库升级至 V2 后账号资料、登录及未过期令牌可用；前端类型检查、生产构建通过；Java 27 的 `./mvnw -B test verify` 成功，但受测提交没有 Maven 测试用例，不能把构建通过等同于自动化业务测试覆盖。

OWN-20 也记录了当时的缺口：用户列表页面仍为空态，文档中的 `GET /api/v1/users` 和 `POST /api/v1/users` 在有效管理员会话下返回 404。验收在隔离库中准备 ADMIN 测试账号，再走真实登录鉴权。普通演示可以使用初始超级管理员，不必依赖未实现的管理员创建功能。个人主页没有出勤统计摘要，本模块已有场次实时计数与个人历史，但没有跨成员出勤率汇总能力。

演示应使用独立测试账号和隔离数据库。精确毫秒边界及并发冲突依赖 OWN-20 的受控夹具和脚本，手动点击演示只用于说明用户流程。
