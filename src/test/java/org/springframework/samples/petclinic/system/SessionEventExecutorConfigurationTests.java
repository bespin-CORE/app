package org.springframework.samples.petclinic.system;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.support.AbstractBeanDefinition;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.session.data.redis.config.annotation.web.http.RedisIndexedHttpSessionConfiguration;
import org.springframework.test.util.ReflectionTestUtils;

class SessionEventExecutorConfigurationTests {

	private final ApplicationContextRunner runner = new ApplicationContextRunner()
		.withBean(MeterRegistry.class, SimpleMeterRegistry::new)
		.withUserConfiguration(SessionEventExecutorConfiguration.class);

	@Test
	void valkeyModeRegistersBoundedExecutorOnlyForQualifiedInjection() {
		this.runner.withPropertyValues("vetcore.session.mode=valkey").run((context) -> {
			ThreadPoolTaskExecutor executor = context.getBean("springSessionRedisTaskExecutor",
					ThreadPoolTaskExecutor.class);
			assertThat(executor.getCorePoolSize()).isEqualTo(4);
			assertThat(executor.getMaxPoolSize()).isEqualTo(8);
			assertThat(executor.getQueueCapacity()).isEqualTo(1000);
			assertThat(executor.getThreadNamePrefix()).isEqualTo("session-event-");
			AbstractBeanDefinition definition = (AbstractBeanDefinition) context.getBeanFactory()
				.getBeanDefinition("springSessionRedisTaskExecutor");
			assertThat(definition.isDefaultCandidate()).isFalse();
		});
	}

	@Test
	void otherModesDoNotRegisterExecutor() {
		this.runner.withPropertyValues("vetcore.session.mode=jdbc")
			.run((context) -> assertThat(context).doesNotHaveBean("springSessionRedisTaskExecutor"));
	}

	@Test
	void saturatedExecutorDropsAndCountsInsteadOfThrowing() throws Exception {
		this.runner
			.withPropertyValues("vetcore.session.mode=valkey", "vetcore.session.events.core-threads=1",
					"vetcore.session.events.max-threads=1", "vetcore.session.events.queue-capacity=1")
			.run((context) -> {
				ThreadPoolTaskExecutor executor = context.getBean("springSessionRedisTaskExecutor",
						ThreadPoolTaskExecutor.class);
				CountDownLatch release = new CountDownLatch(1);
				CountDownLatch started = new CountDownLatch(1);
				executor.execute(() -> {
					started.countDown();
					await(release);
				});
				assertThat(started.await(5, TimeUnit.SECONDS)).isTrue();
				executor.execute(() -> await(release)); // queued
				executor.execute(() -> await(release)); // rejected -> dropped
				release.countDown();

				double dropped = context.getBean(MeterRegistry.class)
					.get(SessionEventExecutorConfiguration.DROPPED_METRIC)
					.counter()
					.count();
				assertThat(dropped).isEqualTo(1.0);
			});
	}

	@Test
	void springSessionReceivesThisExecutorThroughItsQualifiedSetter() {
		// Spring Session puts @Autowired(required = false) and @Qualifier on the setter
		// method,
		// not on its parameter. Autowire a real configuration instance to prove that this
		// non-default-candidate bean is still injected there; otherwise the fix is
		// silently
		// ignored and the unbounded SimpleAsyncTaskExecutor stays in place.
		this.runner.withPropertyValues("vetcore.session.mode=valkey")
			.withBean(RedisConnectionFactory.class, () -> mock(RedisConnectionFactory.class))
			.run((context) -> {
				RedisIndexedHttpSessionConfiguration sessionConfiguration = new RedisIndexedHttpSessionConfiguration();
				context.getAutowireCapableBeanFactory().autowireBean(sessionConfiguration);
				assertThat(ReflectionTestUtils.getField(sessionConfiguration, "redisTaskExecutor"))
					.isSameAs(context.getBean("springSessionRedisTaskExecutor"));
			});
	}

	private static void await(CountDownLatch latch) {
		try {
			latch.await(5, TimeUnit.SECONDS);
		}
		catch (InterruptedException ex) {
			Thread.currentThread().interrupt();
		}
	}

}
