package com.kibootia.backend.access.persistence;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import org.springframework.stereotype.Component;

import com.kibootia.backend.platform.authorization.AccessFilter;
import com.kibootia.backend.platform.authorization.ScopeConditions;
import com.kibootia.backend.platform.persistence.UuidBytes;

/**
 * The list conditions over scope nodes, saying about each row exactly what the decision point says about one record
 * (ADR 0073): the two are compared record by record in {@code ScopesIT}.
 */
@Component
class JdbcScopeConditions implements ScopeConditions {

	/** Names are put into the SQL text, so only plain identifiers are accepted. */
	private static final Pattern IDENTIFIER = Pattern.compile("[a-z_][a-z0-9_]*(\\.[a-z_][a-z0-9_]*)?");

	@Override
	public Condition condition(AccessFilter filter, Records records,
			Function<AccessFilter.RelatedTo, Condition> relation) {
		for (String name : List.of(records.tenantColumn(), records.idColumn(), records.linkTable())) {
			if (!IDENTIFIER.matcher(name).matches()) {
				throw new IllegalArgumentException("'" + name + "' is not a table or column name");
			}
		}
		Builder builder = new Builder(records, relation);
		String sql = builder.of(filter);
		return new Condition(sql, builder.parameters);
	}

	private static final class Builder {

		private final Records records;

		private final Function<AccessFilter.RelatedTo, Condition> relation;

		private final Map<String, Object> parameters = new LinkedHashMap<>();

		private int next;

		private Builder(Records records, Function<AccessFilter.RelatedTo, Condition> relation) {
			this.records = records;
			this.relation = relation;
		}

		String of(AccessFilter filter) {
			return switch (filter) {
				case AccessFilter.Nothing nothing -> "1 = 0";
				case AccessFilter.Everything everything -> "1 = 1";
				case AccessFilter.AnyOf(List<AccessFilter.Alternative> alternatives) -> alternatives.stream()
					.map(this::of)
					.collect(Collectors.joining(" or ", "(", ")"));
				case AccessFilter.Except(AccessFilter allowed, java.util.Set<UUID> denied) -> "(" + of(allowed)
						+ " and not " + linked("a.ancestor in (:" + bind(denied) + ")") + ")";
			};
		}

		private String of(AccessFilter.Alternative alternative) {
			return switch (alternative) {
				case AccessFilter.RelatedTo related -> related(related);
				case AccessFilter.Unscoped unscoped -> "not exists (select 1 from " + this.records.linkTable()
						+ " l where l.tenant_id = " + this.records.tenantColumn() + " and l.record_id = "
						+ this.records.idColumn() + ")";
				case AccessFilter.UnderScopes under -> under(under);
				case AccessFilter.Within(AccessFilter.UnderScopes scope, AccessFilter.RelatedTo related) -> "("
						+ under(scope) + " and " + related(related) + ")";
			};
		}

		private String under(AccessFilter.UnderScopes under) {
			List<String> ways = new ArrayList<>();
			if (!under.exact().isEmpty()) {
				ways.add("(a.ancestor in (:" + bind(under.exact()) + ") and a.depth = 0)");
			}
			if (!under.subtrees().isEmpty()) {
				ways.add("(a.ancestor in (:" + bind(under.subtrees()) + ") and (a.depth = 0 or a.sealed = false))");
			}
			return linked("(" + String.join(" or ", ways) + ")");
		}

		/** Whether one of the record's nodes has an ancestor row that meets the condition. */
		private String linked(String condition) {
			return "exists (select 1 from " + this.records.linkTable() + " l"
					+ " join scope_node_ancestor a on a.tenant_id = l.tenant_id and a.descendant = l.scope_node_id"
					+ " where l.tenant_id = " + this.records.tenantColumn() + " and l.record_id = "
					+ this.records.idColumn() + " and " + condition + ")";
		}

		private String related(AccessFilter.RelatedTo related) {
			Condition own = this.relation.apply(related);
			this.parameters.putAll(own.parameters());
			return "(" + own.sql() + ")";
		}

		private String bind(Collection<UUID> nodes) {
			String name = "scope_" + this.next++;
			this.parameters.put(name, nodes.stream().map(UuidBytes::toBytes).toList());
			return name;
		}

	}

}
