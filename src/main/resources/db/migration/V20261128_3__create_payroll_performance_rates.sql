CREATE TABLE payroll_performance_rates
(
    id             uuid PRIMARY KEY DEFAULT uuidv7(),
    level          varchar(20)    NOT NULL,
    position_id    uuid REFERENCES positions (id),
    amount         numeric(15, 0) NOT NULL,
    effective_from date           NOT NULL,
    created_at     timestamptz    NOT NULL DEFAULT now(),
    updated_at     timestamptz    NOT NULL DEFAULT now(),
    created_by     uuid,
    updated_by     uuid,
    version        bigint         NOT NULL DEFAULT 0,
    CONSTRAINT ck_payroll_performance_rates_level CHECK (level IN
        ('INTERN', 'FRESHER', 'JUNIOR', 'MIDDLE', 'SENIOR', 'LEAD', 'PRINCIPAL')),
    CONSTRAINT ck_payroll_performance_rates_amount CHECK (amount >= 0),
    CONSTRAINT uk_payroll_performance_rates_effective UNIQUE NULLS NOT DISTINCT (level, position_id, effective_from)
);

INSERT INTO payroll_performance_rates (level, amount, effective_from)
VALUES ('INTERN', 0, DATE '2026-01-01'),
       ('FRESHER', 1000000, DATE '2026-01-01'),
       ('JUNIOR', 2000000, DATE '2026-01-01'),
       ('MIDDLE', 3000000, DATE '2026-01-01'),
       ('SENIOR', 4500000, DATE '2026-01-01'),
       ('LEAD', 6000000, DATE '2026-01-01'),
       ('PRINCIPAL', 8000000, DATE '2026-01-01');
