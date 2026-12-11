package org.springframework.samples.petclinic.reservation;

import jakarta.persistence.EntityManager;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Caps how long a reservation write waits for a schedule row lock (MySQL only). When a
 * slot is very popular, every booking and cancellation queues on the same row; without a
 * cap a request can wait up to InnoDB's default 50 seconds while holding a database
 * connection. With a cap the database gives up early, and the controller answers 429 so
 * the client can retry. 0 (the default) leaves the database setting alone.
 *
 * <p>
 * The setting is per connection, so once it is applied it stays on the pooled connection.
 * That is intended: the value is the same for every connection.
 */
@Component
public class SeatLockTimeout {

	private final int seconds;

	private final EntityManager entityManager;

	public SeatLockTimeout(@Value("${vetcore.reservation.lock-wait-timeout-seconds:0}") int seconds,
			EntityManager entityManager) {
		this.seconds = Math.max(0, seconds);
		this.entityManager = entityManager;
	}

	/** Call inside the transaction, before the first statement that locks a row. */
	public void apply() {
		if (this.seconds > 0) {
			this.entityManager.createNativeQuery("SET SESSION innodb_lock_wait_timeout = " + this.seconds)
				.executeUpdate();
		}
	}

}
