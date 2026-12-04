package com.kibootia.backend.platform.files;

import java.util.Arrays;
import java.util.Optional;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import org.springframework.beans.factory.ObjectProvider;

import com.kibootia.backend.platform.errors.ApiException;

/**
 * What every feature that keeps a file next to its own data does the same way (assessment C-7): ask for the storage,
 * answer 404 {@code files.disabled} without it, hide a file that was replaced, and serve a file with an entity tag.
 *
 * <p>Nothing here decides who may do any of this. The feature authorizes first, then calls.
 */
public final class Attachments {

	/** The problem code of a file endpoint while the files module is switched off. */
	public static final String DISABLED = "files.disabled";

	private static final Logger log = LoggerFactory.getLogger(Attachments.class);

	private Attachments() {
	}

	/**
	 * The storage, if this installation keeps files.
	 *
	 * @throws ApiException 404 {@code files.disabled} when it does not
	 */
	public static StoredFiles storage(ObjectProvider<StoredFiles> files) {
		StoredFiles storage = files.getIfAvailable();
		if (storage == null) {
			throw ApiException.notFound(DISABLED, "Files are switched off in this installation.");
		}
		return storage;
	}

	/**
	 * Hides a file that nothing refers to any more. A failure is logged and swallowed: whatever replaced the file is
	 * already in place, a file nobody can see costs nothing, and it goes when its owner is erased.
	 *
	 * @param previous the replaced file, or null when there was none
	 */
	public static void discardQuietly(StoredFiles storage, UUID previous) {
		if (previous == null) {
			return;
		}
		try {
			storage.discard(previous);
		}
		catch (RuntimeException ex) {
			log.warn("Could not hide the replaced file {}", previous, ex);
		}
	}

	/**
	 * A rendition of a file, or what the caller already has. Empty when the file is gone.
	 *
	 * @param ifNoneMatch the {@code If-None-Match} header of the request, or null
	 */
	public static Optional<FileView> view(StoredFiles storage, UUID fileId, String rendition, String ifNoneMatch) {
		String etag = "\"" + fileId + "-" + rendition + "\"";
		if (matches(ifNoneMatch, etag)) {
			return Optional.of(new FileView.NotModified(etag));
		}
		return storage.open(fileId, rendition).map((content) -> new FileView.Image(etag, content));
	}

	/** Whether an {@code If-None-Match} header names this entity tag; weak tags and {@code *} count. */
	static boolean matches(String ifNoneMatch, String etag) {
		if (ifNoneMatch == null || ifNoneMatch.isBlank()) {
			return false;
		}
		return Arrays.stream(ifNoneMatch.split(","))
			.map(String::strip)
			.anyMatch((candidate) -> candidate.equals("*") || candidate.equals(etag) || candidate.equals("W/" + etag));
	}

}
