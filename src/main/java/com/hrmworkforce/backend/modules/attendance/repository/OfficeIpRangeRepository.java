package com.hrmworkforce.backend.modules.attendance.repository;

import com.hrmworkforce.backend.modules.attendance.dto.KioskDtos.IpRangeResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
@RequiredArgsConstructor
public class OfficeIpRangeRepository {

    private static final RowMapper<IpRangeResponse> RANGE = (row, index) -> new IpRangeResponse(
            row.getObject("id", UUID.class), row.getObject("office_id", UUID.class),
            row.getString("cidr"), row.getString("note"));

    private final JdbcTemplate jdbc;

    public List<IpRangeResponse> findAll(UUID officeId) {
        return jdbc.query("""
                select id, office_id, cast(cidr as text) as cidr, note
                from office_ip_ranges where office_id = ? order by office_ip_ranges.cidr
                """, RANGE, officeId);
    }

    public String canonicalCidr(String cidr) {
        // Chỉ ép kiểu sau khi kiểm tra dữ liệu để PostgreSQL không ép kiểu literal lỗi lúc lập kế hoạch.
        return jdbc.queryForObject("""
                select case when host(address) = host(network(address)) then cast(network(address) as text) end
                from (select cast(case when pg_input_is_valid(?, 'inet') then ? end as inet) as address) input
                """, String.class, cidr, cidr);
    }

    public Optional<IpRangeResponse> insert(UUID officeId, String cidr, String note) {
        return jdbc.query("""
                insert into office_ip_ranges (office_id, cidr, note) values (?, cast(? as cidr), ?)
                on conflict (office_id, cidr) do nothing
                returning id, office_id, cast(cidr as text) as cidr, note
                """, RANGE, officeId, cidr, note).stream().findFirst();
    }

    public boolean delete(UUID officeId, UUID id) {
        return jdbc.update("delete from office_ip_ranges where office_id = ? and id = ?", officeId, id) > 0;
    }

    public boolean outsideConfiguredRanges(UUID officeId, String ip) {
        // Tính trong một câu lệnh để thêm/xóa dải đồng thời không làm lệch hai phép kiểm tra.
        return Boolean.TRUE.equals(jdbc.queryForObject("""
                select count(*) > 0 and not coalesce(bool_or(cidr >>=
                    cast(case when pg_input_is_valid(?, 'inet') then ? end as inet)), false)
                from office_ip_ranges where office_id = ?
                """, Boolean.class, ip, ip, officeId));
    }
}
