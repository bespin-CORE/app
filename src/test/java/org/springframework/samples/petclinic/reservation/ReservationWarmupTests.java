package org.springframework.samples.petclinic.reservation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.sql.Connection;
import java.time.Duration;
import java.util.concurrent.Executor;

import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.ArgumentMatchers;
import org.mockito.InOrder;
import org.springframework.jdbc.core.ConnectionCallback;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.samples.petclinic.account.AppUserRepository;
import org.springframework.samples.petclinic.owner.OwnerRepository;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.TransactionStatus;

class ReservationWarmupTests {

	@Test
	void warmRunsLookupsInsideABoundedReadOnlyTransaction() throws Exception {
		PlatformTransactionManager txManager = mock(PlatformTransactionManager.class);
		when(txManager.getTransaction(any())).thenReturn(mock(TransactionStatus.class));

		Connection connection = mock(Connection.class);
		JdbcTemplate jdbc = mock(JdbcTemplate.class);
		when(jdbc.execute(ArgumentMatchers.<ConnectionCallback<Void>>any()))
			.thenAnswer(invocation -> invocation.<ConnectionCallback<?>>getArgument(0).doInConnection(connection));
		AppUserRepository users = mock(AppUserRepository.class);
		ReservationWarmup warmup = new ReservationWarmup(users, mock(OwnerRepository.class),
				mock(TreatmentScheduleRepository.class), mock(ReservationRepository.class), txManager, jdbc,
				Duration.ofMillis(1500));

		warmup.warm();

		ArgumentCaptor<TransactionDefinition> definition = ArgumentCaptor.forClass(TransactionDefinition.class);
		verify(txManager).getTransaction(definition.capture());
		assertThat(definition.getValue().isReadOnly()).isTrue();
		assertThat(definition.getValue().getTimeout()).isEqualTo(2);
		InOrder order = inOrder(connection, users);
		order.verify(connection).setNetworkTimeout(any(Executor.class), eq(3000));
		order.verify(users).findByUsername("warmup@petclinic.invalid");
	}

}
