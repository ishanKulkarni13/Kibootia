-- Test-only records that lie in scope nodes (ScopeFixtures), the way a module with departments keeps them.
CREATE TABLE test_binder (
    id        BINARY(16)   NOT NULL,
    tenant_id BINARY(16)   NOT NULL,
    owner_id  BINARY(16)   NOT NULL,
    title     VARCHAR(100) NOT NULL,
    PRIMARY KEY (id)
);

CREATE TABLE test_binder_scope (
    tenant_id     BINARY(16) NOT NULL,
    record_id     BINARY(16) NOT NULL,
    scope_node_id BINARY(16) NOT NULL,
    PRIMARY KEY (tenant_id, record_id, scope_node_id)
);
