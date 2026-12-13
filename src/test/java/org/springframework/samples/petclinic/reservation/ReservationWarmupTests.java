package org.springframework.samples.petclinic.reservation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Duration;

import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.samples.petclinic.account.AppUserRepository;
import org.springframework.samples.petclinic.owner.OwnerRepository;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.TransactionStatus;

class ReservationWarmupTests {

	@Test
	void warmRunsLookupsInsideABoundedReadOnlyTransaction() {
		PlatformTransactionManager txManager = mock(PlatformTransactionManager.class);
		when(txManager.getTransaction(any())).thenReturn(mock(TransactionStatus.class));

		ReservationWarmup warmup = new ReservationWarmup(mock(AppUserRepository.class), mock(OwnerRepository.class),
				mock(TreatmentScheduleRepository.class), mock(ReservationRepository.class), txManager,
				Duration.ofMillis(1500));

		warmup.warm();

		ArgumentCaptor<TransactionDefinition> definition = ArgumentCaptor.forClass(TransactionDefinition.class);
		verify(txManager).getTransaction(definition.capture());
		assertThat(definition.getValue().isReadOnly()).isTrue();
		assertThat(definition.getValue().getTimeout()).isEqualTo(2);
	}

}
