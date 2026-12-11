package org.springframework.samples.petclinic.reservation;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doThrow;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.dao.CannotAcquireLockException;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

/**
 * When the database gives up waiting for a schedule row lock, the user gets 429 (try
 * again), the same answer as a busy pod, instead of a 500.
 */
@SpringBootTest
@AutoConfigureMockMvc
class ReservationLockFailureWebTests {

	@Autowired
	MockMvc mockMvc;

	@MockitoBean
	ReservationService service;

	@Test
	void lockTimeoutOnCancelIsTooManyRequests() throws Exception {
		doThrow(new CannotAcquireLockException("Lock wait timeout exceeded")).when(this.service)
			.cancel(anyString(), any());
		this.mockMvc.perform(post("/reservations/{id}/cancel", 1).with(user("someone")).with(csrf()))
			.andExpect(status().isTooManyRequests());
	}

	@Test
	void seatLockTimeoutIsOffByDefault() {
		// No exception and no SQL when the timeout is 0 (H2 does not know the variable)
		new SeatLockTimeout(0, null).apply();
	}

}
