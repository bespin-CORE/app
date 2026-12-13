package org.springframework.samples.petclinic.reservation;

import java.time.Duration;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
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

	@Autowired
	ReservationWarmup(AppUserRepository users, OwnerRepository owners, TreatmentScheduleRepository schedules,
			ReservationRepository reservations, PlatformTransactionManager transactionManager,
			@Value("${vetcore.warmup.request-timeout:2s}") Duration stepTimeout) {
		this.users = users;
		this.owners = owners;
		this.schedules = schedules;
		this.reservations = reservations;
		this.readOnlyTx = new TransactionTemplate(transactionManager);
		this.readOnlyTx.setReadOnly(true);
		this.readOnlyTx.setTimeout(timeoutSeconds(stepTimeout));
	}

	private static int timeoutSeconds(Duration stepTimeout) {
		long millis = Math.max(1L, stepTimeout.toMillis());
		return (int) Math.min(Integer.MAX_VALUE, (millis + 999L) / 1000L);
	}

	@Override
	public void warm() {
		this.readOnlyTx.executeWithoutResult(status -> {
			this.users.findByUsername(NO_USER);
			this.owners.findByAccountUsername(NO_USER);
			this.schedules.findById(NO_ID);
			this.reservations.findByScheduleIdAndUserId(NO_ID, NO_ID);
			this.reservations.findByUserUsernameOrderByCreatedAtDesc(NO_USER);
		});
	}

}
