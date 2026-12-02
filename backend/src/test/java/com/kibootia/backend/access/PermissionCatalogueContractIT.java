package com.kibootia.backend.access;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.stream.Collectors;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;

import com.kibootia.backend.TestcontainersConfiguration;
import com.kibootia.backend.access.domain.PermissionRegistry;
import com.kibootia.backend.platform.authorization.Permission;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Writes the names of the declared permissions to the committed {@code backend/permissions.json}. The frontend's
 * permission constants are generated from that file, and CI fails when running the build changes it, so a permission that
 * is renamed or removed shows as a type error in the frontend instead of a screen that silently hides itself.
 */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
class PermissionCatalogueContractIT {

	/** The module root is the working directory of Maven's test runs. */
	static final Path FILE = Path.of("permissions.json");

	@Autowired
	PermissionRegistry registry;

	@Test
	@DisplayName("the permissions a role can be given are written to permissions.json")
	void writesTheCatalogue() throws Exception {
		String text = this.registry.grantable()
			.stream()
			.map(Permission::name)
			.sorted()
			.map((name) -> "  \"" + name + "\"")
			.collect(Collectors.joining(",\n", "[\n", "\n]\n"));

		Files.writeString(FILE, text, StandardCharsets.UTF_8);

		assertThat(Files.readString(FILE)).isEqualTo(text);
	}

}
