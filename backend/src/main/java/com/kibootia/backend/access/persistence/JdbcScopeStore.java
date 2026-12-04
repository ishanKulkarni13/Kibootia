package com.kibootia.backend.access.persistence;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import com.kibootia.backend.access.application.ScopeNode;
import com.kibootia.backend.access.application.ScopeStore;
import com.kibootia.backend.platform.persistence.UuidBytes;
import com.kibootia.backend.platform.persistence.UuidV7;
import com.kibootia.backend.platform.tenancy.TenantContext;

/**
 * The tree of scope nodes in MySQL, with the ancestor relation kept beside it (ADR 0073). The root node of a tenant has
 * the tenant's ID.
 */
@Repository
class JdbcScopeStore implements ScopeStore {

	private static final String COLUMNS = "id, type, parent_id, name, inherits_from_above, version";

	private final JdbcClient jdbc;

	private final JdbcTemplate batches;

	private final Clock clock;

	JdbcScopeStore(JdbcClient jdbc, JdbcTemplate batches, Clock clock) {
		this.jdbc = jdbc;
		this.batches = batches;
		this.clock = clock;
	}

	@Override
	public void ensureRoot() {
		UUID tenant = TenantContext.require();
		this.jdbc.sql("""
				insert ignore into scope_node (id, tenant_id, version, created_at, created_by, updated_at, updated_by,
				    type, name)
				values (:tenant, :tenant, 0, :now, :nobody, :now, :nobody, 'root', 'Organization')
				""")
			.param("tenant", bytes(tenant))
			.param("now", now())
			.param("nobody", new byte[16])
			.update();
		this.jdbc.sql("""
				insert ignore into scope_node_ancestor (tenant_id, descendant, ancestor, depth, sealed)
				values (:tenant, :tenant, :tenant, 0, false)
				""")
			.param("tenant", bytes(tenant))
			.update();
	}

	@Override
	public void lockTree() {
		this.jdbc.sql("select id from scope_node where tenant_id = :tenant and id = :tenant for update")
			.param("tenant", tenant())
			.query((rs, row) -> uuid(rs, "id"))
			.list();
	}

	@Override
	public Optional<ScopeNode> find(UUID id) {
		return this.jdbc
			.sql("select " + COLUMNS + " from scope_node where tenant_id = :tenant and id = :id and deleted_at is null")
			.param("tenant", tenant())
			.param("id", bytes(id))
			.query((rs, row) -> node(rs))
			.optional();
	}

	@Override
	public List<ScopeNode> childrenOf(UUID parentId) {
		return this.jdbc
			.sql("select " + COLUMNS + " from scope_node where tenant_id = :tenant and parent_id = :parent "
					+ "and deleted_at is null order by name, id")
			.param("tenant", tenant())
			.param("parent", bytes(parentId))
			.query((rs, row) -> node(rs))
			.list();
	}

	@Override
	public int depthOf(UUID id) {
		return this.jdbc
			.sql("select coalesce(max(depth), 0) from scope_node_ancestor where tenant_id = :tenant and descendant = :id")
			.param("tenant", tenant())
			.param("id", bytes(id))
			.query(Integer.class)
			.single();
	}

	@Override
	public int heightOf(UUID id) {
		return this.jdbc
			.sql("select coalesce(max(depth), 0) from scope_node_ancestor where tenant_id = :tenant and ancestor = :id")
			.param("tenant", tenant())
			.param("id", bytes(id))
			.query(Integer.class)
			.single();
	}

	@Override
	public boolean isWithin(UUID node, UUID ancestor) {
		return !this.jdbc.sql("""
				select 1 from scope_node_ancestor
				where tenant_id = :tenant and descendant = :node and ancestor = :ancestor
				""")
			.param("tenant", tenant())
			.param("node", bytes(node))
			.param("ancestor", bytes(ancestor))
			.query(Integer.class)
			.list()
			.isEmpty();
	}

	@Override
	public ScopeNode insert(String type, UUID parentId, String name, boolean inheritsFromAbove, UUID actor) {
		UUID id = UuidV7.next(this.clock);
		this.jdbc.sql("""
				insert into scope_node (id, tenant_id, version, created_at, created_by, updated_at, updated_by,
				    type, parent_id, name, inherits_from_above)
				values (:id, :tenant, 0, :now, :actor, :now, :actor, :type, :parent, :name, :inherits)
				""")
			.param("id", bytes(id))
			.param("tenant", tenant())
			.param("now", now())
			.param("actor", bytes(actor))
			.param("type", type)
			.param("parent", bytes(parentId))
			.param("name", name)
			.param("inherits", inheritsFromAbove)
			.update();
		rebuildBelow(id);
		return new ScopeNode(id, type, parentId, name, inheritsFromAbove, 0);
	}

	@Override
	public ScopeNode update(UUID id, long expectedVersion, String name, UUID parentId, boolean inheritsFromAbove,
			UUID actor) {
		int changed = this.jdbc.sql("""
				update scope_node set name = :name, parent_id = :parent, inherits_from_above = :inherits,
				    version = version + 1, updated_at = :now, updated_by = :actor
				where tenant_id = :tenant and id = :id and version = :version and deleted_at is null
				""")
			.param("name", name)
			.param("parent", bytes(parentId))
			.param("inherits", inheritsFromAbove)
			.param("now", now())
			.param("actor", bytes(actor))
			.param("tenant", tenant())
			.param("id", bytes(id))
			.param("version", expectedVersion)
			.update();
		if (changed == 0) {
			throw new OptimisticLockingFailureException("The scope node " + id + " was changed meanwhile");
		}
		rebuildBelow(id);
		return find(id).orElseThrow();
	}

	@Override
	public void softDelete(UUID id, UUID actor) {
		this.jdbc.sql("""
				update scope_node set deleted_at = :now, updated_at = :now, updated_by = :actor, version = version + 1
				where tenant_id = :tenant and id = :id and deleted_at is null
				""")
			.param("now", now())
			.param("actor", bytes(actor))
			.param("tenant", tenant())
			.param("id", bytes(id))
			.update();
	}

	/** One node as the tree stores it. */
	private record Stored(UUID parent, boolean inheritsFromAbove) {
	}

	/**
	 * Writes the ancestor rows of a node and of everything below it again, from the parent links. A change of shape or
	 * of one node's "inherits from above" can only change the rows of that subtree.
	 */
	private void rebuildBelow(UUID top) {
		UUID tenant = TenantContext.require();
		Map<UUID, Stored> nodes = new HashMap<>();
		Map<UUID, List<UUID>> children = new HashMap<>();
		this.jdbc.sql("select id, parent_id, inherits_from_above from scope_node where tenant_id = :tenant")
			.param("tenant", bytes(tenant))
			.query((rs, row) -> {
				UUID id = uuid(rs, "id");
				UUID parent = (rs.getBytes("parent_id") == null) ? null : uuid(rs, "parent_id");
				nodes.put(id, new Stored(parent, rs.getBoolean("inherits_from_above")));
				if (parent != null) {
					children.computeIfAbsent(parent, (key) -> new ArrayList<>()).add(id);
				}
				return null;
			})
			.list();
		List<UUID> subtree = new ArrayList<>();
		Deque<UUID> next = new ArrayDeque<>(List.of(top));
		while (!next.isEmpty()) {
			UUID id = next.pop();
			subtree.add(id);
			next.addAll(children.getOrDefault(id, List.of()));
		}
		List<Object[]> rows = new ArrayList<>();
		for (UUID id : subtree) {
			boolean sealed = false;
			int depth = 0;
			for (UUID ancestor = id; ancestor != null; ancestor = nodes.get(ancestor).parent()) {
				rows.add(new Object[] { bytes(tenant), bytes(id), bytes(ancestor), depth++, sealed });
				sealed = sealed || !nodes.get(ancestor).inheritsFromAbove();
			}
		}
		this.batches.batchUpdate("delete from scope_node_ancestor where tenant_id = ? and descendant = ?",
				subtree.stream().map((id) -> new Object[] { bytes(tenant), bytes(id) }).toList());
		this.batches.batchUpdate(
				"insert into scope_node_ancestor (tenant_id, descendant, ancestor, depth, sealed) values (?, ?, ?, ?, ?)",
				rows);
	}

	private LocalDateTime now() {
		return LocalDateTime.ofInstant(this.clock.instant(), ZoneOffset.UTC);
	}

	private static ScopeNode node(ResultSet rs) throws SQLException {
		UUID parent = (rs.getBytes("parent_id") == null) ? null : uuid(rs, "parent_id");
		return new ScopeNode(uuid(rs, "id"), rs.getString("type"), parent, rs.getString("name"),
				rs.getBoolean("inherits_from_above"), rs.getLong("version"));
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
