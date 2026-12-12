ALTER TABLE oj_account
    ADD COLUMN account_kind ENUM('VERIFIED', 'MANUAL') NOT NULL DEFAULT 'VERIFIED',
    DROP INDEX uk_oj_platform_user,
    DROP INDEX uk_oj_platform_handle;

ALTER TABLE oj_account
    MODIFY COLUMN active_user_id BIGINT
        GENERATED ALWAYS AS (IF(unbound_at IS NULL AND account_kind = 'VERIFIED', user_id, NULL)) STORED,
    MODIFY COLUMN active_handle_key VARCHAR(128) COLLATE utf8mb4_bin
        GENERATED ALWAYS AS (IF(unbound_at IS NULL AND account_kind = 'VERIFIED', LOWER(oj_username), NULL)) STORED,
    ADD COLUMN manual_username_key VARCHAR(128) COLLATE utf8mb4_bin
        GENERATED ALWAYS AS (IF(unbound_at IS NULL AND account_kind = 'MANUAL',
            IF(platform = 'CODEFORCES', LOWER(oj_username), oj_username), NULL)) STORED,
    ADD CONSTRAINT uk_oj_platform_user UNIQUE (platform, active_user_id),
    ADD CONSTRAINT uk_oj_platform_handle UNIQUE (platform, active_handle_key),
    ADD CONSTRAINT uk_oj_manual_account UNIQUE (user_id, platform, manual_username_key);

ALTER TABLE oj_statistic
    MODIFY COLUMN source VARCHAR(32) NULL,
    ADD COLUMN daily_submissions INT NULL,
    ADD COLUMN daily_solved INT NULL,
    ADD COLUMN daily_rating INT NULL,
    ADD COLUMN daily_source ENUM('MANUAL', 'AUTO') NULL,
    ADD COLUMN daily_updated_at DATETIME(3) NULL;

ALTER TABLE oj_contests
    MODIFY COLUMN contest_id VARCHAR(128) NULL,
    ADD COLUMN source ENUM('MANUAL', 'AUTO') NOT NULL DEFAULT 'AUTO',
    ADD COLUMN contest_date DATE NULL,
    ADD COLUMN total_problems INT NULL,
    ADD COLUMN contest_url VARCHAR(2048) NULL,
    ADD COLUMN upsolved_count INT NULL,
    DROP INDEX uk_oj_contest,
    ADD CONSTRAINT uk_oj_contest UNIQUE (oj_account_id, contest_id, participant_type, source);
