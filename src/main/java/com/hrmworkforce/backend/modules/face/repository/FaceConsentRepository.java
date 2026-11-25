package com.hrmworkforce.backend.modules.face.repository;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

@Repository
@RequiredArgsConstructor
public class FaceConsentRepository {

    private static final RowMapper<Consent> CONSENT = (rs, row) -> new Consent(
            rs.getObject("id", UUID.class), rs.getObject("employee_id", UUID.class),
            rs.getObject("policy_version", Integer.class), rs.getObject("recorded_by_user_id", UUID.class),
            rs.getTimestamp("consented_at").toInstant(), instant(rs.getTimestamp("withdrawal_requested_at")),
            instant(rs.getTimestamp("withdrawn_at")));

    private final NamedParameterJdbcTemplate jdbc;

    public record Terms(int version, String contentVi, String contentEn) {
    }

    public record Consent(UUID id, UUID employeeId, Integer version, UUID userId, Instant consentedAt,
                          Instant withdrawalRequestedAt, Instant withdrawnAt) {
    }

    public Terms currentTerms() {
        return jdbc.getJdbcOperations().queryForObject("""
                select version, content_vi, content_en from face_consent_versions order by version desc limit 1
                """, (rs, row) -> new Terms(rs.getInt("version"), rs.getString("content_vi"), rs.getString("content_en")));
    }

    public Consent latest(UUID employeeId) {
        return latestByEmployeeIds(List.of(employeeId)).get(employeeId);
    }

    public Map<UUID, Consent> latestByEmployeeIds(Collection<UUID> employeeIds) {
        if (employeeIds.isEmpty()) {
            return Map.of();
        }
        return jdbc.query("""
                select distinct on (employee_id) id, employee_id, policy_version, recorded_by_user_id,
                    consented_at, withdrawal_requested_at, withdrawn_at
                from face_consent_records where employee_id in (:employeeIds)
                order by employee_id, (withdrawn_at is null) desc, consented_at desc, id desc
                """, Map.of("employeeIds", employeeIds), CONSENT).stream()
                .collect(Collectors.toMap(Consent::employeeId, Function.identity()));
    }

    public Set<UUID> pendingEmployeeIds() {
        return new HashSet<>(jdbc.getJdbcOperations().queryForList("""
                select employee_id from face_consent_records
                where withdrawal_requested_at is not null and withdrawn_at is null
                """, UUID.class));
    }

    // Đăng ký, đồng ý và rút lại của cùng nhân viên phải có thứ tự kể cả khi chưa có dòng hồ sơ.
    public void lockEmployee(UUID employeeId) {
        jdbc.query("select pg_advisory_xact_lock(hashtextextended(:key, 0))",
                Map.of("key", "face-consent:" + employeeId), rs -> null);
    }

    public void accept(UUID employeeId, UUID userId, Terms terms, Instant now) {
        jdbc.update("""
                insert into face_consent_records
                    (employee_id, policy_version, source, content_vi, content_en, recorded_by_user_id, consented_at)
                values (:employeeId, :version, 'EMPLOYEE', :contentVi, :contentEn, :userId, :now)
                """, Map.of("employeeId", employeeId, "version", terms.version(), "contentVi", terms.contentVi(),
                "contentEn", terms.contentEn(), "userId", userId, "now", Timestamp.from(now)));
    }

    public void requestWithdrawal(UUID consentId, Instant now) {
        jdbc.update("update face_consent_records set withdrawal_requested_at = :now where id = :id",
                Map.of("id", consentId, "now", Timestamp.from(now)));
    }

    public void completeWithdrawal(UUID employeeId, Instant now) {
        jdbc.update("""
                update face_consent_records set withdrawn_at = :now
                where employee_id = :employeeId and withdrawn_at is null
                """, Map.of("employeeId", employeeId, "now", Timestamp.from(now)));
    }

    private static Instant instant(Timestamp timestamp) {
        return timestamp == null ? null : timestamp.toInstant();
    }
}
