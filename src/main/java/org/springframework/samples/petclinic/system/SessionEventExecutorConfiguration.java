package org.springframework.samples.petclinic.system;

import java.util.concurrent.RejectedExecutionHandler;
import java.util.concurrent.ThreadPoolExecutor;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

/**
 * Bounds the threads that handle Spring Session keyspace events in valkey mode.
 * <p>
 * The indexed session repository (needed by {@code PasswordResetService} to delete a
 * user's sessions by principal name) subscribes to Valkey keyspace events. Every WAS pod
 * receives every session created/deleted/expired event. Without a
 * {@code springSessionRedisTaskExecutor} bean the listener container falls back to a
 * {@code SimpleAsyncTaskExecutor}, which starts a new thread per message with no upper
 * bound. In the 4th k6 test (2026-12-07) a WAS pod that started during the spike reached
 * thread {@code springSessionRedisMessageListenerContainer-4142}, its Valkey commands
 * timed out (2s) and the container was restarted.
 * <p>
 * This executor caps the threads and queue. When both are full the event is dropped and
 * counted: handling an event only publishes an application event and cleans the principal
 * index, and {@code findByPrincipalName} skips sessions that no longer exist, so a
 * dropped event leaves a stale index entry rather than a functional error.
 */
@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(name = "vetcore.session.mode", havingValue = "valkey")
public class SessionEventExecutorConfiguration {

	static final String DROPPED_METRIC = "vetcore.session.events.dropped";

	/**
	 * Injected only by name ({@code @Qualifier("springSessionRedisTaskExecutor")} in
	 * Spring Session). {@code defaultCandidate = false} keeps it out of by-type lookups
	 * so Spring Boot still creates its own {@code applicationTaskExecutor}.
	 */
	@Bean(name = "springSessionRedisTaskExecutor", defaultCandidate = false)
	ThreadPoolTaskExecutor springSessionRedisTaskExecutor(
			@Value("${vetcore.session.events.core-threads:4}") int coreThreads,
			@Value("${vetcore.session.events.max-threads:8}") int maxThreads,
			@Value("${vetcore.session.events.queue-capacity:1000}") int queueCapacity,
			ObjectProvider<MeterRegistry> meterRegistry) {
		ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
		executor.setThreadNamePrefix("session-event-");
		executor.setCorePoolSize(coreThreads);
		executor.setMaxPoolSize(maxThreads);
		executor.setQueueCapacity(queueCapacity);
		executor.setRejectedExecutionHandler(dropAndCount(meterRegistry.getIfAvailable()));
		return executor;
	}

	static RejectedExecutionHandler dropAndCount(MeterRegistry registry) {
		Counter dropped = (registry != null) ? Counter.builder(DROPPED_METRIC)
			.description("Session keyspace events dropped because the listener executor was saturated")
			.register(registry) : null;
		return (Runnable task, ThreadPoolExecutor pool) -> {
			if (dropped != null) {
				dropped.increment();
			}
		};
	}

}
