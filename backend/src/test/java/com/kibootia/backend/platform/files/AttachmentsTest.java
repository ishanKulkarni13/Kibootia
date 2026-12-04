package com.kibootia.backend.platform.files;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;

class AttachmentsTest {

	@ParameterizedTest(name = "{0}")
	@ValueSource(strings = { "\"abc-preview\"", "W/\"abc-preview\"", "*", "\"other\", \"abc-preview\"", " \"abc-preview\" " })
	@DisplayName("an If-None-Match header that names the current version, in any of its forms, matches")
	void matches(String header) {
		assertThat(Attachments.matches(header, "\"abc-preview\"")).isTrue();
	}

	@ParameterizedTest(name = "{0}")
	@ValueSource(strings = { "\"abc-full\"", "\"abc-preview-2\"", "abc-preview", "" })
	@DisplayName("a header that names another version, or none, does not match")
	void doesNotMatch(String header) {
		assertThat(Attachments.matches(header, "\"abc-preview\"")).isFalse();
	}

	@Test
	@DisplayName("no header does not match")
	void noHeader() {
		assertThat(Attachments.matches(null, "\"abc-preview\"")).isFalse();
	}

}
