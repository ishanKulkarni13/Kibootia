package com.kibootia.backend.access.domain;

import java.util.UUID;

import com.kibootia.backend.platform.authorization.Grant;

/**
 * One grant a user holds right now, and where: for the whole organization, or at a scope node (ADR 0073). Only grants of
 * assignments that are valid at this moment are ever returned.
 *
 * @param node the scope node of the assignment, or null for the whole organization
 * @param nodeType the node's scope type, or null for the whole organization
 */
public record HeldGrant(Grant grant, UUID node, String nodeType) {

	public static HeldGrant forTheOrganization(Grant grant) {
		return new HeldGrant(grant, null, null);
	}

	public boolean isForTheOrganization() {
		return this.node == null;
	}

}
