package org.springframework.samples.petclinic.reservation;

import java.util.Map;
import java.util.Optional;
import jakarta.persistence.EntityManager;
import org.springframework.samples.petclinic.account.UserEmailService;
import org.springframework.samples.petclinic.mail.*;
import org.springframework.stereotype.Component;

@Component
public class ReservationMailer {

	private final ReservationRepository reservations;

	private final UserEmailService emails;

	private final MailComposer composer;

	private final MailOutboxService outbox;

	private final EntityManager entityManager;

	public ReservationMailer(ReservationRepository reservations, UserEmailService emails, MailComposer composer,
			MailOutboxService outbox, EntityManager entityManager) {
		this.reservations = reservations;
		this.emails = emails;
		this.composer = composer;
		this.outbox = outbox;
		this.entityManager = entityManager;
	}

	public void reservationBooked(Integer id) {
		enqueue(id, MailKind.RESERVATION_BOOKED);
	}

	/**
	 * Looks up the recipient and renders the booking mail before the caller takes the
	 * schedule row lock. Every value the mail needs is known before the booking, so the
	 * lock only has to cover the outbox insert ({@link #enqueue(Optional)}).
	 */
	public Optional<Prepared> prepareBooked(TreatmentSchedule schedule, Integer userId, String petName) {
		return this.emails.verifiedEmail(userId)
			.map(email -> new Prepared(MailKind.RESERVATION_BOOKED, email, this.composer
				.compose(MailKind.RESERVATION_BOOKED, variables(schedule, petName, ReservationStatus.BOOKED))));
	}

	public void enqueue(Optional<Prepared> prepared) {
		prepared.ifPresent(mail -> this.outbox.enqueue(mail.kind(), mail.recipient(), mail.mail()));
	}

	public void reservationChanged(Integer id) {
		enqueue(id, MailKind.RESERVATION_CHANGED);
	}

	public void reservationCancelled(Integer id) {
		enqueue(id, MailKind.RESERVATION_CANCELLED);
	}

	private void enqueue(Integer id, MailKind kind) {
		Reservation row = this.reservations.findById(id).orElseThrow();
		this.entityManager.refresh(row);
		this.emails.verifiedEmail(row.getUser().getId())
			.ifPresent(email -> this.outbox.enqueue(kind, email, this.composer.compose(kind, variables(row))));
	}

	public static Map<String, Object> variables(Reservation row) {
		return variables(row.getSchedule(), row.getPetName(), row.getStatus());
	}

	static Map<String, Object> variables(TreatmentSchedule schedule, String petName, ReservationStatus status) {
		return Map.of("hospital", schedule.getHospital().getName(), "treatment", schedule.getTreatmentName(), "date",
				schedule.getTreatmentDate(), "time", schedule.getStartTime(), "petName", petName, "status",
				status.name());
	}

	/** A rendered mail waiting to be put in the outbox. */
	public record Prepared(MailKind kind, String recipient, ComposedMail mail) {
	}

}
