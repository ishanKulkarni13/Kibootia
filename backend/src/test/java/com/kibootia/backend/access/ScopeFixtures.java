package com.kibootia.backend.access;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import com.kibootia.backend.platform.authorization.AccessFilter;
import com.kibootia.backend.platform.authorization.Authorization;
import com.kibootia.backend.platform.authorization.Permission;
import com.kibootia.backend.platform.authorization.PermissionProvider;
import com.kibootia.backend.platform.authorization.Resource;
import com.kibootia.backend.platform.authorization.ResourceRef;
import com.kibootia.backend.platform.authorization.ResourceType;
import com.kibootia.backend.platform.authorization.ScopeConditions;
import com.kibootia.backend.platform.authorization.ScopeType;
import com.kibootia.backend.platform.errors.ApiException;
import com.kibootia.backend.platform.persistence.UuidBytes;
import com.kibootia.backend.platform.tenancy.TenantContext;

/**
 * A stand-in feature whose records lie in scope nodes: binders in faculties, departments and projects. It does what a
 * module does with the public contract and nothing else, so the scope tests need no business feature.
 */
@TestConfiguration(proxyBeanMethods = false)
@Import(ScopeFixtures.BindersApi.class)
public class ScopeFixtures {

	public static final String BINDER = "binders.binder";

	public static final String VIEW = "binders.binders.view";

	public static final String EDIT = "binders.binders.edit";

	public static final String CREATE = "binders.binders.create";

	public static final String FACULTY = "binders.faculty";

	public static final String DEPARTMENT = "binders.department";

	public static final String PROJECT = "binders.project";

	@Bean
	PermissionProvider binderPermissions() {
		return new PermissionProvider() {

			@Override
			public List<Permission> permissions() {
				return List.of(Permission.onRecord(VIEW, BINDER, "View binders"),
						Permission.onRecord(EDIT, BINDER, "Change binders"),
						Permission.onCollection(CREATE, "Create binders"));
			}

			@Override
			public List<ResourceType> resourceTypes() {
				return List.of(ResourceType.of(BINDER, "A binder", ResourceRef.OWNER).inScopes());
			}

			@Override
			public List<ScopeType> scopeTypes() {
				return List.of(ScopeType.of(FACULTY, "A faculty").inheriting(),
						ScopeType.of(DEPARTMENT, "A department").under(FACULTY, DEPARTMENT).inheriting(),
						ScopeType.of(PROJECT, "A project, whose roles do not pass down").under(ScopeType.ROOT, PROJECT));
			}

		};
	}

	record NewBinder(String title, List<UUID> scopeIds) {
	}

	record Listing(long total, List<String> titles) {
	}

	record Binder(UUID id, UUID tenantId, UUID ownerId, String title, List<UUID> scopes) implements Resource {

		@Override
		public ResourceRef resourceRef() {
			return ResourceRef.of(BINDER, this.id, this.tenantId).ownedBy(this.ownerId).inScopes(this.scopes);
		}

	}

	@RestController
	@RequestMapping("/api/v1/binders")
	public static class BindersApi {

		private final Authorization authorization;

		private final ScopeConditions conditions;

		private final JdbcClient jdbc;

		BindersApi(Authorization authorization, ScopeConditions conditions, JdbcClient jdbc) {
			this.authorization = authorization;
			this.conditions = conditions;
			this.jdbc = jdbc;
		}

		@PostMapping
		@ResponseStatus(HttpStatus.CREATED)
		public String create(@RequestBody NewBinder binder) {
			if (binder.scopeIds().isEmpty()) {
				this.authorization.require(CREATE);
			}
			binder.scopeIds().forEach((scope) -> this.authorization.requireIn(CREATE, scope));
			UUID id = UUID.randomUUID();
			UUID tenant = TenantContext.require();
			this.jdbc.sql("insert into test_binder (id, tenant_id, owner_id, title) values (?, ?, ?, ?)")
				.params(bytes(id), bytes(tenant), bytes(this.authorization.currentUserId()), binder.title())
				.update();
			binder.scopeIds()
				.forEach((scope) -> this.jdbc
					.sql("insert into test_binder_scope (tenant_id, record_id, scope_node_id) values (?, ?, ?)")
					.params(bytes(tenant), bytes(id), bytes(scope))
					.update());
			return id.toString();
		}

		@GetMapping
		public Listing list(@RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "50") int size) {
			AccessFilter filter = this.authorization.requireFilter(VIEW);
			ScopeConditions.Condition condition = this.conditions.condition(filter,
					new ScopeConditions.Records("b.tenant_id", "b.id", "test_binder_scope"),
					(related) -> new ScopeConditions.Condition("b.owner_id = :subject",
							Map.of("subject", bytes(related.subject()))));
			Map<String, Object> parameters = new LinkedHashMap<>(condition.parameters());
			parameters.put("tenant", bytes(TenantContext.require()));
			String where = " from test_binder b where b.tenant_id = :tenant and " + condition.sql();
			long total = this.jdbc.sql("select count(*)" + where).params(parameters).query(Long.class).single();
			parameters.put("size", size);
			parameters.put("offset", page * size);
			List<String> titles = this.jdbc.sql("select b.title" + where + " order by b.title limit :size offset :offset")
				.params(parameters)
				.query(String.class)
				.list();
			return new Listing(total, titles);
		}

		/** What a filter's drop-down offers: the writers among the records the caller may see, through the same filter. */
		@GetMapping("/writers")
		public List<String> writers() {
			AccessFilter filter = this.authorization.requireFilter(VIEW);
			ScopeConditions.Condition condition = this.conditions.condition(filter,
					new ScopeConditions.Records("b.tenant_id", "b.id", "test_binder_scope"),
					(related) -> new ScopeConditions.Condition("b.owner_id = :subject",
							Map.of("subject", bytes(related.subject()))));
			Map<String, Object> parameters = new LinkedHashMap<>(condition.parameters());
			parameters.put("tenant", bytes(TenantContext.require()));
			return this.jdbc
				.sql("select distinct b.owner_id from test_binder b where b.tenant_id = :tenant and " + condition.sql())
				.params(parameters)
				.query((rs, row) -> UuidBytes.fromBytes(rs.getBytes(1)).toString())
				.list();
		}

		@GetMapping("/{id}")
		public String get(@PathVariable UUID id) {
			return this.authorization.requireVisible(VIEW, find(id), BindersApi::notFound).title();
		}

		@PutMapping("/{id}")
		public void edit(@PathVariable UUID id) {
			Binder binder = this.authorization.requireVisible(VIEW, find(id), BindersApi::notFound);
			this.authorization.require(EDIT, binder);
		}

		private java.util.Optional<Binder> find(UUID id) {
			List<UUID> scopes = this.jdbc
				.sql("select scope_node_id from test_binder_scope where tenant_id = ? and record_id = ?")
				.params(bytes(TenantContext.require()), bytes(id))
				.query((rs, row) -> UuidBytes.fromBytes(rs.getBytes(1)))
				.list();
			return this.jdbc.sql("select owner_id, title from test_binder where tenant_id = ? and id = ?")
				.params(bytes(TenantContext.require()), bytes(id))
				.query((rs, row) -> new Binder(id, TenantContext.require(), UuidBytes.fromBytes(rs.getBytes(1)),
						rs.getString(2), scopes))
				.optional();
		}

		private static ApiException notFound() {
			return ApiException.notFound("binders.not_found", "There is no binder with that ID.");
		}

		private static byte[] bytes(UUID id) {
			return UuidBytes.toBytes(id);
		}

	}

}
