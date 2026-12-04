package com.kibootia.backend.access.domain;

import java.util.UUID;

/**
 * One row of the ancestor relation (ADR 0073): {@code descendant} lies {@code depth} steps below {@code ancestor}
 * (0 is the node itself).
 *
 * @param sealed whether a node on the way, from the descendant up to but not including the ancestor, does not inherit
 *        from above, so that roles for every record given at the ancestor stop before reaching the descendant
 */
public record ScopeLink(UUID ancestor, UUID descendant, int depth, boolean sealed) {
}
