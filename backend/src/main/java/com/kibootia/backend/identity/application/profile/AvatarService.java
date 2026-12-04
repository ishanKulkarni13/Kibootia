package com.kibootia.backend.identity.application.profile;

import java.io.InputStream;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;

import com.kibootia.backend.identity.IdentityPermissions;
import com.kibootia.backend.identity.application.UserProfile;
import com.kibootia.backend.identity.application.UserProfileStore;
import com.kibootia.backend.platform.authorization.Authorization;
import com.kibootia.backend.platform.errors.ApiException;
import com.kibootia.backend.platform.files.Attachments;
import com.kibootia.backend.platform.files.FileCategory;
import com.kibootia.backend.platform.files.FileCategory.Rendition;
import com.kibootia.backend.platform.files.FileView;
import com.kibootia.backend.platform.files.StoredFileRef;
import com.kibootia.backend.platform.files.StoredFiles;
import com.kibootia.backend.platform.files.UploadRateLimit;
import com.kibootia.backend.platform.ratelimit.RateLimiter;

/**
 * The avatar of a user (ADR 0029, ADR 0041). The bytes are kept by the files module through the {@link StoredFiles}
 * port, which this module asks for through an {@code ObjectProvider}: with the files module switched off the avatar
 * endpoints answer 404 {@code files.disabled} and everything else works.
 *
 * <p>Who may do what:
 *
 * <ul>
 * <li>A user changes only their own avatar, and only once their email address is verified, like any change to their own
 * account. Uploads are rate limited.</li>
 * <li>A user always sees their own avatar, verified or not. Seeing anyone else's needs {@code identity.profiles.view},
 * the same permission as seeing their profile, and never crosses tenants.</li>
 * </ul>
 *
 * <p>The methods that change data are deliberately not one transaction: the storage server is called without a database
 * transaction open, and only the switch of the profile's avatar is transactional (in the store).
 */
@Service
public class AvatarService {

	public static final String DISABLED = Attachments.DISABLED;

	public static final String NOT_FOUND = "identity.avatar_not_found";

	/** What an avatar upload may be and the sizes it is kept in. Larger images are refused with 413. */
	public static final FileCategory AVATAR = new FileCategory("avatar", 5L * 1024 * 1024,
			List.of(new Rendition(AvatarSize.SMALL.rendition(), 64), new Rendition(AvatarSize.LARGE.rendition(), 256)));

	private final UserProfileStore profiles;

	private final ObjectProvider<StoredFiles> files;

	private final Authorization authorization;

	private final RateLimiter rateLimiter;

	AvatarService(UserProfileStore profiles, ObjectProvider<StoredFiles> files, Authorization authorization,
			RateLimiter rateLimiter) {
		this.profiles = profiles;
		this.files = files;
		this.authorization = authorization;
		this.rateLimiter = rateLimiter;
	}

	/**
	 * Stores the upload as the caller's avatar, replacing the one they had. The replaced file is hidden at once and
	 * removed once its retention period has passed (ADR 0034).
	 */
	public void upload(InputStream content) {
		this.authorization.requireVerified();
		StoredFiles storage = Attachments.storage(this.files);
		this.rateLimiter.acquire(UploadRateLimit.UPLOADS);
		UUID me = this.authorization.currentUserId();
		StoredFileRef stored = storage.store(AVATAR, me, content);
		Attachments.discardQuietly(storage, this.profiles.replaceAvatar(me, stored.id()));
	}

	/** Removes the caller's avatar. Does nothing when they have none. */
	public void remove() {
		this.authorization.requireVerified();
		StoredFiles storage = Attachments.storage(this.files);
		Attachments.discardQuietly(storage, this.profiles.replaceAvatar(this.authorization.currentUserId(), null));
	}

	/**
	 * The avatar of a user, or what the caller already has. A user with no avatar, an unknown user, a deleted user and a
	 * user of another tenant all give empty, so a caller who may look learns nothing from the difference.
	 *
	 * @param ifNoneMatch the {@code If-None-Match} header of the request, or null
	 */
	public Optional<FileView> view(UUID userId, AvatarSize size, String ifNoneMatch) {
		StoredFiles storage = Attachments.storage(this.files);
		if (!userId.equals(this.authorization.currentUserId())) {
			this.authorization.require(IdentityPermissions.VIEW_PROFILES);
		}
		Optional<UUID> avatar = this.profiles.find(userId).filter((profile) -> !profile.deleted()).map(UserProfile::avatarFileId);
		if (avatar.isEmpty()) {
			return Optional.empty();
		}
		return Attachments.view(storage, avatar.get(), size.rendition(), ifNoneMatch);
	}

}
