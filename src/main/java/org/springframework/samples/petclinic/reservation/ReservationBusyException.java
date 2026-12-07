package org.springframework.samples.petclinic.reservation;

/**
 * Thrown when concurrent reservation writes on a pod exceed the bulkhead limit.
 */
public class ReservationBusyException extends RuntimeException {

	public ReservationBusyException() {
		super("Too many concurrent reservation requests");
	}

}
