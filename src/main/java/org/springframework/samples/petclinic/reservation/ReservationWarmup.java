package org.springframework.samples.petclinic.reservation;

import org.springframework.samples.petclinic.account.AppUserRepository;
import org.springframework.samples.petclinic.owner.OwnerRepository;
import org.springframework.samples.petclinic.system.WarmupStep;
import org.springframework.stereotype.Component;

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

	ReservationWarmup(AppUserRepository users, OwnerRepository owners, TreatmentScheduleRepository schedules,
			ReservationRepository reservations) {
		this.users = users;
		this.owners = owners;
		this.schedules = schedules;
		this.reservations = reservations;
	}

	@Override
	public void warm() {
		this.users.findByUsername(NO_USER);
		this.owners.findByAccountUsername(NO_USER);
		this.schedules.findById(NO_ID);
		this.reservations.findByScheduleIdAndUserId(NO_ID, NO_ID);
		this.reservations.findByUserUsernameOrderByCreatedAtDesc(NO_USER);
	}

}
