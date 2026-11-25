CREATE TABLE kiosk_devices (
    id                      uuid PRIMARY KEY DEFAULT uuidv7(),
    office_id               uuid NOT NULL REFERENCES offices (id),
    name                    varchar(100) NOT NULL,
    status                  varchar(10) NOT NULL CHECK (status IN ('UNPAIRED', 'ACTIVE', 'REVOKED')),
    pairing_code_hash       varchar(64) UNIQUE,
    pairing_code_expires_at timestamptz,
    token_hash              varchar(64) UNIQUE,
    created_at              timestamptz NOT NULL DEFAULT now(),
    updated_at              timestamptz NOT NULL DEFAULT now(),
    created_by              uuid,
    updated_by              uuid,
    version                 bigint NOT NULL DEFAULT 0,
    CONSTRAINT ck_kiosk_device_credentials CHECK (
        (status = 'UNPAIRED' AND pairing_code_hash IS NOT NULL AND pairing_code_expires_at IS NOT NULL AND token_hash IS NULL) OR
        (status = 'ACTIVE' AND pairing_code_hash IS NULL AND pairing_code_expires_at IS NULL AND token_hash IS NOT NULL) OR
        (status = 'REVOKED' AND pairing_code_hash IS NULL AND pairing_code_expires_at IS NULL AND token_hash IS NULL)
    )
);
CREATE INDEX idx_kiosk_devices_office ON kiosk_devices (office_id);

CREATE TABLE office_ip_ranges (
    id        uuid PRIMARY KEY DEFAULT uuidv7(),
    office_id uuid NOT NULL REFERENCES offices (id),
    cidr      cidr NOT NULL,
    note      varchar(255),
    UNIQUE (office_id, cidr)
);

ALTER TABLE attendance_punches
    ADD COLUMN outside_network boolean NOT NULL DEFAULT false,
    ADD CONSTRAINT fk_attendance_punches_kiosk_device FOREIGN KEY (kiosk_device_id) REFERENCES kiosk_devices (id);

DELETE FROM role_permissions WHERE permission_id IN (SELECT id FROM permissions WHERE code = 'attendance:kiosk');
DELETE FROM permissions WHERE code = 'attendance:kiosk';

INSERT INTO permissions (code, name, description) VALUES
    ('kiosk:manage', 'Manage attendance kiosks', 'Manage kiosk devices and IP ranges within the data scope');
INSERT INTO role_permissions (role_id, permission_id)
SELECT r.id, p.id FROM roles r, permissions p
WHERE p.code = 'kiosk:manage' AND r.code IN ('ADMIN', 'HR', 'HR_COMPANY');

INSERT INTO policy_definitions (key, value_type, description, owner_module, office_overridable)
VALUES ('attendance.ip_check_mode', 'STRING', 'Kiosk office IP check: OFF, AUDIT or ENFORCE', 'attendance', false);
INSERT INTO policy_values (policy_key, office_id, value, valid_from)
VALUES ('attendance.ip_check_mode', NULL, 'AUDIT', DATE '2000-01-01');
