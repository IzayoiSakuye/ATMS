# common

| 项目      | 统一规范                       |
| ------- | -------------------------- |
| 表名      | 小写蛇形命名，建议统一单数形式            |
| 主键      | `id BIGINT AUTO_INCREMENT` |
| 外键      | 实体名称 + `_id`               |
| 外部平台 ID | `VARCHAR(128)`             |
| 枚举字段    | `VARCHAR(32)` + Java Enum  |
| 日期字段    | `DATE`                     |
| 时间字段    | `DATETIME(3)`              |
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
| `role`          | VARCHAR(32)  | 管理员或普通成员           |
| `status`        | VARCHAR(32)  | 正常、停用、退队等          |
| `created_at`    | DATETIME     | 创建时间               |
| `updated_at`    | DATETIME     | 更新时间               |
| `token_ver`     | INT          | jwt token版本，非空，默认0 |

- 一个人只属于一个队伍，如果有调换队伍情况直接更新该字段，ACM队伍功能日后更新，这里先占着位置

- role的枚举可以设计SUPER_ADMIN，ADMIN和MEMBER

- status的枚举可以设计ACTIVE，DISABLED，RETIRED

# oj_account OJ账号表

| 字段                   | 类型           | 说明               |
| -------------------- | ------------ | ---------------- |
| `id`                 | BIGINT       | PK，内部账号 ID       |
| `user_id`            | BIGINT       | FK，所属用户          |
| `platform`           | VARCHAR(32)  | OJ 平台            |
| `oj_username`        | VARCHAR(128) | OJ 用户名           |
| `oj_user_id`         | VARCHAR(128) | 平台的用户ID，可空       |
| `current_rating`     | INT          | 当前Rating，可空      |
| `max_rating`         | INT          | 历史最高Rating，可空    |
| `rating_title`       | VARCHAR(32)  | Rating对应的头衔      |
| `created_at`         | DATETIME     | 绑定时间             |
| `updated_at`         | DATETIME     | 更新时间             |
| `unbound_at`         | DATETIME     | 解绑时间，可空          |
| `last_submission_id` | BIGINT       | 最近一次同步的最大提交ID，可空 |
| `last_synced_at`     | DATETIME(3)  | 最后一次完整成功同步时间     |
| `sync_status`        | VARCHAR(32)  | 当前同步状态           |
| `history_complete`   | BOOLEAN      | -                |

- 与本管理平台的用户id通过外键连接

- 区分user_id：本平台用户id、oj_user_id：oj上的用户id和id：表id

- oj_account在创建用户时绑定，后面每天自动更新oj信息

- 约束：`UNIQUE(oj_user_id, platform)`、`UNIQUE(platform, oj_username)`

- UNBOUND_AT为空时表示未解绑，用于统计历史数据

# oj_statistic OJ统计表

定时采集用户训练数据，每天进行一次数据同步

| 字段                        | 类型          | 说明              |
| ------------------------- | ----------- | --------------- |
| `id`                      | BIGINT      | PK              |
| `oj_account_id`           | BIGINT      | FK              |
| `total_solved`            | INT         | 截至统计时的累计通过题数，可空 |
| `total_submissions`       | INT         | 累计提交次数，可空       |
| `rating`                  | INT         | 统计时的 Rating，可空  |
| `difficulty_distribution` | JSON        | 各难度的通过题数，可空     |
| `statistic_date`          | DATE        | 数据统计时间          |
| `source`                  | VARCHAR(32) | 数据更新来源          |
| `updated_at`              | DATETIME    | 数据入库时间          |

- 各难度通过题数采用json，因为不同oj平台的难度分类不一样，交给业务层处理

- 数据统计时间指的是统计的哪一天的数据，数据入库时间指的是写入该条数据的时间

- 数据更新来源分为自动和手动，有些没有提供api的网站可以靠用户手动输入，枚举设为AUTO和MANUAL

- 约束`UNIQUE(oj_user_id, statistic_date)`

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

- 约束`UNIQUE (oj_user_id, submission_id)`

- 索引`INDEX idx_submission_account_time (oj_account_id, submmited_at)`

- 题目标签指的是该oj上的题目知识点标签，后期考虑按类型分

- 如果同步时仍处于评测中，则考虑重试

- 提交结果可以设置枚举PENDING, AC, WA, TLE, MLE, RE, CE, OTHER等

- cf上的problem_id分为比赛题目：contestID:index和题库题目：problemsetName:index

# oj_contests OJ比赛记录表

| 字段                 | 类型            | 说明            |
| ------------------ | ------------- | ------------- |
| `id`               | BIGINT        | PK            |
| `oj_account_id`    | BIGINT        | FK            |
| `contest_id`       | VARCHAR(128)  | 外部比赛 ID，可空    |
| `contest_name`     | VARCHAR(256)  | 比赛名称，可空       |
| `contest_start_at` | DATETIME      | 比赛开始时间，可空     |
| `contest_end_at`   | DATETIME      | 比赛结束时间，可空     |
| `participant_type` | VARCHAR(32)   | 参赛方式          |
| `solved_count`     | INT           | 通过题数，可空       |
| `contest_rank`     | INT           | 排名，可空         |
| `penalty`          | INT           | 罚时，可空         |
| `score`            | DECIMAL(12,4) | 比赛得分，可空       |
| `old_rating`       | INT           | 比赛前 Rating，可空 |
| `new_rating`       | INT           | 比赛后 Rating，可空 |
| `updated_at`       | DATETIME      | rating更新时间    |

- rating更新需要一段时间，所以如果是计算中的rating，可以考虑留空，等待更新重试

- 约束`UNIQUE(oj_user_id, contest_id, participant_type)`

- 索引`INDEX idx_oj_contest(oj_user_id, contest_start_at)`

# attendance_session 考勤场次表

每发起一次签到，都会在这里记录

| 字段            | 类型           | 说明      |
| ------------- | ------------ | ------- |
| `id`          | BIGINT       | PK，场次ID |
| `title`       | VARCHAR(128) | 考勤标题    |
| `description` | VARCHAR(512) | 考勤描述，可空 |
| `created_by`  | BIGINT       | FK，发起人  |
| `start_at`    | DATETIME     | 签到开始时间  |
| `late_at`     | DATETIME     | 迟到时间，可选 |
| `end_at`      | DATETIME     | 签到截止时间  |
| `status`      | VARCHAR(32)  | 场次状态    |
| `created_at`  | DATETIME     | 创建时间    |
| `updated_at`  | DATETIME     | 更新时间    |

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
| `leave_reason` | VARCHAR(512) | 请假原因      |
| `check_in_at`  | DATETIME     | 实际签到时间    |
| `leave_req_at` | DATETIME     | 请假请求时间    |
| `created_at`   | DATETIME     | 创建时间      |
| `updated_at`   | DATETIME     | 更新时间      |

- 考勤状态使用枚举设计：PENDING、PRESENT、LATE、ABSENT、LEAVE

- 约束UNIQUE(session_id, user_id)

- 索引INDEX idx_attendance_user_session(user_id, session_id)


