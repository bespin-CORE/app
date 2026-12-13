package org.springframework.samples.petclinic.reservation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.model;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.view;

import java.time.Duration;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.samples.petclinic.account.AppUser;
import org.springframework.samples.petclinic.account.AppUserRepository;
import org.springframework.samples.petclinic.owner.Owner;
import org.springframework.samples.petclinic.owner.OwnerRepository;
import org.springframework.samples.petclinic.owner.Pet;
import org.springframework.samples.petclinic.owner.PetTypeRepository;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

/**
 * Tests for {@link ReservationBulkhead} permit isolation and HTTP 429 behavior.
 */
@SpringBootTest(properties = { "vetcore.reservation.max-concurrent=1", "vetcore.reservation.max-wait=0s",
		"vetcore.scheduling.enabled=false" })
@AutoConfigureMockMvc
class ReservationBulkheadTests {

	private static final AtomicInteger SEQUENCE = new AtomicInteger();

	@Autowired
	MockMvc mockMvc;

	@Autowired
	AppUserRepository users;

	@Autowired
	OwnerRepository owners;

	@Autowired
	PetTypeRepository petTypes;

	@MockitoBean
	ReservationService service;

	@Test
	void bulkheadAllowsUpToLimitAndRejectsExcessThenReleases() throws Exception {
		SimpleMeterRegistry registry = new SimpleMeterRegistry();
		ReservationBulkhead bulkhead = new ReservationBulkhead(1, Duration.ZERO, 0, registry);
		CountDownLatch entered = new CountDownLatch(1);
		CountDownLatch release = new CountDownLatch(1);

		ExecutorService pool = Executors.newSingleThreadExecutor();
		try {
			Future<String> first = pool.submit(() -> bulkhead.run(() -> {
				entered.countDown();
				try {
					release.await(5, TimeUnit.SECONDS);
				}
				catch (InterruptedException ex) {
					Thread.currentThread().interrupt();
				}
				return "ok";
			}));
			try {
				assertThat(entered.await(5, TimeUnit.SECONDS)).isTrue();
				assertThatThrownBy(() -> bulkhead.run(() -> "excess")).isInstanceOf(ReservationBusyException.class);
				assertThat(registry.counter("vetcore.reservation.bulkhead.rejected").count()).isEqualTo(1.0);
			}
			finally {
				release.countDown();
			}
			assertThat(first.get(5, TimeUnit.SECONDS)).isEqualTo("ok");
		}
		finally {
			pool.shutdownNow();
		}

		// Permit was released cleanly after the first execution completed.
		assertThat(bulkhead.run(() -> "next")).isEqualTo("next");
	}

	@Test
	void zeroOrNegativeLimitDisablesBulkhead() {
		ReservationBulkhead disabled = new ReservationBulkhead(0, Duration.ZERO, 0, new SimpleMeterRegistry());
		assertThat(disabled.run(() -> "ok")).isEqualTo("ok");
	}

	@Test
	void excessRequestsWaitAndEnterInArrivalOrder() throws Exception {
		SimpleMeterRegistry registry = new SimpleMeterRegistry();
		ReservationBulkhead bulkhead = new ReservationBulkhead(1, Duration.ofSeconds(10), 20, registry);
		CountDownLatch release = new CountDownLatch(1);
		List<Integer> admitted = Collections.synchronizedList(new ArrayList<>());
		ExecutorService pool = Executors.newCachedThreadPool();
		try {
			List<Future<?>> all = new ArrayList<>();
			all.add(hold(pool, bulkhead, release));
			for (int i = 1; i <= 20; i++) {
				int arrival = i;
				all.add(pool.submit(() -> bulkhead.run(() -> admitted.add(arrival))));
				awaitWaiting(bulkhead, i);
			}
			release.countDown();
			for (Future<?> each : all) {
				each.get(10, TimeUnit.SECONDS);
			}
		}
		finally {
			release.countDown();
			pool.shutdownNow();
		}

		assertThat(admitted).hasSize(20).isSorted();
		assertThat(registry.counter("vetcore.reservation.bulkhead.rejected").count()).isZero();
		assertThat(registry.timer("vetcore.reservation.bulkhead.wait").count()).isEqualTo(20);
		assertThat(bulkhead.waitingCount()).isZero();
	}

	@Test
	void refusesAtOnceWhenTheQueueIsFullAndAfterMaxWaitOtherwise() throws Exception {
		SimpleMeterRegistry registry = new SimpleMeterRegistry();
		ReservationBulkhead bulkhead = new ReservationBulkhead(1, Duration.ofMillis(800), 1, registry);
		CountDownLatch release = new CountDownLatch(1);
		ExecutorService pool = Executors.newCachedThreadPool();
		try {
			Future<?> holder = hold(pool, bulkhead, release);
			Future<?> waiter = pool.submit(() -> bulkhead.run(() -> "late"));
			awaitWaiting(bulkhead, 1);

			assertThatThrownBy(() -> bulkhead.run(() -> "overflow")).isInstanceOf(ReservationBusyException.class);
			assertThat(waiter.isDone()).isFalse();
			assertThatThrownBy(() -> waiter.get(5, TimeUnit.SECONDS))
				.hasCauseInstanceOf(ReservationBusyException.class);

			release.countDown();
			holder.get(5, TimeUnit.SECONDS);
		}
		finally {
			release.countDown();
			pool.shutdownNow();
		}

		assertThat(registry.counter("vetcore.reservation.bulkhead.rejected").count()).isEqualTo(2.0);
		assertThat(bulkhead.waitingCount()).isZero();
		assertThat(bulkhead.run(() -> "next")).isEqualTo("next");
	}

	private static Future<?> hold(ExecutorService pool, ReservationBulkhead bulkhead, CountDownLatch release)
			throws InterruptedException {
		CountDownLatch entered = new CountDownLatch(1);
		Future<?> holder = pool.submit(() -> bulkhead.run(() -> {
			entered.countDown();
			try {
				return release.await(10, TimeUnit.SECONDS);
			}
			catch (InterruptedException ex) {
				Thread.currentThread().interrupt();
				return false;
			}
		}));
		assertThat(entered.await(5, TimeUnit.SECONDS)).isTrue();
		return holder;
	}

	private static void awaitWaiting(ReservationBulkhead bulkhead, int expected) throws InterruptedException {
		long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
		while ((bulkhead.waitingCount() < expected || bulkhead.queuedCount() < expected)
				&& System.nanoTime() < deadline) {
			Thread.sleep(2);
		}
		assertThat(bulkhead.waitingCount()).isEqualTo(expected);
		assertThat(bulkhead.queuedCount()).isEqualTo(expected);
	}

	@Test
	void controllerReturns429BeforeTouchingServiceWhenBulkheadIsFull() throws Exception {
		String username = "bh" + SEQUENCE.incrementAndGet() + "@ex.com";
		AppUser appUser = new AppUser();
		appUser.setUsername(username);
		appUser.setPassword("x");
		appUser.setDisplayName("Bulkhead Tester");
		appUser.setCreatedAt(java.time.LocalDateTime.now());
		this.users.saveAndFlush(appUser);

		Owner owner = new Owner();
		owner.setFirstName("Bulk");
		owner.setLastName("Tester");
		owner.setAddress("1 Test Road");
		owner.setCity("Seoul");
		owner.setTelephone("01012345678");
		owner.setAccount(appUser);
		Pet pet = new Pet();
		pet.setName("Leo");
		pet.setBirthDate(LocalDate.of(2020, 1, 15));
		pet.setType(this.petTypes.findPetTypes().get(0));
		owner.addPet(pet);
		this.owners.saveAndFlush(owner);

		CountDownLatch entered = new CountDownLatch(1);
		CountDownLatch release = new CountDownLatch(1);
		when(this.service.book(eq(username), eq(1), eq("Leo"), any())).thenAnswer(invocation -> {
			entered.countDown();
			release.await(5, TimeUnit.SECONDS);
			return 1;
		});

		ExecutorService pool = Executors.newSingleThreadExecutor();
		try {
			Future<?> first = pool.submit(() -> {
				this.mockMvc
					.perform(post("/reservations").with(user(username))
						.with(csrf())
						.param("scheduleId", "1")
						.param("petName", "Leo"))
					.andReturn();
				return null;
			});
			try {
				assertThat(entered.await(5, TimeUnit.SECONDS)).isTrue();
				this.mockMvc
					.perform(post("/reservations").with(user(username))
						.with(csrf())
						.param("scheduleId", "1")
						.param("petName", "Leo"))
					.andExpect(status().isTooManyRequests())
					.andExpect(view().name("error"))
					.andExpect(model().attribute("status", 429));

				this.mockMvc.perform(post("/reservations/1/cancel").with(user(username)).with(csrf()))
					.andExpect(status().isTooManyRequests())
					.andExpect(view().name("error"))
					.andExpect(model().attribute("status", 429));
			}
			finally {
				release.countDown();
			}
			first.get(5, TimeUnit.SECONDS);
		}
		finally {
			// Separate finally so an assertion failure or first.get() exception cannot
			// skip
			// shutdown
			pool.shutdownNow();
		}

		verify(this.service, times(1)).book(eq(username), eq(1), eq("Leo"), any());
		verify(this.service, never()).cancel(any(), any());
	}

}
