# common

| 项目      | 统一规范                       |
| ------- | -------------------------- |
| 表名      | 小写蛇形命名，建议统一单数形式            |
| 主键      | `id BIGINT AUTO_INCREMENT` |
| 外键      | 实体名称 + `_id`               |
| 外部平台 ID | `VARCHAR(128)`             |
| 枚举字段    | `VARCHAR(32)` + Java Enum  |
| 日期字段    | `DATE`                     |
| 时间字段    | `DATETIME(3)`，统一存储 UTC |
| 创建时间    | `created_at`               |
| 更新时间    | `updated_at`               |
| 存储引擎    | InnoDB                     |
| 字符集     | utf8mb4                    |
| 外键删除策略  | 默认 RESTRICT                |
| 时间区间查询  | 左闭右开 `[start, end)`        |
| 统计周期    | 自然日、自然周、自然月                |
| 统计业务时区  | Asia/Shanghai              |

# user 用户表

用于存储系统用户的基本信息和账号信息

| 字段              | 类型           | 说明                 |
| --------------- | ------------ | ------------------ |
| `id`            | BIGINT       | PK，系统内部用户 ID       |
| `username`      | VARCHAR(64)  | 登录用户名，UNIQUE       |
| `nickname`      | VARCHAR(255) | 昵称                 |
| `password_hash` | VARCHAR(255) | 密码哈希               |
| `email`         | VARCHAR(255) | 邮箱，UNIQUE          |
| `grade`         | SMALLINT     | 入学年份，如 2025        |
| `team_id`       | BIGINT       | FK，所属队伍，可空         |
| `role`          | VARCHAR(32)  | `SUPER_ADMIN`、`ADMIN`、`MEMBER`           |
| `status`        | VARCHAR(32)  | 正常、停用、退队等          |
| `created_at`    | DATETIME     | 创建时间               |
| `updated_at`    | DATETIME     | 更新时间               |
| `token_ver` | INT | JWT 版本，非空，默认 0 |
| `must_change_password` | BOOLEAN | 是否须修改临时密码，非空，默认 FALSE |

- 一个人只属于一个队伍，如果有调换队伍情况直接更新该字段，ACM队伍功能日后更新，这里先占着位置

- 通过数据库初始化一个 `SUPER_ADMIN`。生成列在该角色上取 1，其他角色取 NULL，在该列上建立唯一约束，限制最多一名。普通管理接口无法创建、停用、删除或降级该账号。
- 退出时依据已验证的本人 Token，在事务中按 Token 携带的当前版本条件递增 `token_ver`。

- status的枚举可以设计ACTIVE，DISABLED，RETIRED

# oj_account OJ账号表

OJ 日报、比赛补录与指定日主动获取使用 Flyway `V4__add_oj_reports.sql` 扩展 `oj_account`、`oj_statistic` 和 `oj_contests`，再由 `V5__add_oj_daily_refresh_request.sql` 增加主动获取标记。V1–V3 保留。

| 字段                   | 类型           | 说明               |
| -------------------- | ------------ | ---------------- |
| `id`                 | BIGINT       | PK，绑定或手填账号的内部 ID |
| `user_id`            | BIGINT       | FK，所属用户          |
| `platform`           | VARCHAR(32)  | OJ 平台            |
| `identifier` | VARCHAR(128) | 用户输入的账号标识 |
| `oj_username` | VARCHAR(128) | 核验后的规范 Handle 或手填用户名，非空 |
| `account_kind` | ENUM | `VERIFIED` 或 `MANUAL`，非空，迁移及默认值为 `VERIFIED` |
| `oj_user_id`         | VARCHAR(128) | 平台的用户 ID，可空 |
| `current_rating`     | INT          | 当前Rating，可空      |
| `max_rating`         | INT          | 历史最高Rating，可空    |
| `rating_title`       | VARCHAR(32)  | Rating对应的头衔      |
| `created_at`         | DATETIME(3)  | 账号记录创建时间 |
| `updated_at`         | DATETIME(3)  | 更新时间 |
| `unbound_at`         | DATETIME(3)  | 解绑时间，可空 |
| `last_submission_id` | BIGINT       | 最近一次同步的最大提交ID，可空 |
| `last_synced_at`     | DATETIME(3)  | 最后一次完整成功同步时间     |
| `sync_status`        | VARCHAR(32)  | 核验绑定的任务状态，手填账号保存 `NOT_APPLICABLE` |
| `history_complete` | BOOLEAN | 最近一次成功发布的目标提交窗口是否已完整覆盖，默认 FALSE |
| `submission_covered_from` / `submission_covered_until` | DATETIME(3) | 最近已验证连续提交覆盖区间，含起点、不含终点，可空 |
| `rating_covered_from` / `rating_covered_until` | DATETIME(3) | 最近已验证连续 Rating 覆盖区间，可空 |
| `last_error_code` | VARCHAR(64) | 最近同步失败的安全错误码，可空 |
| `last_error_message` | VARCHAR(256) | 最近同步失败的安全简述，可空 |

- `user_id` 关联本系统成员。仅 `account_kind = 'VERIFIED'` 且 `unbound_at IS NULL` 的记录是有效核验绑定。V4 保留 `uk_oj_platform_user` 和 `uk_oj_platform_handle`，并将生成列 `active_user_id`、`active_handle_key` 限定于有效核验绑定。两列分别取成员 ID 和规范 Handle 的小写值，其余记录均为 NULL。唯一约束分别为 `(platform, active_user_id)` 和 `(platform, active_handle_key)`。
- `MANUAL` 通过 `uk_oj_manual_account` 对 `(user_id, platform, manual_username_key)` 去重。`manual_username_key` 仅在未解绑的手填记录上有值，Codeforces 取用户名小写，其他平台保留原值，使用 `utf8mb4_bin` 比较。不同成员可以填入相同用户名，手填账号不进入 Codeforces 调度和绑定 API 的查询范围。
- 填报优先复用本人的同 Handle 有效核验绑定，否则复用或创建手填账号。解绑只标记 `unbound_at`，重绑生成新记录，之前的日报、比赛、提交和统计仍归原 `oj_account_id`。同一外部账号或成员在该平台已有绑定历史时，新绑定从 `created_at` 开始归集。
- Codeforces 有效核验绑定走每日自动同步。首次绑定回填最近 30 个已结束的上海自然日，后续保留已发布历史。覆盖范围与数据一起成功发布，失败时保留上次已验证覆盖。

# oj_statistic OJ统计表

通过 `uk_oj_statistic` 保证 `(oj_account_id, statistic_date)` 唯一。同一行可同时保存日终累计和一条生效日报，字段分别写入。

| 字段 | 类型 | 说明 |
| --- | --- | --- |
| `id` | BIGINT | PK |
| `oj_account_id` | BIGINT | FK，数据归属的账号 ID |
| `statistic_date` | DATE | 非空，上海统计日期 |
| `total_solved` | INT | 绑定已覆盖范围内截至该日日终的去重通过题数，可空 |
| `total_submissions` | INT | 绑定已覆盖范围内截至该日日终的累计提交数，可空 |
| `rating` | INT | 日终累计快照的 Rating，可空 |
| `difficulty_distribution` | JSON | 日终累计的各难度通过题数，可空 |
| `source` | VARCHAR(32) | 日终累计快照来源，发布后为 `AUTO`。V4 起可空 |
| `updated_at` | DATETIME(3) | 非空，日终累计的更新时间，插入仅含日报或请求标记的新行时也初始化 |
| `daily_submissions` | INT | V4，当日提交数，可空 |
| `daily_solved` | INT | V4，当日去重通过题数，可空 |
| `daily_rating` | INT | V4，截至统计日的日报 Rating，可空 |
| `daily_source` | ENUM | V4，`MANUAL` 或 `AUTO`，尚未保存日报时为 NULL |
| `daily_updated_at` | DATETIME(3) | V4，日报最后写入时间，可空 |
| `refresh_requested_at` | DATETIME(3) | V5，目标日报行的内部主动获取请求标记，可空。对外复用绑定同步状态 |

- 统计日按上海当日零点至次日零点划分，含起点、不含终点。今天只接受手填，定时及普通同步维护已结束自然日的累计和自动日报，保留已有手填日报。手填保存整体覆盖同账号同日的日报值，并清除该日刷新标记。
- 主动获取为有效核验 Codeforces 绑定事务性写入请求标记与排队状态，必要时创建占位行。发布时复核绑定和标记，只在当次确认完整提交覆盖且两个计数可用时，原子替换目标已结束日的日报字段，置 `daily_source = 'AUTO'` 并清理标记。其他日期的手填值仍受保护。失败、覆盖不足、解绑、标识不匹配或同日发生后续手填时保留有效日报。
- 仅有手填日报或刷新占位的行，累计 `source` 为 NULL。`GET /api/v1/statistics/{user_id}/latest` 只选择当前有效核验绑定已发布的累计快照，继续读取累计字段。周期过题的既有口径仍是按区间内 AC 题目标识去重。
- V3 旧快照缺少 `daily_source` 时，本人日报查询检查账号的整日覆盖。提交覆盖完整时从本地提交明细派生计数，并在 Rating 覆盖完整时使用快照的 `rating`。缺少稳定题目 ID 的 AC 使过题数未知，提交覆盖不足则标记日报缺失。读取时的派生结果不写回数据库。

# oj_submission OJ提交表

| 字段                 | 类型           | 说明      |
| ------------------ | ------------ | ------- |
| `id`               | BIGINT       | PK      |
| `oj_account_id`    | BIGINT       | FK      |
| `submission_id`    | VARCHAR(128) | 外部提交 ID |
| `problem_id`       | VARCHAR(128) | 外部题目 ID |
| `contest_id`       | VARCHAR(128) | 隶属比赛，可空 |
| `problem_name`     | VARCHAR(256) | 题目名称    |
| `difficulty`       | VARCHAR(32)  | 题目难度    |
| `tags`             | JSON         | 题目标签    |
| `verdict`          | VARCHAR(32)  | 提交结果    |
| `submitted_at`     | DATETIME     | 提交时间    |
| `participant_type` | VARCHAR(32)  | 参赛方式    |
| `created_at`       | DATETIME     | 数据入库时间  |
| `updated_at`       | DATETIME     | 更新时间    |

- 约束`UNIQUE(oj_account_id, submission_id)`

- 索引`INDEX idx_submission_account_time (oj_account_id, submitted_at)`

- 题目标签指的是该oj上的题目知识点标签，后期考虑按类型分

- 如果同步时仍处于评测中，则考虑重试

- 提交结果可以设置枚举PENDING, AC, WA, TLE, MLE, RE, CE, OTHER等

- cf上的problem_id分为比赛题目：contestID:index和题库题目：problemsetName:index

# oj_contests OJ比赛记录表

| 字段                 | 类型            | 说明            |
| ------------------ | ------------- | ------------- |
| `id`               | BIGINT        | PK            |
| `oj_account_id`    | BIGINT        | FK            |
| `contest_id`       | VARCHAR(128)  | 外部赛事 ID，自动 Rated 记录非空，V4 起手填可空    |
| `contest_name`     | VARCHAR(256)  | 比赛名称，手填必填       |
| `contest_start_at` | DATETIME(3)   | 比赛开始时间，可空     |
| `contest_end_at`   | DATETIME(3)   | 比赛结束时间，可空     |
| `participant_type` | VARCHAR(32)   | 参赛方式          |
| `solved_count`     | INT           | 赛中通过题数，可空       |
| `contest_rank`     | INT           | 排名，可空         |
| `penalty`          | INT           | 罚时，可空         |
| `score`            | DECIMAL(12,4) | 比赛得分，可空       |
| `old_rating`       | INT           | 比赛前 Rating，可空 |
| `new_rating`       | INT           | 比赛后 Rating，可空 |
| `updated_at`       | DATETIME(3)   | 可空。自动比赛记录用作 Rating 结算时间，手填记录用作补录更新时间 |
| `source`           | ENUM          | V4，`MANUAL` 或 `AUTO`，非空，迁移及默认值为 `AUTO` |
| `contest_date`     | DATE          | V4，上海比赛日期，手填必填，自动记录可空 |
| `total_problems`   | INT           | V4，总题数，可空 |
| `contest_url`      | VARCHAR(2048) | V4，比赛的绝对 HTTP(S) 链接，可空 |
| `upsolved_count`   | INT           | V4，赛后补题数，库列可空。手填由服务写入非负整数，缺省为 0 |

- V4 以 `uk_oj_contest_source` 替换旧唯一键。`UNIQUE (oj_account_id, contest_id, participant_type, source)` 使同一非空外部 ID 的自动和手填记录可以并存。MySQL 唯一键允许多条 `contest_id IS NULL` 的记录，补录用主键 `id` 标识。
- 自动 Rating 只读取 `source = 'AUTO'` 的比赛记录。归属日期按 `contest_start_at` 对应的上海日期确定，缺确切开赛时间的自动记录仍待补齐。手填时赛中通过数与赛后补题数独立保存，已知总题数时两者之和不得超过总题数。补题数不自动计入日报。
- 索引 `INDEX idx_oj_contest (oj_account_id, contest_start_at)`。

# attendance_session 考勤场次表

每发起一次签到，都会在这里记录

| 字段            | 类型           | 说明      |
| ------------- | ------------ | ------- |
| `id`          | BIGINT       | PK，场次ID |
| `title`       | VARCHAR(128) | 考勤标题    |
| `description` | VARCHAR(512) | 考勤描述，可空 |
| `created_by`  | BIGINT       | FK，发起人  |
| `start_at`    | DATETIME(3)  | 签到开始时间  |
| `late_at`     | DATETIME(3)  | 迟到时间，可选 |
| `end_at` | DATETIME(3) | 签到截止时间 |
| `closed_at` | DATETIME(3) | 提前关闭时间与签到截止时间中的较早者，未结案时为空 |
| `status`      | VARCHAR(32)  | 场次状态    |
| `created_at`  | DATETIME(3)  | 创建时间    |
| `updated_at`  | DATETIME(3)  | 更新时间    |

- status使用枚举：SCHEDULED、ACTIVE、CLOSED、CANCELLED

- 索引`INDEX idx_start_at(start_at)`

- 时间约束参考：

```sql
CHECK (end_at > start_at),

CHECK (
    late_at IS NULL
    OR (
        late_at >= start_at
        AND late_at < end_at
    )
)
```

# attendance_records 考勤记录表

记录每个人的考勤情况

| 字段             | 类型           | 说明        |
| -------------- | ------------ | --------- |
| `id`           | BIGINT       | PK        |
| `user_id`      | BIGINT       | FK，用户ID   |
| `session_id`   | BIGINT       | FK，考勤场次ID |
| `status`       | VARCHAR(32)  | 考勤状态      |
| `check_in_at`  | DATETIME(3)  | 实际签到时间，可空 |
| `corrected_by` | BIGINT       | FK，关联 `user.id`，最近一次成功修正的管理员，可空 |
| `corrected_at` | DATETIME(3)  | 最近一次成功修正的服务端 UTC 时间，毫秒精度，可空 |
| `correction_reason` | VARCHAR(512) | 最近一次成功修正的原因，1～512 字符，可空 |
| `created_at`   | DATETIME(3)  | 创建时间      |
| `updated_at`   | DATETIME(3)  | 更新时间      |

- 考勤状态使用枚举设计：PENDING、PRESENT、LATE、ABSENT、LEAVE

- 约束UNIQUE(session_id, user_id)

- 索引INDEX idx_attendance_user_session(user_id, session_id)

- 管理员在持有场次行锁的事务内，用同一个 `UPDATE` 写入 `status`、`check_in_at` 和三项修正信息。重复成功修正会覆盖这三项。从未修正的记录中这三项均为 `NULL`。接口继续返回修正后的考勤记录，响应字段保持原样。
- `attendance_session`、`attendance_records` 和 `attendance_leave` 的日期时间字段均为 `DATETIME(3)`。服务端按 UTC 保存日期时间。`attendance_leave.leave_date` 为 `DATE`，请假及场次日期匹配按上海时区解释。

按日请假登记及其理由独立保存在 `attendance_leave`。修正考勤时只更新考勤记录。

## 考勤表初始化

Flyway 在空库中依次执行 V1 和 V2。已执行 V1 的账号库从 V2 开始应用考勤迁移。[Flyway V1](../src/main/resources/db/migration/V1__create_user.sql) · [Flyway V2](../src/main/resources/db/migration/V2__create_attendance.sql)

V2 直接创建 `attendance_session`、`attendance_records` 和 `attendance_leave`。其中 `attendance_records` 在建表时包含 `corrected_by`、`corrected_at` 和 `correction_reason` 三个可空字段，`corrected_by` 通过外键关联 `user.id`。

# attendance_leave 按日请假登记表

| 字段 | 类型 | 说明 |
| --- | --- | --- |
| `id` | BIGINT | PK |
| `user_id` | BIGINT | FK，所属成员 |
| `leave_date` | DATE | 上海时区请假日期 |
| `reason` | VARCHAR(512) | 请假理由，非空 |
| `created_at` | DATETIME(3) | 登记时间 |

- `UNIQUE(user_id, leave_date)`。请假理由仅本人和授权管理员可查。
- 按成员及场次开始日期匹配请假。按 `created_at < closed_at` 判断登记是否早于结案，再处理未签到记录，得到 `LEAVE` 或 `ABSENT`。已签到的结果保留。
