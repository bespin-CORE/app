package org.springframework.samples.petclinic.reservation;

import java.time.Duration;
import java.util.concurrent.CancellationException;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.ConnectionCallback;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.samples.petclinic.account.AppUserRepository;
import org.springframework.samples.petclinic.owner.OwnerRepository;
import org.springframework.samples.petclinic.system.WarmupStep;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Runs the lookups behind the booking form and the booking itself once per warmup round,
 * with keys that match no row. Read-only on purpose: booking for real would need an
 * account and would change the seat count.
 */
@Component
class ReservationWarmup implements WarmupStep {

	private static final String NO_USER = "warmup@petclinic.invalid";

	private static final int NO_ID = 0;

	private final AppUserRepository users;

	private final OwnerRepository owners;

	private final TreatmentScheduleRepository schedules;

	private final ReservationRepository reservations;

	private final TransactionTemplate readOnlyTx;

	private final JdbcTemplate jdbc;

	private final int networkTimeoutMillis;

	@Autowired
	ReservationWarmup(AppUserRepository users, OwnerRepository owners, TreatmentScheduleRepository schedules,
			ReservationRepository reservations, PlatformTransactionManager transactionManager, JdbcTemplate jdbc,
			@Value("${vetcore.warmup.request-timeout:2s}") Duration stepTimeout) {
		this.users = users;
		this.owners = owners;
		this.schedules = schedules;
		this.reservations = reservations;
		this.jdbc = jdbc;
		int queryTimeoutSeconds = timeoutSeconds(stepTimeout);
		// Give the driver's statement cancellation time to run before the socket is
		// closed.
		this.networkTimeoutMillis = (int) Math.min((queryTimeoutSeconds + 1L) * 1000, Integer.MAX_VALUE);
		this.readOnlyTx = new TransactionTemplate(transactionManager);
		this.readOnlyTx.setReadOnly(true);
		this.readOnlyTx.setTimeout(queryTimeoutSeconds);
	}

	private static int timeoutSeconds(Duration stepTimeout) {
		long millis = Math.max(1L, stepTimeout.toMillis());
		return (int) Math.min(Integer.MAX_VALUE, 1 + (millis - 1) / 1000L);
	}

	@Override
	public void warm() {
		this.readOnlyTx.executeWithoutResult(status -> this.jdbc.execute((ConnectionCallback<Void>) connection -> {
			// The transaction timeout applies to SQL. The JDBC network timeout also
			// bounds
			// reads if the server cannot answer, including while cancelling a statement.
			// Hikari restores it when returning this transaction's connection to the
			// pool.
			int previous = connection.getNetworkTimeout();
			if (previous == 0 || previous > this.networkTimeoutMillis) {
				connection.setNetworkTimeout(Runnable::run, this.networkTimeoutMillis);
			}
			checkInterrupted();
			this.users.findByUsername(NO_USER);
			checkInterrupted();
			this.owners.findByAccountUsername(NO_USER);
			checkInterrupted();
			this.schedules.findById(NO_ID);
			checkInterrupted();
			this.reservations.findByScheduleIdAndUserId(NO_ID, NO_ID);
			checkInterrupted();
			this.reservations.findByUserUsernameOrderByCreatedAtDesc(NO_USER);
			return null;
		}));
	}

	private static void checkInterrupted() {
		if (Thread.currentThread().isInterrupted()) {
			throw new CancellationException("Reservation warmup interrupted");
		}
	}

}
