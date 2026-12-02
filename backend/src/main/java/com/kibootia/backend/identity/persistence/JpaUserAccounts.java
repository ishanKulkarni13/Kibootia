package com.kibootia.backend.identity.persistence;

import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import com.kibootia.backend.access.UserAccounts;
import com.kibootia.backend.audit.ActorNames;
import com.kibootia.backend.identity.application.UserProfile;
import com.kibootia.backend.platform.persistence.UuidBytes;
import com.kibootia.backend.platform.tenancy.TenantContext;

/**
 * Answers the questions other modules declare about users (ADR 0057) from the profile table. It reads deleted profiles
 * too, so an administrator who deleted a user still sees their name in the audit log until the user is erased; after
 * that the row is gone and the viewer shows "deleted user".
 */
@Component
class JpaUserAccounts implements UserAccounts, ActorNames {

	private final JdbcClient jdbc;

	JpaUserAccounts(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	@Override
	public boolean exists(UUID userId) {
		return find(List.of(userId)).stream().anyMatch((profile) -> !profile.deleted());
	}

	@Override
	public boolean anyCanSignIn(Collection<UUID> userIds) {
		return find(userIds).stream()
			.anyMatch((profile) -> !profile.deleted() && profile.status() == UserProfile.Status.ACTIVE);
	}

	@Override
	public Map<UUID, String> displayNames(Collection<UUID> ids) {
		Map<UUID, String> names = new HashMap<>();
		find(ids).forEach((profile) -> names.put(profile.id(), profile.displayName()));
		return names;
	}

	private List<UserProfile> find(Collection<UUID> ids) {
		if (ids.isEmpty()) {
			return List.of();
		}
		return this.jdbc.sql("select " + UserProfileMapper.COLUMNS
				+ " from user_profile where tenant_id = :tenant and id in (:ids)")
			.param("tenant", UuidBytes.toBytes(TenantContext.require()))
			.param("ids", ids.stream().map(UuidBytes::toBytes).toList())
			.query(UserProfileMapper::fromRow)
			.list();
	}

}
