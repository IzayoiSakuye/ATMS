ALTER TABLE attendance_records
    ADD COLUMN corrected_by BIGINT NULL,
    ADD COLUMN corrected_at DATETIME(3) NULL,
    ADD COLUMN correction_reason VARCHAR(512) NULL,
    ADD CONSTRAINT fk_attendance_record_corrected_by FOREIGN KEY (corrected_by) REFERENCES `user` (id);

UPDATE attendance_records r
JOIN (
    SELECT record_id, operator_id, corrected_at, reason,
           ROW_NUMBER() OVER (PARTITION BY record_id ORDER BY corrected_at DESC, id DESC) AS correction_rank
    FROM attendance_record_correction
) latest ON latest.record_id = r.id AND latest.correction_rank = 1
SET r.corrected_by = latest.operator_id,
    r.corrected_at = latest.corrected_at,
    r.correction_reason = latest.reason,
    r.updated_at = r.updated_at;

DROP TABLE attendance_record_correction;
