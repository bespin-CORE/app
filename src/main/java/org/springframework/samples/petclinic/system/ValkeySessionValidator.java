package org.springframework.samples.petclinic.system;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.SmartInitializingSingleton;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.data.redis.connection.RedisConnection;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

/**
 * Enforces fail-fast startup when {@code vetcore.session.mode=valkey} is enabled so the
 * application never silently falls back or accepts ready traffic if Valkey is
 * misconfigured or unreachable.
 */
@Component
@ConditionalOnProperty(name = "vetcore.session.mode", havingValue = "valkey")
public class ValkeySessionValidator implements SmartInitializingSingleton {

	private final String redisHost;

	private final ObjectProvider<RedisConnectionFactory> connectionFactoryProvider;

	public ValkeySessionValidator(@Value("${spring.data.redis.host:}") String redisHost,
			ObjectProvider<RedisConnectionFactory> connectionFactoryProvider) {
		this.redisHost = redisHost;
		this.connectionFactoryProvider = connectionFactoryProvider;
	}

	@Override
	public void afterSingletonsInstantiated() {
		if (!StringUtils.hasText(this.redisHost) || this.redisHost.contains("<")) {
			throw new IllegalStateException(
					"vetcore.session.mode=valkey requires a valid VALKEY_HOST (spring.data.redis.host)");
		}
		RedisConnectionFactory factory = this.connectionFactoryProvider.getIfAvailable();
		if (factory == null) {
			throw new IllegalStateException(
					"vetcore.session.mode=valkey requires a RedisConnectionFactory bean, but none was configured");
		}
		try (RedisConnection connection = factory.getConnection()) {
			String pong = connection.ping();
			if (!StringUtils.hasText(pong)) {
				throw new IllegalStateException("Valkey PING returned an empty response");
			}
		}
		catch (Exception ex) {
			throw new IllegalStateException(
					"Failed to connect to Valkey at '" + this.redisHost + "' while vetcore.session.mode=valkey", ex);
		}
	}

}
