package org.springframework.samples.petclinic.system;

import java.sql.SQLException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.concurrent.atomic.AtomicReference;

import javax.sql.DataSource;

import com.zaxxer.hikari.HikariDataSource;
import com.zaxxer.hikari.HikariPoolMXBean;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.health.contributor.Health;
import org.springframework.boot.health.contributor.HealthIndicator;
import org.springframework.stereotype.Component;

/**
 * Readiness check that isolates a pod which has lost DB connectivity on its own, without
 * removing every pod when the shared pool is merely saturated.
 * <p>
 * It never borrows a connection. It reads the Hikari pool state instead:
 * <ul>
 * <li>Pool saturated under load: connections exist but are all in use, so the DB is
 * reachable and the pod stays UP. (A {@code db} check would wait on the exhausted pool,
 * time out on every pod at once and cascade them out of the endpoints.)</li>
 * <li>Pod-specific DB failure: Hikari evicts the broken connections and cannot open new
 * ones, so the pod holds zero connections. After that lasts for the grace period the pod
 * goes DOWN and leaves the endpoints while healthy peers keep serving.</li>
 * </ul>
 */
@Component("dbConnectivity")
public class DbConnectivityHealthIndicator implements HealthIndicator {

	private final ObjectProvider<DataSource> dataSourceProvider;

	private final Clock clock;

	private final Duration grace;

	private final AtomicReference<Instant> noConnectionSince = new AtomicReference<>();

	@Autowired
	public DbConnectivityHealthIndicator(ObjectProvider<DataSource> dataSourceProvider, Clock clock,
			@Value("${vetcore.health.db-connectivity.grace:30s}") Duration grace) {
		this.dataSourceProvider = dataSourceProvider;
		this.clock = clock;
		this.grace = grace;
	}

	@Override
	public Health health() {
		HikariPoolMXBean pool = pool();
		if (pool == null) {
			this.noConnectionSince.set(null);
			return Health.up().withDetail("reason", "Hikari pool not started").build();
		}
		int total = pool.getTotalConnections();
		if (total > 0) {
			this.noConnectionSince.set(null);
			return Health.up()
				.withDetail("totalConnections", total)
				.withDetail("activeConnections", pool.getActiveConnections())
				.withDetail("threadsAwaitingConnection", pool.getThreadsAwaitingConnection())
				.build();
		}
		Instant now = this.clock.instant();
		Instant since = this.noConnectionSince.updateAndGet((previous) -> (previous != null) ? previous : now);
		Duration without = Duration.between(since, now);
		Health.Builder builder = (without.compareTo(this.grace) >= 0) ? Health.down() : Health.up();
		return builder.withDetail("totalConnections", 0)
			.withDetail("noConnectionFor", without.toString())
			.withDetail("grace", this.grace.toString())
			.build();
	}

	private HikariPoolMXBean pool() {
		DataSource dataSource = this.dataSourceProvider.getIfAvailable();
		if (dataSource == null) {
			return null;
		}
		try {
			if (dataSource instanceof HikariDataSource hikari) {
				return hikari.getHikariPoolMXBean();
			}
			if (dataSource.isWrapperFor(HikariDataSource.class)) {
				return dataSource.unwrap(HikariDataSource.class).getHikariPoolMXBean();
			}
		}
		catch (SQLException ex) {
			return null;
		}
		return null;
	}

}
