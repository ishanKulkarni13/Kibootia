package com.kibootia.backend.platform.authorization;

import java.util.Map;
import java.util.function.Function;

/**
 * Turns an {@link AccessFilter} into a condition a module adds to its own list query (ADR 0073), so that the database
 * filters and paging and totals stay correct. The module keeps which scope nodes each record lies in, in a table of its
 * own with the columns {@code tenant_id}, {@code record_id} and {@code scope_node_id}; how nodes relate to each other is
 * the implementation's business. The module's query still restricts the tenant itself.
 *
 * <p>The condition uses named parameters, each starting with {@code scope_}.
 */
public interface ScopeConditions {

	/**
	 * @param filter what {@code Authorization#requireFilter} answered
	 * @param records the columns and link table of the module's query
	 * @param relation the module's condition for the records to which the subject has a relation
	 */
	Condition condition(AccessFilter filter, Records records, Function<AccessFilter.RelatedTo, Condition> relation);

	/**
	 * @param tenantColumn the tenant column of the record in the query, for example {@code b.tenant_id}
	 * @param idColumn the record's ID column, for example {@code b.id}
	 * @param linkTable the module's table of record and scope node
	 */
	record Records(String tenantColumn, String idColumn, String linkTable) {
	}

	/** A piece of SQL for a {@code where} clause, with the values of its named parameters. */
	record Condition(String sql, Map<String, Object> parameters) {

		public Condition {
			parameters = Map.copyOf(parameters);
		}

	}

}
