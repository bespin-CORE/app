package org.springframework.samples.petclinic.system;

import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import org.apache.commons.logging.Log;
import org.apache.commons.logging.LogFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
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
 * loopback HTTP requests before {@code ApplicationReadyEvent} switches
 * {@code ReadinessState} to {@code ACCEPTING_TRAFFIC}.
 * <p>
 * Without warmup, newly scaled WAS pods receive full production traffic while the JVM is
 * still cold, causing 1.6-1.8 CPU core spikes and feedback-loop over-scaling in KEDA
 * (observed in k6 2nd and 5th load tests).
 * <p>
 * Signing in is warmed with an account that cannot exist: Spring Security still hashes
 * the password for an unknown user, so the security filters, the user lookup and BCrypt
 * all run without touching real accounts. With pages only, the first 100 simultaneous
 * logins after a restart took up to 4.0 s (k6 seat test, 2026-12-12).
 */
@Component
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
@ConditionalOnProperty(name = "vetcore.warmup.enabled", havingValue = "true", matchIfMissing = true)
class StartupWarmup implements ApplicationRunner {

	private static final Log log = LogFactory.getLog(StartupWarmup.class);

	static final List<String> WARMUP_PATHS = List.of("/", "/hospitals", "/schedules", "/vets.html", "/vets",
			"/dr-health");

	static final String LOGIN_PATH = "/login";

	// The .invalid domain is reserved (RFC 2606), so nobody can sign up with it.
	private static final String NO_USER = "warmup@petclinic.invalid";

	private static final Pattern CSRF_INPUT = Pattern.compile("<input[^>]*name=\"_csrf\"[^>]*>");

	private static final Pattern VALUE = Pattern.compile("value=\"([^\"]*)\"");

	private final int iterations;

	private final Duration requestTimeout;

	private final List<WarmupStep> steps;

	private volatile int appPort;

	@Autowired
	StartupWarmup(@Value("${vetcore.warmup.iterations:15}") int iterations,
			@Value("${vetcore.warmup.request-timeout:2s}") Duration requestTimeout, ObjectProvider<WarmupStep> steps) {
		this(iterations, requestTimeout, steps.orderedStream().toList());
	}

	StartupWarmup(int iterations, Duration requestTimeout, List<WarmupStep> steps) {
		this.iterations = Math.max(0, iterations);
		this.requestTimeout = requestTimeout;
		this.steps = steps;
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
		int pages = 0;
		int logins = 0;
		int stepRuns = 0;
		LoginForm form = openLoginForm(client, port);
		List<WarmupStep> activeSteps = new ArrayList<>(this.steps);
		for (int i = 0; i < this.iterations; i++) {
			for (String path : WARMUP_PATHS) {
				if (sendGet(client, port, path)) {
					pages++;
				}
			}
			if (form != null && submitLogin(client, port, form)) {
				logins++;
			}
			for (Iterator<WarmupStep> iterator = activeSteps.iterator(); iterator.hasNext();) {
				WarmupStep step = iterator.next();
				try {
					if (runStep(step)) {
						stepRuns++;
					}
				}
				catch (TimeoutException ex) {
					// A driver may still be unwinding. Do not queue another run of this
					// step.
					iterator.remove();
					log.warn("Warmup step timed out: " + step.getClass().getSimpleName());
				}
				catch (InterruptedException ex) {
					Thread.currentThread().interrupt();
					return;
				}
			}
		}
		long elapsedMs = Duration.ofNanos(System.nanoTime() - startNs).toMillis();
		log.info("Startup warmup completed: pages " + pages + "/" + this.iterations * WARMUP_PATHS.size() + ", logins "
				+ logins + "/" + this.iterations + ", steps " + stepRuns + "/" + this.iterations * this.steps.size()
				+ " succeeded in " + elapsedMs + " ms");
	}

	private boolean sendGet(HttpClient client, int port, String path) {
		HttpResponse<Void> response = send(client, request(port, path).GET().build(),
				HttpResponse.BodyHandlers.discarding());
		return response != null && response.statusCode() < 500;
	}

	// Opened once and reused, so a pod start leaves a single anonymous session behind.
	private LoginForm openLoginForm(HttpClient client, int port) {
		HttpResponse<String> response = send(client, request(port, LOGIN_PATH).GET().build(),
				HttpResponse.BodyHandlers.ofString());
		if (response == null || response.statusCode() != 200) {
			return null;
		}
		Matcher input = CSRF_INPUT.matcher(response.body());
		Matcher value = VALUE.matcher(input.find() ? input.group() : "");
		// Read the cookie by hand: it is marked Secure, so a cookie handler would not
		// send it back over loopback HTTP.
		String cookies = response.headers()
			.allValues("set-cookie")
			.stream()
			.map(cookie -> cookie.split(";", 2)[0])
			.collect(Collectors.joining("; "));
		return (value.find() && !cookies.isEmpty()) ? new LoginForm(cookies, value.group(1)) : null;
	}

	private boolean submitLogin(HttpClient client, int port, LoginForm form) {
		String body = "username=" + encode(NO_USER) + "&password=" + UUID.randomUUID() + "&_csrf="
				+ encode(form.csrf());
		HttpResponse<Void> response = send(client,
				request(port, LOGIN_PATH).header("Content-Type", "application/x-www-form-urlencoded")
					.header("Cookie", form.cookies())
					.POST(HttpRequest.BodyPublishers.ofString(body))
					.build(),
				HttpResponse.BodyHandlers.discarding());
		// Anything but the redirect back to the form (e.g. 403 from the CSRF filter)
		// never
		// reached the password check.
		return response != null && response.statusCode() == 302;
	}

	private boolean runStep(WarmupStep step) throws InterruptedException, TimeoutException {
		FutureTask<Void> task = new FutureTask<>(step::warm, null);
		Thread worker = new Thread(task, "startup-warmup-step");
		worker.setDaemon(true);
		worker.start();
		try {
			task.get(this.requestTimeout.toNanos(), TimeUnit.NANOSECONDS);
			return true;
		}
		catch (ExecutionException ex) {
			if (ex.getCause() instanceof Error error) {
				throw error;
			}
			log.debug("Warmup step failed: " + step.getClass().getSimpleName(), ex.getCause());
			return false;
		}
		finally {
			task.cancel(true);
		}
	}

	private HttpRequest.Builder request(int port, String path) {
		return HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path)).timeout(this.requestTimeout);
	}

	private <T> HttpResponse<T> send(HttpClient client, HttpRequest request, HttpResponse.BodyHandler<T> handler) {
		try {
			return client.send(request, handler);
		}
		catch (InterruptedException ex) {
			Thread.currentThread().interrupt();
			return null;
		}
		catch (Exception ex) {
			return null;
		}
	}

	private static String encode(String value) {
		return URLEncoder.encode(value, StandardCharsets.UTF_8);
	}

	private record LoginForm(String cookies, String csrf) {
	}

}
