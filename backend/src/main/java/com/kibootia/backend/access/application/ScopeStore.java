package com.kibootia.backend.access.application;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Where scope nodes are kept, in the current tenant (ADR 0073). The ancestor relation is derived from the parent links
 * and the "inherits from above" flags, and every method that changes either keeps it up to date in the same
 * transaction.
 */
public interface ScopeStore {

	/** Creates the organization's root node if it is missing. */
	void ensureRoot();

	/** Locks the organization's tree until the transaction ends, so that changes to its shape take turns. */
	void lockTree();

	/** A node that exists and is not deleted. */
	Optional<ScopeNode> find(UUID id);

	/** The live nodes directly under a node, by name. */
	List<ScopeNode> childrenOf(UUID parentId);

	/** How many steps below the root the node lies; the root is 0. */
	int depthOf(UUID id);

	/** How many steps below the node its lowest descendant lies, deleted ones included; 0 for a leaf. */
	int heightOf(UUID id);

	/** Whether {@code node} is {@code ancestor} or lies below it. */
	boolean isWithin(UUID node, UUID ancestor);

	ScopeNode insert(String type, UUID parentId, String name, boolean inheritsFromAbove, UUID actor);

	/**
	 * Changes a node if it is still at {@code expectedVersion}, otherwise fails with an optimistic locking failure.
	 */
	ScopeNode update(UUID id, long expectedVersion, String name, UUID parentId, boolean inheritsFromAbove, UUID actor);

	/** Marks the node deleted. Its place in the tree stays, so records that lie in it remain governed from above. */
	void softDelete(UUID id, UUID actor);

}
