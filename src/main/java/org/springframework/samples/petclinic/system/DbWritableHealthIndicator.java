package org.springframework.samples.petclinic.system;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.Locale;

import javax.sql.DataSource;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.health.contributor.Health;
import org.springframework.boot.health.contributor.HealthIndicator;
import org.springframework.stereotype.Component;

/**
 * Verifies that the backing database is writable ({@code @@global.read_only = 0} on
 * MySQL) for Route 53 {@code /dr-health} failover checks.
 */
@Component("dbWritable")
public class DbWritableHealthIndicator implements HealthIndicator {

	private final ObjectProvider<DataSource> dataSourceProvider;

	public DbWritableHealthIndicator(ObjectProvider<DataSource> dataSourceProvider) {
		this.dataSourceProvider = dataSourceProvider;
	}

	@Override
	public Health health() {
		DataSource dataSource = this.dataSourceProvider.getIfAvailable();
		if (dataSource == null) {
			return Health.unknown().withDetail("reason", "No DataSource bean").build();
		}
		try (Connection connection = dataSource.getConnection()) {
			String productName = connection.getMetaData().getDatabaseProductName();
			if (productName != null && productName.toLowerCase(Locale.ROOT).contains("mysql")) {
				try (PreparedStatement stmt = connection.prepareStatement("SELECT @@global.read_only = 0");
						ResultSet rs = stmt.executeQuery()) {
					boolean writable = rs.next() && rs.getInt(1) == 1;
					Health.Builder builder = writable ? Health.up() : Health.down();
					return builder.withDetail("database", productName).withDetail("writable", writable).build();
				}
			}
			try (PreparedStatement stmt = connection.prepareStatement("SELECT 1"); ResultSet rs = stmt.executeQuery()) {
				boolean ok = rs.next();
				return (ok ? Health.up() : Health.down())
					.withDetail("database", productName != null ? productName : "unknown")
					.withDetail("writable", ok)
					.build();
			}
		}
		catch (SQLException ex) {
			return Health.down(ex).build();
		}
	}

}
