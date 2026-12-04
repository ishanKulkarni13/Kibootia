package com.kibootia.backend.access.persistence;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import com.kibootia.backend.access.application.AccessProperties;
import com.kibootia.backend.access.application.Role;
import com.kibootia.backend.access.domain.HeldGrant;
import com.kibootia.backend.access.domain.PermissionRegistry;
import com.kibootia.backend.access.domain.PermissionSource;
import com.kibootia.backend.access.domain.ScopeLink;
import com.kibootia.backend.platform.authorization.Grant;
import com.kibootia.backend.platform.authorization.Principal;
import com.kibootia.backend.platform.authorization.Reach;
import com.kibootia.backend.platform.persistence.UuidBytes;

/**
 * A user's grants from the roles stored in the database (ADR 0025, ADR 0044, ADR 0054). Each call is one indexed query
 * on the user's assignments, so a role change, a removal or a disabled account applies on the very next request, on any
 * number of application instances, with no cache to invalidate.
 *
 * <p>The administrator role holds explicit grants like any other role, kept complete at startup ({@code BuiltInRoles}).
 * One thing is special about holding it: a deny of an action an administrator keeps (ADR 0071) is left out, so that no
 * deny can lock the administrators out of repairing roles and accounts. A stored grant that no longer fits the declarations (an action a removed module
 * declared, a reach its type no longer has) is left out, so removing a module cannot leave a role pointing at something
 * that does not exist.
 *
 * <p>An assignment counts only while it is valid by the application's clock and not suspended, so nothing has to run for
 * it to end. With scope nodes switched off, allows held at a node are left out; denies held at a node stay, so that the
 * switch can only narrow.
 */
@Component
class StoredPermissionSource implements PermissionSource {

	private static final Logger log = LoggerFactory.getLogger(StoredPermissionSource.class);

	private final JdbcClient jdbc;

	private final PermissionRegistry registry;

	private final AccessProperties properties;

	private final Clock clock;

	StoredPermissionSource(JdbcClient jdbc, PermissionRegistry registry, AccessProperties properties, Clock clock) {
		this.jdbc = jdbc;
		this.registry = registry;
		this.properties = properties;
		this.clock = clock;
	}

	@Override
	public Set<HeldGrant> grantsOf(Principal.User user) {
		Set<HeldGrant> grants = new LinkedHashSet<>();
		AtomicBoolean administrator = new AtomicBoolean();
		this.jdbc.sql("""
				select rg.action as action, rg.reach as reach, rg.effect as effect, r.built_in as built_in,
				       ra.scope_node_id as node, n.type as node_type
				from role_assignment ra
				join role r on r.id = ra.role_id and r.tenant_id = ra.tenant_id and r.deleted_at is null
				join role_grant rg on rg.role_id = r.id and rg.tenant_id = r.tenant_id
				left join scope_node n
				  on n.id = ra.scope_node_id and n.tenant_id = ra.tenant_id and n.deleted_at is null
				where ra.tenant_id = :tenant and ra.user_id = :user
				  and ra.suspended_at is null
				  and (ra.valid_from is null or ra.valid_from <= :now)
				  and (ra.valid_until is null or ra.valid_until > :now)
				  and (ra.scope_node_id = ra.tenant_id or n.id is not null)
				""")
			.param("tenant", UuidBytes.toBytes(user.tenantId()))
			.param("user", UuidBytes.toBytes(user.id()))
			.param("now", LocalDateTime.ofInstant(this.clock.instant(), ZoneOffset.UTC))
			.query((rs, row) -> {
				UUID node = UuidBytes.fromBytes(rs.getBytes("node"));
				boolean everywhere = node.equals(user.tenantId());
				if (everywhere && Role.BuiltIn.ADMIN.name().equals(rs.getString("built_in"))) {
					administrator.set(true);
				}
				try {
					Grant grant = new Grant(rs.getString("action"), Reach.parse(rs.getString("reach")),
							Grant.Effect.valueOf(rs.getString("effect")));
					if (this.registry.isValid(grant)
							&& (everywhere || this.properties.scopesEnabled() || !grant.allows())) {
						grants.add(everywhere ? HeldGrant.forTheOrganization(grant)
								: new HeldGrant(grant, node, rs.getString("node_type")));
					}
				}
				catch (IllegalArgumentException ex) {
					log.warn("Ignoring a stored grant that cannot be read: {}", ex.getMessage());
				}
				return null;
			})
			.list();
		if (administrator.get()) {
			grants.removeIf((held) -> !held.grant().allows() && this.registry.isKeptByAdministrators(held.grant().action()));
		}
		return grants;
	}

	@Override
	public List<ScopeLink> ancestorsOf(UUID tenantId, Set<UUID> nodes) {
		if (nodes.isEmpty()) {
			return List.of();
		}
		return this.jdbc.sql("""
				select ancestor, descendant, depth, sealed from scope_node_ancestor
				where tenant_id = :tenant and descendant in (:nodes)
				""")
			.param("tenant", UuidBytes.toBytes(tenantId))
			.param("nodes", nodes.stream().map(UuidBytes::toBytes).toList())
			.query((rs, row) -> new ScopeLink(UuidBytes.fromBytes(rs.getBytes("ancestor")),
					UuidBytes.fromBytes(rs.getBytes("descendant")), rs.getInt("depth"), rs.getBoolean("sealed")))
			.list();
	}

	@Override
	public boolean isLive(UUID tenantId, UUID node) {
		return !this.jdbc.sql("select 1 from scope_node where tenant_id = :tenant and id = :node and deleted_at is null")
			.param("tenant", UuidBytes.toBytes(tenantId))
			.param("node", UuidBytes.toBytes(node))
			.query(Integer.class)
			.list()
			.isEmpty();
	}

	@Override
	public boolean hasSealedNodes(UUID tenantId) {
		return !this.jdbc.sql("select 1 from scope_node where tenant_id = :tenant and inherits_from_above = false limit 1")
			.param("tenant", UuidBytes.toBytes(tenantId))
			.query(Integer.class)
			.list()
			.isEmpty();
	}

}
