-- Owner of this table: CR-13 InspectionCase. Binary NO PAD collations keep comparisons byte-exact
-- (trailing spaces and case are significant). Every indexed column has a bounded length, so no
-- prefix index is needed and the unique constraint compares complete values.
CREATE TABLE inspection_case (
    case_id          CHAR(36)     CHARACTER SET ascii   COLLATE ascii_nopad_bin   NOT NULL,
    owner_principal  VARCHAR(255) CHARACTER SET utf8mb4 COLLATE utf8mb4_nopad_bin NOT NULL,
    idempotency_key  VARCHAR(128) CHARACTER SET ascii   COLLATE ascii_nopad_bin   NOT NULL,
    equipment_id     VARCHAR(128) CHARACTER SET utf8mb4 COLLATE utf8mb4_nopad_bin NOT NULL,
    correlation_id   VARCHAR(128) CHARACTER SET utf8mb4 COLLATE utf8mb4_nopad_bin NOT NULL,
    status           VARCHAR(32)  CHARACTER SET ascii   COLLATE ascii_nopad_bin   NOT NULL,
    created_at       DATETIME(6)  NOT NULL,
    updated_at       DATETIME(6)  NOT NULL,
    CONSTRAINT pk_inspection_case PRIMARY KEY (case_id),
    CONSTRAINT uk_inspection_case_owner_idempotency UNIQUE (owner_principal, idempotency_key)
) ENGINE = InnoDB;
