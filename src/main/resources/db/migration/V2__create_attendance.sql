CREATE TABLE attendance_session (
    id BIGINT NOT NULL AUTO_INCREMENT,
    title VARCHAR(128) NOT NULL,
    description VARCHAR(512) NULL,
    created_by BIGINT NOT NULL,
    start_at DATETIME(3) NOT NULL,
    late_at DATETIME(3) NULL,
    end_at DATETIME(3) NOT NULL,
    closed_at DATETIME(3) NULL,
    status VARCHAR(32) NOT NULL,
    created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    PRIMARY KEY (id),
    INDEX idx_start_at (start_at),
    CONSTRAINT fk_attendance_creator FOREIGN KEY (created_by) REFERENCES `user` (id),
    CONSTRAINT ck_attendance_session_times CHECK (
        end_at > start_at AND (late_at IS NULL OR (late_at >= start_at AND late_at < end_at))
    ),
    CONSTRAINT ck_attendance_session_status CHECK (
        (status IN ('SCHEDULED', 'ACTIVE', 'CANCELLED') AND closed_at IS NULL)
        OR (status = 'CLOSED' AND closed_at IS NOT NULL AND closed_at BETWEEN start_at AND end_at)
    )
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4;

CREATE TABLE attendance_records (
    id BIGINT NOT NULL AUTO_INCREMENT,
    user_id BIGINT NOT NULL,
    session_id BIGINT NOT NULL,
    status VARCHAR(32) NOT NULL,
    check_in_at DATETIME(3) NULL,
    created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    PRIMARY KEY (id),
    CONSTRAINT uk_attendance_session_user UNIQUE (session_id, user_id),
    INDEX idx_attendance_user_session (user_id, session_id),
    CONSTRAINT fk_attendance_record_user FOREIGN KEY (user_id) REFERENCES `user` (id),
    CONSTRAINT fk_attendance_record_session FOREIGN KEY (session_id) REFERENCES attendance_session (id),
    CONSTRAINT ck_attendance_record_status CHECK (
        (status IN ('PRESENT', 'LATE') AND check_in_at IS NOT NULL)
        OR (status IN ('PENDING', 'ABSENT', 'LEAVE') AND check_in_at IS NULL)
    )
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4;

CREATE TABLE attendance_leave (
    id BIGINT NOT NULL AUTO_INCREMENT,
    user_id BIGINT NOT NULL,
    leave_date DATE NOT NULL,
    reason VARCHAR(512) NOT NULL,
    created_at DATETIME(3) NOT NULL,
    PRIMARY KEY (id),
    CONSTRAINT uk_attendance_leave_user_date UNIQUE (user_id, leave_date),
    CONSTRAINT fk_attendance_leave_user FOREIGN KEY (user_id) REFERENCES `user` (id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4;

CREATE TABLE attendance_record_correction (
    id BIGINT NOT NULL AUTO_INCREMENT,
    record_id BIGINT NOT NULL,
    operator_id BIGINT NOT NULL,
    corrected_at DATETIME(3) NOT NULL,
    reason VARCHAR(512) NOT NULL,
    PRIMARY KEY (id),
    CONSTRAINT fk_attendance_correction_record FOREIGN KEY (record_id) REFERENCES attendance_records (id),
    CONSTRAINT fk_attendance_correction_operator FOREIGN KEY (operator_id) REFERENCES `user` (id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4;
