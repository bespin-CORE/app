package org.springframework.samples.petclinic.system;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.List;

import org.apache.commons.logging.Log;
import org.apache.commons.logging.LogFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.boot.web.server.servlet.context.ServletWebServerInitializedEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

/**
 * Warms up JVM JIT compilation, Thymeleaf template parsing, and Hibernate query plans via
 * loopback HTTP GETs before {@code ApplicationReadyEvent} switches {@code ReadinessState}
 * to {@code ACCEPTING_TRAFFIC}.
 * <p>
 * Without warmup, newly scaled WAS pods receive full production traffic while the JVM is
 * still cold, causing 1.6-1.8 CPU core spikes and feedback-loop over-scaling in KEDA
 * (observed in k6 2nd and 5th load tests).
 */
@Component
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
@ConditionalOnProperty(name = "vetcore.warmup.enabled", havingValue = "true", matchIfMissing = true)
class StartupWarmup implements ApplicationRunner {

	private static final Log log = LogFactory.getLog(StartupWarmup.class);

	static final List<String> WARMUP_PATHS = List.of("/", "/hospitals", "/schedules", "/vets.html", "/vets",
			"/dr-health");

	private final int iterations;

	private final Duration requestTimeout;

	private volatile int appPort;

	StartupWarmup(@Value("${vetcore.warmup.iterations:15}") int iterations,
			@Value("${vetcore.warmup.request-timeout:2s}") Duration requestTimeout) {
		this.iterations = Math.max(0, iterations);
		this.requestTimeout = requestTimeout;
	}

	@EventListener
	void onWebServerReady(ServletWebServerInitializedEvent event) {
		if (!StringUtils.hasText(event.getApplicationContext().getServerNamespace())) {
			this.appPort = event.getWebServer().getPort();
		}
	}

	@Override
	public void run(ApplicationArguments args) {
		runForPort(this.appPort);
	}

	void runForPort(int port) {
		if (port <= 0 || this.iterations <= 0) {
			return;
		}
		long startNs = System.nanoTime();
		HttpClient client = HttpClient.newBuilder().connectTimeout(this.requestTimeout).build();
		int total = this.iterations * WARMUP_PATHS.size();
		int ok = 0;
		for (int i = 0; i < this.iterations; i++) {
			for (String path : WARMUP_PATHS) {
				if (sendGet(client, port, path)) {
					ok++;
				}
			}
		}
		long elapsedMs = Duration.ofNanos(System.nanoTime() - startNs).toMillis();
		log.info("Startup warmup completed: " + ok + "/" + total + " requests succeeded in " + elapsedMs + " ms");
	}

	private boolean sendGet(HttpClient client, int port, String path) {
		try {
			URI uri = new URI("http", null, "127.0.0.1", port, path, null, null);
			HttpRequest request = HttpRequest.newBuilder(uri).timeout(this.requestTimeout).GET().build();
			HttpResponse<Void> response = client.send(request, HttpResponse.BodyHandlers.discarding());
			return response.statusCode() < 500;
		}
		catch (InterruptedException ex) {
			Thread.currentThread().interrupt();
			return false;
		}
		catch (Exception ex) {
			return false;
		}
	}

}
