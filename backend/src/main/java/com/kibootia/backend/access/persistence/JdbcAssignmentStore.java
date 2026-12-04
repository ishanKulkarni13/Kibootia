package com.kibootia.backend.access.persistence;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import com.kibootia.backend.access.application.Assignment;
import com.kibootia.backend.access.application.AssignmentStore;
import com.kibootia.backend.platform.persistence.UuidBytes;
import com.kibootia.backend.platform.persistence.UuidV7;
import com.kibootia.backend.platform.tenancy.TenantContext;

/** Single assignments in the {@code role_assignment} table. Assignments of a deleted role do not exist. */
@Repository
class JdbcAssignmentStore implements AssignmentStore {

	private static final String SELECT = """
			select ra.id, ra.user_id, ra.role_id, ra.scope_node_id, ra.valid_from, ra.valid_until, ra.suspended_at,
			       ra.assigned_at, ra.assigned_by
			from role_assignment ra
			join role r on r.id = ra.role_id and r.tenant_id = ra.tenant_id and r.deleted_at is null
			where ra.tenant_id = :tenant
			""";

	private final JdbcClient jdbc;

	private final Clock clock;

	JdbcAssignmentStore(JdbcClient jdbc, Clock clock) {
		this.jdbc = jdbc;
		this.clock = clock;
	}

	@Override
	public List<Assignment> ofUser(UUID userId) {
		return this.jdbc.sql(SELECT + " and ra.user_id = :user order by ra.assigned_at, ra.id")
			.param("tenant", tenant())
			.param("user", bytes(userId))
			.query((rs, row) -> assignment(rs))
			.list();
	}

	@Override
	public List<Assignment> atNode(UUID node) {
		return this.jdbc.sql(SELECT + " and ra.scope_node_id = :node order by ra.assigned_at, ra.id")
			.param("tenant", tenant())
			.param("node", bytes(node))
			.query((rs, row) -> assignment(rs))
			.list();
	}

	@Override
	public Optional<Assignment> find(UUID id) {
		return this.jdbc.sql(SELECT + " and ra.id = :id")
			.param("tenant", tenant())
			.param("id", bytes(id))
			.query((rs, row) -> assignment(rs))
			.optional();
	}

	@Override
	public Optional<Assignment> find(UUID userId, UUID roleId, UUID node) {
		return this.jdbc.sql(SELECT + " and ra.user_id = :user and ra.role_id = :role and ra.scope_node_id = :node")
			.param("tenant", tenant())
			.param("user", bytes(userId))
			.param("role", bytes(roleId))
			.param("node", bytes(node))
			.query((rs, row) -> assignment(rs))
			.optional();
	}

	@Override
	public Assignment insert(UUID userId, UUID roleId, UUID node, Instant validFrom, Instant validUntil,
			UUID assignedBy) {
		UUID id = UuidV7.next(this.clock);
		this.jdbc.sql("""
				insert into role_assignment (id, tenant_id, user_id, role_id, scope_node_id, valid_from, valid_until,
				    assigned_at, assigned_by)
				values (:id, :tenant, :user, :role, :node, :from, :until, :at, :by)
				""")
			.param("id", bytes(id))
			.param("tenant", tenant())
			.param("user", bytes(userId))
			.param("role", bytes(roleId))
			.param("node", bytes(node))
			.param("from", time(validFrom))
			.param("until", time(validUntil))
			.param("at", time(this.clock.instant()))
			.param("by", bytes(assignedBy))
			.update();
		return find(id).orElseThrow();
	}

	@Override
	public Assignment change(UUID id, Instant validFrom, Instant validUntil, Instant suspendedAt) {
		this.jdbc.sql("""
				update role_assignment set valid_from = :from, valid_until = :until, suspended_at = :suspended
				where tenant_id = :tenant and id = :id
				""")
			.param("from", time(validFrom))
			.param("until", time(validUntil))
			.param("suspended", time(suspendedAt))
			.param("tenant", tenant())
			.param("id", bytes(id))
			.update();
		return find(id).orElseThrow();
	}

	@Override
	public void delete(UUID id) {
		this.jdbc.sql("delete from role_assignment where tenant_id = :tenant and id = :id")
			.param("tenant", tenant())
			.param("id", bytes(id))
			.update();
	}

	@Override
	public List<UUID> standingOrganizationHolders(UUID roleId) {
		return this.jdbc.sql("""
				select user_id from role_assignment
				where tenant_id = :tenant and role_id = :role and scope_node_id = tenant_id
				  and suspended_at is null and valid_until is null and (valid_from is null or valid_from <= :now)
				""")
			.param("tenant", tenant())
			.param("role", bytes(roleId))
			.param("now", time(this.clock.instant()))
			.query((rs, row) -> uuid(rs, "user_id"))
			.list();
	}

	private static Assignment assignment(ResultSet rs) throws SQLException {
		return new Assignment(uuid(rs, "id"), uuid(rs, "user_id"), uuid(rs, "role_id"), uuid(rs, "scope_node_id"),
				instant(rs, "valid_from"), instant(rs, "valid_until"), instant(rs, "suspended_at"),
				instant(rs, "assigned_at"), uuid(rs, "assigned_by"));
	}

	private static Instant instant(ResultSet rs, String column) throws SQLException {
		LocalDateTime value = rs.getObject(column, LocalDateTime.class);
		return (value == null) ? null : value.toInstant(ZoneOffset.UTC);
	}

	private static LocalDateTime time(Instant instant) {
		return (instant == null) ? null : LocalDateTime.ofInstant(instant, ZoneOffset.UTC);
	}

	private static byte[] tenant() {
		return bytes(TenantContext.require());
	}

	private static byte[] bytes(UUID id) {
		return UuidBytes.toBytes(id);
	}

	private static UUID uuid(ResultSet rs, String column) throws SQLException {
		return UuidBytes.fromBytes(rs.getBytes(column));
	}

}
