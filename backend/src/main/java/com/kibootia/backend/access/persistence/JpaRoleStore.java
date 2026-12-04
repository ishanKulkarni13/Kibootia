package com.kibootia.backend.access.persistence;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;

import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.stereotype.Repository;

import com.kibootia.backend.access.application.Role;
import com.kibootia.backend.access.application.RoleStore;
import com.kibootia.backend.platform.authorization.Grant;
import com.kibootia.backend.platform.authorization.Reach;
import com.kibootia.backend.platform.persistence.UuidBytes;
import com.kibootia.backend.platform.tenancy.TenantContext;

/**
 * Keeps roles in MySQL. A role is a JPA entity, with the conventions of every business table. Its grants (ADR 0054) and
 * who holds it are rows in link tables, written with SQL that names the tenant itself (ADR 0028): there is nothing in them
 * worth a version or a soft delete, and the audit log is their history (ADR 0050).
 */
@Repository
class JpaRoleStore implements RoleStore {

	private static final String ADMIN_DESCRIPTION = "Holds every permission, for every record. Cannot be edited or deleted.";

	private static final String USER_DESCRIPTION = "Given to everyone who signs in.";

	private final RoleRepository roles;

	private final JdbcClient jdbc;

	private final EntityManager entityManager;

	private final Clock clock;

	JpaRoleStore(RoleRepository roles, JdbcClient jdbc, EntityManager entityManager, Clock clock) {
		this.roles = roles;
		this.jdbc = jdbc;
		this.entityManager = entityManager;
		this.clock = clock;
	}

	@Override
	public Role insert(String name, String description, Set<Grant> grants) {
		RoleEntity entity = this.roles.saveAndFlush(new RoleEntity(name, description, null));
		insertGrants(entity.getId(), grants);
		return toRole(entity, grants, 0);
	}

	@Override
	public Optional<Role> find(UUID id) {
		return this.roles.findById(id).map((entity) -> toRoles(List.of(entity)).get(0));
	}

	@Override
	public Optional<Role> findBuiltIn(Role.BuiltIn which) {
		return this.roles.findByBuiltIn(which).map((entity) -> toRoles(List.of(entity)).get(0));
	}

	@Override
	public Page<Role> list(Pageable pageable) {
		Page<RoleEntity> page = this.roles.findAll(pageable);
		return new PageImpl<>(toRoles(page.getContent()), pageable, page.getTotalElements());
	}

	@Override
	public List<Role> findAll(Collection<UUID> ids) {
		if (ids.isEmpty()) {
			return List.of();
		}
		return toRoles(this.roles.findAllByIdIn(ids));
	}

	@Override
	public boolean nameInUse(String name, UUID except) {
		return this.roles.nameInUse(name, except);
	}

	@Override
	public Role update(UUID id, long expectedVersion, String name, String description, Set<Grant> grants) {
		RoleEntity entity = this.roles.findById(id).orElseThrow();
		if (entity.getVersion() != expectedVersion) {
			throw new ObjectOptimisticLockingFailureException(RoleEntity.class, id);
		}
		boolean rowChanged = !entity.getName().equals(name) || !entity.getDescription().equals(description);
		entity.change(name, description);
		this.roles.saveAndFlush(entity);
		if (!rowChanged) {
			// Only what the role allows changed, which the entity does not see: advance the version anyway, so another
			// editor who started from the old version is refused. This lock increments at once, so the answer shows the
			// new version; an optimistic force-increment would only do it at commit.
			this.entityManager.lock(entity, LockModeType.PESSIMISTIC_FORCE_INCREMENT);
		}
		replaceGrants(id, grants);
		return toRoles(List.of(entity)).get(0);
	}

	@Override
	public void softDelete(UUID id) {
		this.roles.findById(id).ifPresent(this.roles::delete);
		this.roles.flush();
	}

	@Override
	public int purgeDeletedBefore(java.time.Instant cutoff) {
		this.entityManager.flush();
		this.entityManager.clear();
		// role_grant rows go with the role (ON DELETE CASCADE); rows a legacy installation still has in role_permission
		// do not, so they are removed first.
		this.jdbc.sql("""
				delete rp from role_permission rp join role r on r.id = rp.role_id and r.tenant_id = rp.tenant_id
				where r.tenant_id = :tenant and r.deleted_at is not null and r.deleted_at < :cutoff
				""")
			.param("tenant", tenant())
			.param("cutoff", LocalDateTime.ofInstant(cutoff, ZoneOffset.UTC))
			.update();
		return this.jdbc
			.sql("delete from role where tenant_id = :tenant and deleted_at is not null and deleted_at < :cutoff")
			.param("tenant", tenant())
			.param("cutoff", LocalDateTime.ofInstant(cutoff, ZoneOffset.UTC))
			.update();
	}

	@Override
	public void ensureBuiltInRoles(Set<Grant> administrator, Set<Grant> userRole) {
		RoleEntity admin = this.roles.findByBuiltIn(Role.BuiltIn.ADMIN)
			.orElseGet(() -> this.roles.save(new RoleEntity("Administrator", ADMIN_DESCRIPTION, Role.BuiltIn.ADMIN)));
		RoleEntity user = this.roles.findByBuiltIn(Role.BuiltIn.USER)
			.orElseGet(() -> this.roles.save(new RoleEntity("User", USER_DESCRIPTION, Role.BuiltIn.USER)));
		this.roles.flush();
		// The administrator role is not editable, so it is simply kept complete: an action a module adds later is granted
		// to it at the next start, and administrators do not lose access to new features (milestone 8, section 8).
		insertGrants(admin.getId(), administrator);
		for (Grant grant : userRole) {
			// The seed row records that the user role has been offered this action. Only the first offer adds it, so an
			// administrator who takes it off, or narrows its reach, is not overruled at the next start.
			int offered = this.jdbc
				.sql("insert ignore into role_permission_seed (tenant_id, permission) values (:tenant, :permission)")
				.param("tenant", tenant())
				.param("permission", grant.action())
				.update();
			if (offered == 1) {
				insertGrants(user.getId(), Set.of(grant));
			}
		}
	}

	@Override
	public int convertLegacyPermissions(java.util.function.Function<String, Optional<Grant>> conversion) {
		// Every tenant at once: this is a data migration, so each statement names the tenant of the row it moves.
		record Legacy(byte[] tenant, byte[] role, String permission) {
		}
		// sql: every tenant, a data migration: each statement below names the tenant of the row it moves (rule 14)
		List<Legacy> rows = this.jdbc.sql("select tenant_id, role_id, permission from role_permission")
			.query((rs, row) -> new Legacy(rs.getBytes("tenant_id"), rs.getBytes("role_id"), rs.getString("permission")))
			.list();
		int converted = 0;
		for (Legacy row : rows) {
			Optional<Grant> grant = conversion.apply(row.permission());
			if (grant.isEmpty()) {
				continue;
			}
			this.jdbc.sql("""
					insert ignore into role_grant (tenant_id, role_id, action, reach, effect)
					values (:tenant, :role, :action, :reach, :effect)
					""")
				.param("tenant", row.tenant())
				.param("role", row.role())
				.param("action", grant.get().action())
				.param("reach", grant.get().reach().code())
				.param("effect", grant.get().effect().name())
				.update();
			this.jdbc.sql("delete from role_permission where tenant_id = :tenant and role_id = :role and permission = :permission")
				.param("tenant", row.tenant())
				.param("role", row.role())
				.param("permission", row.permission())
				.update();
			converted++;
		}
		return converted;
	}

	@Override
	public boolean lock(UUID roleId) {
		return this.roles.lockById(roleId).isPresent();
	}

	@Override
	public Set<UUID> roleIdsOf(UUID userId) {
		return new LinkedHashSet<>(this.jdbc
			.sql("""
				select role_id from role_assignment where tenant_id = :tenant and user_id = :user
				  and scope_node_id = tenant_id and suspended_at is null
				  and (valid_from is null or valid_from <= :now) and (valid_until is null or valid_until > :now)
				""")
			.param("tenant", tenant())
			.param("user", UuidBytes.toBytes(userId))
			.param("now", now())
			.query((rs, row) -> uuid(rs, "role_id"))
			.list());
	}

	@Override
	public Map<UUID, Set<UUID>> roleIdsOfAll(Collection<UUID> userIds) {
		Map<UUID, Set<UUID>> result = new HashMap<>();
		if (userIds.isEmpty()) {
			return result;
		}
		this.jdbc
			.sql("""
				select user_id, role_id from role_assignment where tenant_id = :tenant and user_id in (:users)
				  and scope_node_id = tenant_id and suspended_at is null
				  and (valid_from is null or valid_from <= :now) and (valid_until is null or valid_until > :now)
				""")
			.param("now", now())
			.param("tenant", tenant())
			.param("users", userIds.stream().map(UuidBytes::toBytes).toList())
			.query((rs, row) -> {
				result.computeIfAbsent(uuid(rs, "user_id"), (key) -> new LinkedHashSet<>()).add(uuid(rs, "role_id"));
				return null;
			})
			.list();
		return result;
	}

	@Override
	public List<UUID> holdersOf(UUID roleId) {
		return this.jdbc
			.sql("select distinct user_id from role_assignment where tenant_id = :tenant and role_id = :role")
			.param("tenant", tenant())
			.param("role", UuidBytes.toBytes(roleId))
			.query((rs, row) -> uuid(rs, "user_id"))
			.list();
	}

	@Override
	public void assign(UUID userId, UUID roleId, UUID assignedBy) {
		this.jdbc.sql("""
				insert ignore into role_assignment (tenant_id, user_id, role_id, assigned_at, assigned_by)
				values (:tenant, :user, :role, :at, :by)
				""")
			.param("tenant", tenant())
			.param("user", UuidBytes.toBytes(userId))
			.param("role", UuidBytes.toBytes(roleId))
			.param("at", now())
			.param("by", UuidBytes.toBytes(assignedBy))
			.update();
	}

	@Override
	public void unassign(UUID userId, UUID roleId) {
		this.jdbc
			.sql("""
				delete from role_assignment
				where tenant_id = :tenant and user_id = :user and role_id = :role and scope_node_id = tenant_id
				""")
			.param("tenant", tenant())
			.param("user", UuidBytes.toBytes(userId))
			.param("role", UuidBytes.toBytes(roleId))
			.update();
	}

	@Override
	public void unassignAll(UUID userId) {
		this.jdbc.sql("delete from role_assignment where tenant_id = :tenant and user_id = :user")
			.param("tenant", tenant())
			.param("user", UuidBytes.toBytes(userId))
			.update();
	}

	// ---------------------------------------------------------------------------------------------------------------

	private List<Role> toRoles(List<RoleEntity> entities) {
		if (entities.isEmpty()) {
			return List.of();
		}
		List<byte[]> ids = entities.stream().map((entity) -> UuidBytes.toBytes(entity.getId())).toList();
		Map<UUID, Set<Grant>> grants = new HashMap<>();
		this.jdbc
			.sql("select role_id, action, reach, effect from role_grant where tenant_id = :tenant and role_id in (:ids)")
			.param("tenant", tenant())
			.param("ids", ids)
			.query((rs, row) -> {
				grants.computeIfAbsent(uuid(rs, "role_id"), (key) -> new TreeSet<>(GRANT_ORDER)).add(grant(rs));
				return null;
			})
			.list();
		Map<UUID, Integer> holders = new HashMap<>();
		this.jdbc.sql("""
				select role_id, count(distinct user_id) as holders from role_assignment
				where tenant_id = :tenant and role_id in (:ids) group by role_id
				""")
			.param("tenant", tenant())
			.param("ids", ids)
			.query((rs, row) -> {
				holders.put(uuid(rs, "role_id"), rs.getInt("holders"));
				return null;
			})
			.list();
		List<Role> roles = new ArrayList<>();
		for (RoleEntity entity : entities) {
			roles.add(toRole(entity, grants.getOrDefault(entity.getId(), Set.of()),
					holders.getOrDefault(entity.getId(), 0)));
		}
		return roles;
	}

	private static Role toRole(RoleEntity entity, Set<Grant> grants, int assignedUsers) {
		Set<Grant> ordered = new TreeSet<>(GRANT_ORDER);
		ordered.addAll(grants);
		return new Role(entity.getId(), entity.getVersion(), entity.getName(), entity.getDescription(),
				entity.getBuiltIn(), java.util.Collections.unmodifiableSet(ordered), assignedUsers, entity.getCreatedAt(),
				entity.getUpdatedAt());
	}

	/** Grants in a stable order: by action, then reach, then effect, so responses and audit entries do not jump about. */
	static final Comparator<Grant> GRANT_ORDER = Comparator.comparing(Grant::action)
		.thenComparing((grant) -> grant.reach().code())
		.thenComparing(Grant::effect);

	private static Grant grant(ResultSet rs) throws SQLException {
		return new Grant(rs.getString("action"), Reach.parse(rs.getString("reach")),
				Grant.Effect.valueOf(rs.getString("effect")));
	}

	private void insertGrants(UUID roleId, Set<Grant> grants) {
		for (Grant grant : grants) {
			this.jdbc.sql("""
					insert ignore into role_grant (tenant_id, role_id, action, reach, effect)
					values (:tenant, :role, :action, :reach, :effect)
					""")
				.param("tenant", tenant())
				.param("role", UuidBytes.toBytes(roleId))
				.param("action", grant.action())
				.param("reach", grant.reach().code())
				.param("effect", grant.effect().name())
				.update();
		}
	}

	private void replaceGrants(UUID roleId, Set<Grant> grants) {
		Set<Grant> current = new LinkedHashSet<>(this.jdbc
			.sql("select action, reach, effect from role_grant where tenant_id = :tenant and role_id = :role")
			.param("tenant", tenant())
			.param("role", UuidBytes.toBytes(roleId))
			.query((rs, row) -> grant(rs))
			.list());
		for (Grant grant : current) {
			if (!grants.contains(grant)) {
				this.jdbc.sql("""
						delete from role_grant
						where tenant_id = :tenant and role_id = :role and action = :action and reach = :reach and effect = :effect
						""")
					.param("tenant", tenant())
					.param("role", UuidBytes.toBytes(roleId))
					.param("action", grant.action())
					.param("reach", grant.reach().code())
					.param("effect", grant.effect().name())
					.update();
			}
		}
		Set<Grant> added = new LinkedHashSet<>(grants);
		added.removeAll(current);
		insertGrants(roleId, added);
	}

	private LocalDateTime now() {
		return LocalDateTime.ofInstant(this.clock.instant(), ZoneOffset.UTC);
	}

	private static byte[] tenant() {
		return UuidBytes.toBytes(TenantContext.require());
	}

	private static UUID uuid(ResultSet rs, String column) throws SQLException {
		return UuidBytes.fromBytes(rs.getBytes(column));
	}

}
