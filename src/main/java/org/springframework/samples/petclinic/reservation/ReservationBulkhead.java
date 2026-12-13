package org.springframework.samples.petclinic.reservation;

import java.time.Duration;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Concurrency gate placed outside {@code @Transactional} boundaries so reservation write
 * spikes are held back before acquiring HikariCP connections, keeping read traffic
 * isolated.
 * <p>
 * Excess requests wait in arrival order (fair semaphore) for a short time instead of
 * being refused at once, so an earlier request is not turned away while a later one gets
 * the seat. The queue is bounded both in length and in time because every waiter holds a
 * Tomcat thread. The order holds within one pod; pods do not coordinate with each other.
 */
@Component
public class ReservationBulkhead {

	private final Semaphore permits;

	private final long maxWaitNanos;

	private final int maxWaiting;

	private final AtomicInteger waiting = new AtomicInteger();

	private final Counter rejectedCounter;

	private final Timer waitTimer;

	@Autowired
	public ReservationBulkhead(@Value("${vetcore.reservation.max-concurrent:8}") int maxConcurrent,
			@Value("${vetcore.reservation.max-wait:3s}") Duration maxWait,
			@Value("${vetcore.reservation.max-waiting:80}") int maxWaiting,
			ObjectProvider<MeterRegistry> meterRegistry) {
		this(maxConcurrent, maxWait, maxWaiting, meterRegistry.getIfAvailable());
	}

	ReservationBulkhead(int maxConcurrent, Duration maxWait, int maxWaiting, MeterRegistry meterRegistry) {
		this.permits = (maxConcurrent > 0) ? new Semaphore(maxConcurrent, true) : null;
		this.maxWaitNanos = Math.max(0, maxWait.toNanos());
		this.maxWaiting = Math.max(0, maxWaiting);
		this.rejectedCounter = (meterRegistry != null) ? Counter.builder("vetcore.reservation.bulkhead.rejected")
			.description("Reservation write requests rejected by the pod bulkhead")
			.register(meterRegistry) : null;
		this.waitTimer = (meterRegistry != null) ? Timer.builder("vetcore.reservation.bulkhead.wait")
			.description("Time admitted reservation writes spent queueing for a bulkhead permit")
			.register(meterRegistry) : null;
		if (meterRegistry != null) {
			Gauge.builder("vetcore.reservation.bulkhead.waiting", this.waiting, AtomicInteger::get)
				.description("Reservation write requests queueing for a bulkhead permit")
				.register(meterRegistry);
		}
	}

	public <T> T run(Supplier<T> action) {
		if (this.permits == null) {
			return action.get();
		}
		if (!acquire()) {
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

	int waitingCount() {
		return this.waiting.get();
	}

	int queuedCount() {
		return this.permits.getQueueLength();
	}

	private boolean acquire() {
		try {
			// The timed variant respects the queue; plain tryAcquire() would jump it.
			if (this.permits.tryAcquire(0, TimeUnit.NANOSECONDS)) {
				return true;
			}
			return this.maxWaitNanos > 0 && acquireInTurn();
		}
		catch (InterruptedException ex) {
			Thread.currentThread().interrupt();
			return false;
		}
	}

	private boolean acquireInTurn() throws InterruptedException {
		if (this.waiting.incrementAndGet() > this.maxWaiting) {
			this.waiting.decrementAndGet();
			return false;
		}
		long start = System.nanoTime();
		try {
			boolean admitted = this.permits.tryAcquire(this.maxWaitNanos, TimeUnit.NANOSECONDS);
			if (admitted && this.waitTimer != null) {
				this.waitTimer.record(System.nanoTime() - start, TimeUnit.NANOSECONDS);
			}
			return admitted;
		}
		finally {
			this.waiting.decrementAndGet();
		}
	}

}
