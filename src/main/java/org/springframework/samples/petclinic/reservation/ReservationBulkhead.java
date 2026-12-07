package org.springframework.samples.petclinic.reservation;

import java.util.concurrent.Semaphore;
import java.util.function.Supplier;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Fail-fast concurrency gate placed outside {@code @Transactional} boundaries so
 * reservation write spikes reject excess requests before acquiring HikariCP connections,
 * keeping read traffic isolated.
 */
@Component
public class ReservationBulkhead {

	private final Semaphore permits;

	private final Counter rejectedCounter;

	@Autowired
	public ReservationBulkhead(@Value("${vetcore.reservation.max-concurrent:12}") int maxConcurrent,
			ObjectProvider<MeterRegistry> meterRegistry) {
		this(maxConcurrent, meterRegistry.getIfAvailable());
	}

	ReservationBulkhead(int maxConcurrent, MeterRegistry meterRegistry) {
		this.permits = (maxConcurrent > 0) ? new Semaphore(maxConcurrent) : null;
		this.rejectedCounter = (meterRegistry != null) ? Counter.builder("vetcore.reservation.bulkhead.rejected")
			.description("Reservation write requests rejected by the pod bulkhead")
			.register(meterRegistry) : null;
	}

	public <T> T run(Supplier<T> action) {
		if (this.permits == null) {
			return action.get();
		}
		if (!this.permits.tryAcquire()) {
			if (this.rejectedCounter != null) {
				this.rejectedCounter.increment();
			}
			throw new ReservationBusyException();
		}
		try {
			return action.get();
		}
		finally {
			this.permits.release();
		}
	}

}
