-- Scope nodes (ADR 0073, milestone 9): places inside an organization where a role can apply, nested to any depth.
--
-- The organization itself is the root node of each tenant, and its ID is the tenant's ID, so nothing has to look it up.
CREATE TABLE scope_node (
    id                  BINARY(16)   NOT NULL,
    tenant_id           BINARY(16)   NOT NULL,
    version             BIGINT       NOT NULL,
    created_at          DATETIME(6)  NOT NULL,
    created_by          BINARY(16)   NOT NULL,
    updated_at          DATETIME(6)  NOT NULL,
    updated_by          BINARY(16)   NOT NULL,
    -- A deleted node keeps its rows: records may still lie in it and stay governed from above.
    deleted_at          DATETIME(6)  NULL,
    -- "root", or a type a module declares, such as "courses.department".
    type                VARCHAR(100) NOT NULL,
    parent_id           BINARY(16)   NULL,
    name                VARCHAR(120) NOT NULL,
    -- FALSE: roles for every record given above this node do not reach it or anything below it.
    inherits_from_above BOOLEAN      NOT NULL DEFAULT TRUE,
    PRIMARY KEY (tenant_id, id),
    INDEX scope_node_by_parent_idx (tenant_id, parent_id),
    CONSTRAINT fk_scope_node_parent FOREIGN KEY (tenant_id, parent_id) REFERENCES scope_node (tenant_id, id)
);

-- Every node with each of its ancestors, itself included (depth 0). Derived from parent_id and inherits_from_above, and
-- written in the same transaction as them; ScopeTreeIT rebuilds it and compares.
CREATE TABLE scope_node_ancestor (
    tenant_id  BINARY(16) NOT NULL,
    descendant BINARY(16) NOT NULL,
    ancestor   BINARY(16) NOT NULL,
    depth      INT        NOT NULL,
    -- TRUE: a node from the descendant up to, not including, the ancestor does not inherit from above.
    sealed     BOOLEAN    NOT NULL,
    PRIMARY KEY (tenant_id, descendant, ancestor),
    INDEX scope_node_ancestor_down_idx (tenant_id, ancestor, descendant),
    CONSTRAINT fk_scope_ancestor_descendant FOREIGN KEY (tenant_id, descendant) REFERENCES scope_node (tenant_id, id),
    CONSTRAINT fk_scope_ancestor_ancestor FOREIGN KEY (tenant_id, ancestor) REFERENCES scope_node (tenant_id, id)
);

-- The root node of every tenant that has roles. New tenants get theirs at startup (BuiltInRoles).
INSERT INTO scope_node (id, tenant_id, version, created_at, created_by, updated_at, updated_by, type, name)
SELECT t.tenant_id, t.tenant_id, 0, UTC_TIMESTAMP(6), UNHEX(REPEAT('0', 32)), UTC_TIMESTAMP(6), UNHEX(REPEAT('0', 32)),
       'root', 'Organization'
FROM (SELECT DISTINCT tenant_id FROM role) t;

INSERT INTO scope_node_ancestor (tenant_id, descendant, ancestor, depth, sealed)
SELECT tenant_id, id, id, 0, FALSE FROM scope_node;

-- An assignment says where it applies and when. Every existing one applies to the whole organization, without limit,
-- which is what it meant before. The defaults keep the statements of the previous release working.
ALTER TABLE role_assignment
    ADD COLUMN id            BINARY(16)  NULL,
    ADD COLUMN scope_node_id BINARY(16)  NULL,
    ADD COLUMN valid_from    DATETIME(6) NULL,
    ADD COLUMN valid_until   DATETIME(6) NULL,
    ADD COLUMN suspended_at  DATETIME(6) NULL;

UPDATE role_assignment SET id = UUID_TO_BIN(UUID()), scope_node_id = tenant_id;

ALTER TABLE role_assignment
    MODIFY COLUMN id BINARY(16) NOT NULL DEFAULT (UUID_TO_BIN(UUID())),
    MODIFY COLUMN scope_node_id BINARY(16) NOT NULL DEFAULT (tenant_id);

ALTER TABLE role_assignment
    DROP PRIMARY KEY,
    ADD PRIMARY KEY (id),
    ADD UNIQUE KEY uq_role_assignment (tenant_id, user_id, role_id, scope_node_id),
    ADD INDEX role_assignment_by_node_idx (tenant_id, scope_node_id),
    ADD CONSTRAINT fk_role_assignment_scope FOREIGN KEY (tenant_id, scope_node_id) REFERENCES scope_node (tenant_id, id);
