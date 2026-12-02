package com.kibootia.backend.policy;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.images.builder.Transferable;
import org.testcontainers.utility.MountableFile;
import org.yaml.snakeyaml.Yaml;

import com.kibootia.backend.Await;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The shipped policy files say that OPA picks up a change while it runs. This starts OPA with the very command
 * {@code compose.yaml} gives it, changes the data file under it and asks again, so the command and the promise cannot
 * drift apart.
 *
 * <p>The files are copied into the container and changed there. A bind mount of a Windows or macOS folder does not pass
 * file notifications into the container, which the recipe says; on a Linux host it does.
 */
class OpaReloadIT {

	private static final Path ROOT = Path.of("").toAbsolutePath().resolve("..").normalize();

	@SuppressWarnings("unchecked")
	private static List<String> composeCommand() throws IOException {
		try (InputStream compose = Files.newInputStream(ROOT.resolve("compose.yaml"))) {
			Map<String, Object> file = new Yaml().load(compose);
			Map<String, Object> services = (Map<String, Object>) file.get("services");
			return (List<String>) ((Map<String, Object>) services.get("opa")).get("command");
		}
	}

	private static String deny(GenericContainer<?> opa) {
		HttpRequest request = HttpRequest
			.newBuilder(URI.create("http://" + opa.getHost() + ":" + opa.getMappedPort(8181)
					+ "/v1/data/kibootia/guardrails/deny"))
			.timeout(Duration.ofSeconds(3))
			.header("Content-Type", "application/json")
			.POST(HttpRequest.BodyPublishers
				.ofString("{\"input\":{\"action\":\"identity.users.erase\",\"principal\":{\"id\":\"someone\"}}}"))
			.build();
		try (HttpClient client = HttpClient.newHttpClient()) {
			return client.send(request, HttpResponse.BodyHandlers.ofString()).body();
		}
		catch (IOException ex) {
			throw new IllegalStateException(ex);
		}
		catch (InterruptedException ex) {
			Thread.currentThread().interrupt();
			throw new IllegalStateException(ex);
		}
	}

	@Test
	@DisplayName("OPA as compose.yaml starts it applies a change of the data file without a restart")
	void aChangedDataFileApplies() throws IOException {
		try (GenericContainer<?> opa = new GenericContainer<>("openpolicyagent/opa:1.22.2")) {
			opa.withCopyFileToContainer(MountableFile.forHostPath(ROOT.resolve("infra/opa/guardrails.rego")),
					"/policies/guardrails.rego")
				.withCopyFileToContainer(MountableFile.forHostPath(ROOT.resolve("infra/opa/data.json")),
						"/policies/data.json")
				.withCommand(composeCommand().toArray(String[]::new))
				.withExposedPorts(8181)
				.waitingFor(Wait.forHttp("/health").forPort(8181));
			opa.start();
			assertThat(deny(opa)).doesNotContain("is frozen");

			opa.copyFileToContainer(Transferable.of(
					"{\"guardrails_config\":{\"frozen_actions\":[\"identity.users.erase\"],\"blocked_principals\":[]}}"
						.getBytes(StandardCharsets.UTF_8)),
					"/policies/data.json");

			Await.until("OPA to reload the changed data", () -> deny(opa).contains("identity.users.erase is frozen"));
		}
	}

}
