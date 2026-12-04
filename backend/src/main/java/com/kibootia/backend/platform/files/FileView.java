package com.kibootia.backend.platform.files;

/** The answer to a request for a stored file that a feature serves: its bytes, or "the copy you have is current". */
public sealed interface FileView {

	String etag();

	/** The caller's copy is current; nothing is sent. */
	record NotModified(String etag) implements FileView {

	}

	/** The file's bytes. The caller streams them and closes them. */
	record Image(String etag, FileContent content) implements FileView {

	}

}
