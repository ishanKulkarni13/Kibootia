package com.kibootia.backend.access.application;

import java.util.UUID;

/**
 * A place inside an organization where a role can apply (ADR 0073). The organization itself is the root node, whose ID
 * is the tenant's ID.
 *
 * @param type {@code root}, or a scope type a module declares
 * @param parentId null for the root only
 * @param inheritsFromAbove false when roles for every record given above this node do not reach it or anything below
 */
public record ScopeNode(UUID id, String type, UUID parentId, String name, boolean inheritsFromAbove, long version) {
}
