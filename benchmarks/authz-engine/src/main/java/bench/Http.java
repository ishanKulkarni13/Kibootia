package bench;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.concurrent.atomic.AtomicLong;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** JSON over HTTP, counting the requests. */
final class Http {

	static final JsonMapper JSON = JsonMapper.builder().build();

	private final HttpClient client = HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1).build();

	private final String base;

	final AtomicLong requests = new AtomicLong();

	Http(String base) {
		this.base = base;
	}

	JsonNode post(String path, Object body) throws IOException, InterruptedException {
		this.requests.incrementAndGet();
		HttpRequest request = HttpRequest.newBuilder(URI.create(this.base + path))
			.header("content-type", "application/json")
			.timeout(Duration.ofMinutes(5))
			.POST(HttpRequest.BodyPublishers.ofString(JSON.writeValueAsString(body)))
			.build();
		HttpResponse<String> response = this.client.send(request, HttpResponse.BodyHandlers.ofString());
		if (response.statusCode() >= 300) {
			String text = response.body();
			throw new IOException(path + " answered " + response.statusCode() + ": "
					+ text.substring(0, Math.min(text.length(), 500)));
		}
		return JSON.readTree(response.body());
	}

}
