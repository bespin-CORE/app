package org.springframework.samples.petclinic.system;

import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import org.springframework.boot.EnvironmentPostProcessor;
import org.springframework.boot.SpringApplication;
import org.springframework.core.Ordered;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.MapPropertySource;
import org.springframework.util.StringUtils;

/**
 * Controls session storage and Redis auto-configuration based on
 * {@code vetcore.session.mode} ({@code jdbc}, {@code valkey}, {@code memory}) so interim
 * environments run safely on JDBC while production Valkey mode enforces strict isolation
 * without silent fallback.
 */
public class SessionModeEnvironmentPostProcessor implements EnvironmentPostProcessor, Ordered {

	private static final List<String> REDIS_AUTO_CONFIGS = List.of(
			"org.springframework.boot.data.redis.autoconfigure.DataRedisAutoConfiguration",
			"org.springframework.boot.data.redis.autoconfigure.DataRedisReactiveAutoConfiguration",
			"org.springframework.boot.data.redis.autoconfigure.DataRedisRepositoriesAutoConfiguration",
			"org.springframework.boot.data.redis.autoconfigure.health.DataRedisHealthContributorAutoConfiguration",
			"org.springframework.boot.data.redis.autoconfigure.health.DataRedisReactiveHealthContributorAutoConfiguration",
			"org.springframework.boot.session.data.redis.autoconfigure.SessionDataRedisAutoConfiguration");

	private static final String JDBC_SESSION_AUTO_CONFIG = "org.springframework.boot.session.jdbc.autoconfigure.JdbcSessionAutoConfiguration";

	@Override
	public int getOrder() {
		return Ordered.LOWEST_PRECEDENCE;
	}

	@Override
	public void postProcessEnvironment(ConfigurableEnvironment environment, SpringApplication application) {
		String rawMode = environment.getProperty("vetcore.session.mode", "jdbc");
		String mode = rawMode.trim().toLowerCase(Locale.ROOT);

		Set<String> excludes = new LinkedHashSet<>();
		String existingExcludes = environment.getProperty("spring.autoconfigure.exclude");
		if (StringUtils.hasText(existingExcludes)) {
			for (String item : existingExcludes.split(",")) {
				String trimmed = item.trim();
				if (StringUtils.hasText(trimmed)) {
					excludes.add(trimmed);
				}
			}
		}

		Map<String, Object> overrides = new LinkedHashMap<>();
		switch (mode) {
			case "jdbc" -> {
				excludes.addAll(REDIS_AUTO_CONFIGS);
				overrides.put("spring.cache.type", "none");
				overrides.put("management.health.redis.enabled", "false");
			}
			case "valkey" -> {
				String redisHost = environment.getProperty("spring.data.redis.host", "");
				if (!StringUtils.hasText(redisHost) || redisHost.contains("<")) {
					throw new IllegalStateException(
							"vetcore.session.mode=valkey requires a valid VALKEY_HOST (spring.data.redis.host)");
				}
				excludes.add(JDBC_SESSION_AUTO_CONFIG);
				overrides.put("spring.cache.type", "redis");
				overrides.put("spring.session.data.redis.repository-type", "indexed");
				overrides.put("spring.session.data.redis.configure-action", "none");
				overrides.put("management.health.redis.enabled", "true");
				// db excluded from readiness: under load the db check waits on an
				// exhausted Hikari pool (connection-timeout 3s), the probe times out and
				// healthy pods leave the endpoints in a cascade (k6 2nd load test,
				// 2026-12-06). dbConnectivity reads the pool state instead and only fails
				// a pod that has held zero connections for the grace period.
				overrides.put("management.endpoint.health.group.readiness.include",
						"readinessState,dbConnectivity,redis");
			}
			case "memory" -> {
				excludes.addAll(REDIS_AUTO_CONFIGS);
				excludes.add(JDBC_SESSION_AUTO_CONFIG);
				overrides.put("spring.cache.type", "none");
				overrides.put("management.health.redis.enabled", "false");
			}
			default -> throw new IllegalStateException(
					"Unsupported vetcore.session.mode '" + rawMode + "'. Allowed values: jdbc, valkey, memory");
		}

		if (!excludes.isEmpty()) {
			overrides.put("spring.autoconfigure.exclude", String.join(",", excludes));
		}

		environment.getPropertySources().addFirst(new MapPropertySource("vetcoreSessionModeOverrides", overrides));
	}

}
