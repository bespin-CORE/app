package org.springframework.samples.petclinic.system;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;

import javax.sql.DataSource;

import com.zaxxer.hikari.HikariDataSource;
import com.zaxxer.hikari.HikariPoolMXBean;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.health.contributor.Status;

class DbConnectivityHealthIndicatorTests {

	private final MutableClock clock = new MutableClock(Instant.parse("2026-12-07T00:00:00Z"));

	private HikariPoolMXBean pool;

	private DbConnectivityHealthIndicator indicator;

	@BeforeEach
	@SuppressWarnings("unchecked")
	void setUp() {
		this.pool = mock(HikariPoolMXBean.class);
		HikariDataSource dataSource = mock(HikariDataSource.class);
		when(dataSource.getHikariPoolMXBean()).thenReturn(this.pool);
		ObjectProvider<DataSource> provider = mock(ObjectProvider.class);
		when(provider.getIfAvailable()).thenReturn(dataSource);
		this.indicator = new DbConnectivityHealthIndicator(provider, this.clock, Duration.ofSeconds(30));
	}

	@Test
	void saturatedPoolStaysUp() {
		when(this.pool.getTotalConnections()).thenReturn(10);
		when(this.pool.getActiveConnections()).thenReturn(10);
		when(this.pool.getThreadsAwaitingConnection()).thenReturn(25);

		assertThat(this.indicator.health().getStatus()).isEqualTo(Status.UP);
	}

	@Test
	void noConnectionsGoesDownOnlyAfterGrace() {
		when(this.pool.getTotalConnections()).thenReturn(0);

		assertThat(this.indicator.health().getStatus()).isEqualTo(Status.UP);
		this.clock.advance(Duration.ofSeconds(29));
		assertThat(this.indicator.health().getStatus()).isEqualTo(Status.UP);
		this.clock.advance(Duration.ofSeconds(1));
		assertThat(this.indicator.health().getStatus()).isEqualTo(Status.DOWN);
	}

	@Test
	void recoveredConnectionsResetTheTimer() {
		when(this.pool.getTotalConnections()).thenReturn(0);
		this.indicator.health();
		this.clock.advance(Duration.ofSeconds(20));

		when(this.pool.getTotalConnections()).thenReturn(3);
		assertThat(this.indicator.health().getStatus()).isEqualTo(Status.UP);

		when(this.pool.getTotalConnections()).thenReturn(0);
		this.clock.advance(Duration.ofSeconds(20));
		assertThat(this.indicator.health().getStatus()).isEqualTo(Status.UP);
	}

	@Test
	@SuppressWarnings("unchecked")
	void unstartedPoolOrMissingDataSourceIsUp() {
		ObjectProvider<DataSource> empty = mock(ObjectProvider.class);
		assertThat(new DbConnectivityHealthIndicator(empty, this.clock, Duration.ofSeconds(30)).health().getStatus())
			.isEqualTo(Status.UP);

		HikariDataSource unstarted = mock(HikariDataSource.class);
		ObjectProvider<DataSource> provider = mock(ObjectProvider.class);
		when(provider.getIfAvailable()).thenReturn(unstarted);
		assertThat(new DbConnectivityHealthIndicator(provider, this.clock, Duration.ofSeconds(30)).health().getStatus())
			.isEqualTo(Status.UP);
	}

	private static final class MutableClock extends Clock {

		private Instant now;

		MutableClock(Instant now) {
			this.now = now;
		}

		void advance(Duration duration) {
			this.now = this.now.plus(duration);
		}

		@Override
		public ZoneId getZone() {
			return ZoneId.of("UTC");
		}

		@Override
		public Clock withZone(ZoneId zone) {
			return this;
		}

		@Override
		public Instant instant() {
			return this.now;
		}

	}

}
