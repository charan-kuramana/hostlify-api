-- History of changes to a resident's stay: room/bed transfers and rent changes.
CREATE TABLE stay_changes (
    id              BIGSERIAL PRIMARY KEY,
    booking_id      BIGINT       NOT NULL REFERENCES booking_checkins(id),
    hostel_id       BIGINT       NOT NULL,
    change_type     VARCHAR(20)  NOT NULL,          -- TRANSFER | RENT
    from_bed_id     BIGINT,
    to_bed_id       BIGINT,
    from_label      VARCHAR(120),                   -- "Room 101 · Bed A" at the time of the change
    to_label        VARCHAR(120),
    old_rent        NUMERIC(10,2),
    new_rent        NUMERIC(10,2),
    effective_date  DATE         NOT NULL,
    note            VARCHAR(500),
    changed_by      BIGINT,
    created_at      TIMESTAMP    NOT NULL DEFAULT now()
);
CREATE INDEX idx_stay_changes_booking ON stay_changes(booking_id);
