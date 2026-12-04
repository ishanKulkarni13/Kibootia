package com.kibootia.backend.access.domain;

import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.Set;

import com.kibootia.backend.platform.authorization.Grant;

/** Grants as a source returns them when they are held for the whole organization. */
public final class HeldGrants {

	private HeldGrants() {
	}

	public static Set<HeldGrant> everywhere(Collection<Grant> grants) {
		Set<HeldGrant> held = new LinkedHashSet<>();
		grants.forEach((grant) -> held.add(HeldGrant.forTheOrganization(grant)));
		return held;
	}

}
