package com.kibootia.backend.access.application;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import com.kibootia.backend.access.AccessPermissions;
import com.kibootia.backend.access.AccessRateLimits;
import com.kibootia.backend.access.RoleAssignments;
import com.kibootia.backend.access.RoleSummary;
import com.kibootia.backend.access.UserAccounts;
import com.kibootia.backend.access.domain.PermissionRegistry;
import com.kibootia.backend.audit.AuditEntry;
import com.kibootia.backend.audit.AuditLog;
import com.kibootia.backend.platform.authorization.Authorization;
import com.kibootia.backend.platform.authorization.Grant;
import com.kibootia.backend.platform.authorization.NoAuthorization;
import com.kibootia.backend.platform.authorization.Reach;
import com.kibootia.backend.platform.authorization.RequiresPermission;
import com.kibootia.backend.platform.errors.ApiException;
import com.kibootia.backend.platform.errors.ApiFieldError;
import com.kibootia.backend.platform.errors.ProblemCodes;
import com.kibootia.backend.platform.ratelimit.RateLimiter;

/**
 * Who holds which role (ADR 0025, ADR 0041). It serves the role screens of the administration interface and, through
 * {@link RoleAssignments}, the steps of the user lifecycle that {@code identity} drives.
 *
 * <p>The safeguards live here because this module owns the assignments: only an administrator changes an
 * administrator's roles or gives or takes the administrator role (ADR 0071), taking a role away is checked like giving
 * it, and the last administrator who can still sign in cannot be removed ({@link #ensureNotLastAdministrator}).
 */
@Service
public class RoleAssignmentService implements RoleAssignments {

	public static final String USER_NOT_FOUND = "access.user_not_found";

	public static final String LAST_ADMINISTRATOR = "access.last_administrator";

	private final RoleStore roles;

	private final BuiltInRoles builtIns;

	private final PermissionRegistry registry;

	private final UserAccounts users;

	private final Authorization authorization;

	private final Administrators administrators;

	private final AuditLog auditLog;

	private final RateLimiter rateLimiter;

	private final Holdings holdings;

	private final AssignmentStore assignments;

	RoleAssignmentService(RoleStore roles, BuiltInRoles builtIns, PermissionRegistry registry, UserAccounts users,
			Authorization authorization, Administrators administrators, AuditLog auditLog, RateLimiter rateLimiter,
			Holdings holdings, AssignmentStore assignments) {
		this.roles = roles;
		this.builtIns = builtIns;
		this.registry = registry;
		this.users = users;
		this.authorization = authorization;
		this.administrators = administrators;
		this.auditLog = auditLog;
		this.rateLimiter = rateLimiter;
		this.holdings = holdings;
		this.assignments = assignments;
	}

	// --- the administration screens -------------------------------------------------------------------------------

	/** The roles a user holds. */
	@Transactional(readOnly = true)
	@RequiresPermission(AccessPermissions.VIEW_ROLES)
	public List<RoleSummary> rolesOfUser(UUID userId) {
		requireExistingUser(userId);
		return rolesOf(userId);
	}

	/**
	 * Makes the user's roles exactly {@code roleIds}. Only an administrator may change an administrator's roles, or give
	 * or take away the administrator role; taking it from the last active administrator is refused. Any other role can be
	 * given only by someone who holds what it carries, and taken away only by such a person or by an administrator.
	 * Every added and removed role is audited.
	 *
	 * <p>READ_COMMITTED so the last-administrator count sees what a concurrent commit changed.
	 */
	@Transactional(isolation = Isolation.READ_COMMITTED)
	@RequiresPermission(AccessPermissions.ASSIGN_ROLES)
	public List<RoleSummary> replaceRolesOfUser(UUID userId, Set<UUID> roleIds) {
		this.rateLimiter.acquire(AccessRateLimits.ADMIN_ACTIONS);
		requireExistingUser(userId);
		this.administrators.lock();
		Map<UUID, Role> wanted = rolesById(roleIds);
		Set<UUID> current = this.roles.roleIdsOf(userId);
		Role admin = this.builtIns.admin();

		Set<UUID> added = new LinkedHashSet<>(wanted.keySet());
		added.removeAll(current);
		Set<UUID> removed = new LinkedHashSet<>(current);
		removed.removeAll(wanted.keySet());

		if ((!added.isEmpty() || !removed.isEmpty())
				&& (this.administrators.isAdministrator(userId) || wanted.containsKey(admin.id()))) {
			this.administrators.requireCallerIsAdministrator(
					"Only an administrator can change an administrator's roles or make someone an administrator");
		}
		lockRolesToGive(added);
		Map<UUID, Role> removedRoles = rolesById(removed);
		requireHolds(added.stream().map(wanted::get).toList());
		// Taking a role away is checked like giving it: it changes what someone may do, and a role with a deny gives access
		// back. An administrator may always take a role away, so that no deny can leave nobody able to lift it.
		if (!removed.isEmpty() && !this.administrators.callerIsAdministrator()) {
			requireHolds(removedRoles.values());
		}
		if (removed.contains(admin.id())) {
			ensureNotLastAdministrator(userId);
		}
		UUID actor = this.authorization.currentUserId();
		for (UUID roleId : added) {
			// An assignment that was suspended or has ended may still be there: giving the role again starts afresh.
			this.roles.unassign(userId, roleId);
			this.roles.assign(userId, roleId, actor);
			this.auditLog.record(AuditEntry.of("access.role.assigned", "user", userId)
				.withChange("role", wanted.get(roleId).name()));
		}
		for (UUID roleId : removed) {
			this.roles.unassign(userId, roleId);
			this.auditLog.record(AuditEntry.of("access.role.unassigned", "user", userId)
				.withChange("role", removedRoles.get(roleId).name()));
		}
		return rolesOf(userId);
	}

	// --- the contract used by the user lifecycle -------------------------------------------------------------------

	@Override
	@Transactional(readOnly = true)
	@NoAuthorization("callers authorize; a user reads their own permissions and an administrator reads another's")
	public Set<String> permissionsOf(UUID userId) {
		return new TreeSet<>(effectiveGrantsOf(userId).keySet());
	}

	/**
	 * The same rule as the decision point (ADR 0054): grants of every role the user holds that fit the declarations; an
	 * action that any of them denies is not held at all; for the rest, the reaches the allows have, widest first.
	 */
	@Override
	@Transactional(readOnly = true)
	@NoAuthorization("callers authorize; a user reads their own grants and an administrator reads another's")
	public Map<String, List<Reach>> effectiveGrantsOf(UUID userId) {
		Set<String> denied = new TreeSet<>();
		Map<String, Set<Reach>> allowed = new java.util.TreeMap<>();
		List<Role> held = this.roles.findAll(this.roles.roleIdsOf(userId));
		boolean administrator = held.stream().anyMatch((role) -> role.builtIn() == Role.BuiltIn.ADMIN);
		for (Role role : held) {
			for (Grant grant : role.grants()) {
				if (!this.registry.isValid(grant)) {
					continue;
				}
				if (grant.allows()) {
					allowed.computeIfAbsent(grant.action(), (key) -> new LinkedHashSet<>()).add(grant.reach());
				}
				else if (!(administrator && this.registry.isKeptByAdministrators(grant.action()))) {
					denied.add(grant.action());
				}
			}
		}
		Map<String, List<Reach>> effective = new java.util.TreeMap<>();
		allowed.forEach((action, reaches) -> {
			if (!denied.contains(action)) {
				effective.put(action, reaches.contains(Reach.ALL) ? List.of(Reach.ALL)
						: reaches.stream().sorted(Comparator.comparing(Reach::code)).toList());
			}
		});
		return effective;
	}

	@Override
	@Transactional(readOnly = true)
	@NoAuthorization("callers authorize; the roles are shown to the user or to an administrator")
	public List<RoleSummary> rolesOf(UUID userId) {
		return summaries(this.roles.findAll(this.roles.roleIdsOf(userId)));
	}

	@Override
	@Transactional(readOnly = true)
	@NoAuthorization("callers authorize; used to fill a list an administrator may see")
	public Map<UUID, List<RoleSummary>> rolesOf(Collection<UUID> userIds) {
		Map<UUID, Set<UUID>> ids = this.roles.roleIdsOfAll(userIds);
		Set<UUID> every = new LinkedHashSet<>();
		ids.values().forEach(every::addAll);
		Map<UUID, Role> byId = new HashMap<>();
		this.roles.findAll(every).forEach((role) -> byId.put(role.id(), role));
		Map<UUID, List<RoleSummary>> result = new HashMap<>();
		ids.forEach((user, roleIds) -> result.put(user,
				summaries(roleIds.stream().map(byId::get).filter(java.util.Objects::nonNull).toList())));
		return result;
	}

	@Override
	@Transactional(propagation = Propagation.MANDATORY)
	@NoAuthorization("the request gate gives every new profile the user role before any use case runs")
	public void assignDefaultRole(UUID userId) {
		Role user = this.builtIns.user();
		if (!this.roles.roleIdsOf(userId).contains(user.id())) {
			this.roles.assign(userId, user.id(), this.authorization.currentUserId());
		}
	}

	@Override
	@Transactional(propagation = Propagation.MANDATORY)
	public void assignInitialRoles(UUID userId, Collection<UUID> roleIds) {
		if (roleIds.isEmpty()) {
			return;
		}
		this.authorization.require(AccessPermissions.ASSIGN_ROLES);
		Map<UUID, Role> wanted = rolesById(new LinkedHashSet<>(roleIds));
		Role admin = this.builtIns.admin();
		if (wanted.containsKey(admin.id())) {
			this.administrators.requireCallerIsAdministrator("Only an administrator can give the administrator role");
		}
		lockRolesToGive(wanted.keySet());
		requireHolds(wanted.values());
		Set<UUID> current = this.roles.roleIdsOf(userId);
		UUID actor = this.authorization.currentUserId();
		for (Role role : wanted.values()) {
			if (!current.contains(role.id())) {
				this.roles.assign(userId, role.id(), actor);
				this.auditLog.record(AuditEntry.of("access.role.assigned", "user", userId).withChange("role", role.name()));
			}
		}
	}

	@Override
	@Transactional(propagation = Propagation.MANDATORY)
	@NoAuthorization("bootstrap: identity has checked the setting, the verified email address and that nobody is admin")
	public boolean grantFirstAdministrator(UUID userId) {
		Role admin = this.builtIns.admin();
		this.roles.lock(admin.id());
		if (!this.assignments.standingOrganizationHolders(admin.id()).isEmpty()) {
			return false;
		}
		this.roles.unassign(userId, admin.id());
		this.roles.assign(userId, admin.id(), userId);
		return true;
	}

	@Override
	@Transactional(propagation = Propagation.MANDATORY)
	@NoAuthorization("a safeguard the calling use case has already authorized")
	public void ensureNotLastAdministrator(UUID userId) {
		Role admin = this.builtIns.admin();
		this.roles.lock(admin.id());
		// Only an administrator of the whole organization without an end date is sure to be there tomorrow.
		List<UUID> holders = this.assignments.standingOrganizationHolders(admin.id());
		if (!holders.contains(userId)) {
			return;
		}
		List<UUID> others = holders.stream().filter((holder) -> !holder.equals(userId)).toList();
		if (!this.users.anyCanSignIn(others)) {
			throw ApiException.conflict(LAST_ADMINISTRATOR,
					"This is the last administrator who can sign in. Make someone else an administrator first.");
		}
	}

	@Override
	@Transactional(propagation = Propagation.MANDATORY)
	@NoAuthorization("a safeguard the calling use case has already authorized")
	public void requireAdministratorToActOn(UUID userId) {
		this.administrators.lock();
		if (this.administrators.isAdministrator(userId)) {
			this.administrators.requireCallerIsAdministrator("Only an administrator can do this to an administrator");
		}
	}

	@Override
	@Transactional(propagation = Propagation.MANDATORY)
	@NoAuthorization("part of erasing a user, which identity has authorized")
	public void removeAll(UUID userId) {
		this.roles.unassignAll(userId);
	}

	// ---------------------------------------------------------------------------------------------------------------

	private void requireExistingUser(UUID userId) {
		if (!this.users.exists(userId)) {
			throw ApiException.notFound(USER_NOT_FOUND, "There is no user with that ID.");
		}
	}

	/**
	 * A caller can give or take away a role only if they hold every grant it carries, allow or deny, at least as far as
	 * it reaches: the same rule that limits what a role editor can put into a role ({@code RoleService}). Without it,
	 * {@code access.roles.assign} alone would let someone acquire any role, or shake off a restriction. The
	 * administrator role is left to the rule that only an administrator touches it.
	 */
	private void requireHolds(Collection<Role> changed) {
		for (Role role : changed) {
			if (role.builtIn() == Role.BuiltIn.ADMIN) {
				continue;
			}
			Grantable.requireHeld(this.authorization, this.holdings,
					role.grants().stream().filter(this.registry::isValid).toList());
		}
	}

	/**
	 * Locks each role that is about to be given, so that it cannot be deleted before the assignment is committed (and
	 * a delete under way is seen). In the order of the IDs, so two callers cannot wait for each other.
	 */
	private void lockRolesToGive(Collection<UUID> roleIds) {
		for (UUID roleId : new TreeSet<>(roleIds)) {
			if (!this.roles.lock(roleId)) {
				throw ApiException.invalid(ProblemCodes.VALIDATION_FAILED, "The request contains invalid fields.",
						List.of(new ApiFieldError("roleIds", "unknown_role", "There is no role " + roleId)));
			}
		}
	}

	private Map<UUID, Role> rolesById(Set<UUID> ids) {
		Map<UUID, Role> found = new HashMap<>();
		this.roles.findAll(ids).forEach((role) -> found.put(role.id(), role));
		List<ApiFieldError> errors = new ArrayList<>();
		for (UUID id : ids) {
			if (!found.containsKey(id)) {
				errors.add(new ApiFieldError("roleIds", "unknown_role", "There is no role " + id));
			}
		}
		if (!errors.isEmpty()) {
			throw ApiException.invalid(ProblemCodes.VALIDATION_FAILED, "The request contains invalid fields.", errors);
		}
		return found;
	}

	/** Built-in roles first, then by name. */
	private static List<RoleSummary> summaries(List<Role> roles) {
		return roles.stream()
			.sorted(Comparator.comparing((Role role) -> !role.isBuiltIn()).thenComparing(Role::name))
			.map((role) -> new RoleSummary(role.id(), role.name(), role.isBuiltIn()))
			.toList();
	}

}
