package com.kibootia.backend.access;

import java.util.List;

import org.springframework.stereotype.Component;

import com.kibootia.backend.platform.authorization.Permission;
import com.kibootia.backend.platform.authorization.PermissionProvider;

/**
 * The permissions of the access module (ADR 0044). None is held by the built-in {@code user} role; the administrator
 * role holds every permission.
 */
@Component
public class AccessPermissions implements PermissionProvider {

	/** See the roles, what they allow, and which roles a user holds. */
	public static final String VIEW_ROLES = "access.roles.view";

	/** Create, change and delete roles. A role can only be given permissions its editor holds. */
	public static final String MANAGE_ROLES = "access.roles.manage";

	/** Give users roles and take them away. Only an administrator can give the administrator role. */
	public static final String ASSIGN_ROLES = "access.roles.assign";

	/** Remove roles whose retention period has passed. Only the retention job does it. */
	public static final String PURGE_ROLES = "access.roles.purge";

	/** See the scope nodes of the organization and who holds a role at them. */
	public static final String VIEW_SCOPES = "access.scopes.view";

	/** Create, rename, move and delete scope nodes, and cut them off from above, below a node where it is held. */
	public static final String MANAGE_SCOPES = "access.scopes.manage";

	@Override
	public List<Permission> permissions() {
		return List.of(
				Permission.onCollection(VIEW_ROLES, "View roles, their permissions and who holds them")
					.keepForAdministrators(),
				Permission.onCollection(MANAGE_ROLES, "Create, change and delete roles").asSensitive().keepForAdministrators(),
				Permission.onCollection(ASSIGN_ROLES, "Give users roles and take them away")
					.asSensitive()
					.keepForAdministrators(),
				Permission.onCollection(PURGE_ROLES, "Permanently remove roles whose retention period has passed")
					.asSensitive()
					.forSystemOnly(),
				Permission.onCollection(VIEW_SCOPES, "View the departments and other places roles can apply to")
					.keepForAdministrators(),
				Permission.onCollection(MANAGE_SCOPES, "Create, change and delete those places")
					.asSensitive()
					.keepForAdministrators());
	}

}
