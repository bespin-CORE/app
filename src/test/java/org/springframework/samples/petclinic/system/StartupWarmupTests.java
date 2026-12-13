package org.springframework.samples.petclinic.system;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.InetSocketAddress;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.Test;

class StartupWarmupTests {

	@Test
	void skipsWhenPortOrIterationsNonPositive() {
		StartupWarmup warmup = new StartupWarmup(0, Duration.ofSeconds(1), List.of());
		warmup.runForPort(18080);

		StartupWarmup noPort = new StartupWarmup(3, Duration.ofSeconds(1), List.of());
		noPort.runForPort(0);
	}

	@Test
	void hitsEveryWarmupPathRequestedIterationsBeforeReturning() throws Exception {
		Map<String, AtomicInteger> counts = new ConcurrentHashMap<>();
		HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
		server.createContext("/", exchange -> {
			counts.computeIfAbsent(exchange.getRequestURI().getPath(), k -> new AtomicInteger()).incrementAndGet();
			int status = "/dr-health".equals(exchange.getRequestURI().getPath()) ? 503 : 200;
			exchange.sendResponseHeaders(status, -1);
			exchange.close();
		});
		server.start();
		try {
			int port = server.getAddress().getPort();
			StartupWarmup warmup = new StartupWarmup(3, Duration.ofSeconds(1), List.of());
			warmup.runForPort(port);

			for (String path : StartupWarmup.WARMUP_PATHS) {
				assertThat(counts.get(path)).isNotNull();
				assertThat(counts.get(path).get()).isEqualTo(3);
			}
		}
		finally {
			server.stop(0);
		}
	}

	@Test
	void swallowsConnectionFailuresWithoutBreakingStartup() {
		StartupWarmup warmup = new StartupWarmup(1, Duration.ofMillis(200), List.of());
		warmup.runForPort(1);
	}

	@Test
	void failingStepDoesNotStopTheOthersOrStartup() throws Exception {
		AtomicInteger ran = new AtomicInteger();
		HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
		server.start();
		try {
			StartupWarmup warmup = new StartupWarmup(2, Duration.ofSeconds(1), List.of(() -> {
				throw new IllegalStateException("database is down");
			}, ran::incrementAndGet));
			warmup.runForPort(server.getAddress().getPort());
		}
		finally {
			server.stop(0);
		}
		assertThat(ran).hasValue(2);
	}

}
