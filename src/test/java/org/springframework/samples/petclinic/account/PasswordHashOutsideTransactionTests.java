package org.springframework.samples.petclinic.account;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.samples.petclinic.mail.MailOutboxRepository;
import org.springframework.samples.petclinic.mail.MailTestConfig;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;

/**
 * BCrypt must not run while a DB transaction (and its pooled connection) is open.
 */
@SpringBootTest(properties = { "vetcore.scheduling.enabled=false", "vetcore.mail.enabled=true",
		"spring.mail.username=test@example.com", "spring.mail.password=x" })
@Import(MailTestConfig.class)
class PasswordHashOutsideTransactionTests {

	@MockitoSpyBean
	PasswordEncoder encoder;

	@Autowired
	AccountService accounts;

	@Autowired
	PasswordResetService resets;

	@Autowired
	AppUserRepository users;

	@Autowired
	UserEmailRepository emails;

	@Autowired
	AccountTokenRepository tokens;

	@Autowired
	MailOutboxRepository outbox;

	@Autowired
	Clock clock;

	final List<Boolean> hashedInTransaction = new CopyOnWriteArrayList<>();

	@BeforeEach
	void recordTransactionStateOnHash() {
		outbox.deleteAll();
		tokens.deleteAll();
		hashedInTransaction.clear();
		doAnswer(invocation -> {
			hashedInTransaction.add(TransactionSynchronizationManager.isActualTransactionActive());
			return invocation.callRealMethod();
		}).when(encoder).encode(any());
	}

	@Test
	void signupHashesBeforeTransaction() {
		SignupForm form = new SignupForm();
		form.setUsername("h" + System.nanoTime() % 100000000 + "@x.co");
		form.setPassword("password123");
		form.setDisplayName("Test");
		accounts.register(form);
		assertThat(hashedInTransaction).containsExactly(false);
		AppUser saved = users.findByUsername(form.getUsername()).orElseThrow();
		assertThat(encoder.matches("password123", saved.getPassword())).isTrue();
	}

	@Test
	void resetHashesBeforeTransaction() {
		String address = verifiedUser();
		resets.requestReset(address);
		String text = outbox.findAll().get(outbox.findAll().size() - 1).getBodyText();
		String raw = text.substring(text.indexOf("token=") + 6).split("\\s+", 2)[0];
		hashedInTransaction.clear();
		assertThat(resets.reset(raw, "newpassword")).isTrue();
		assertThat(hashedInTransaction).containsExactly(false);
		AppUser saved = users.findByUsername(address).orElseThrow();
		assertThat(encoder.matches("newpassword", saved.getPassword())).isTrue();
	}

	@Test
	void invalidResetTokenSkipsHashing() {
		assertThat(resets.reset("not-a-token", "newpassword")).isFalse();
		assertThat(hashedInTransaction).isEmpty();
	}

	private String verifiedUser() {
		AppUser user = new AppUser();
		user.setUsername("r" + System.nanoTime() + "@x.co");
		user.setPassword(encoder.encode("oldpassword"));
		user.setDisplayName("Test");
		user.setCreatedAt(LocalDateTime.now(clock));
		user = users.saveAndFlush(user);
		UserEmail email = new UserEmail();
		email.setUserId(user.getId());
		email.setVerifiedEmail(user.getUsername());
		emails.saveAndFlush(email);
		return user.getUsername();
	}

}
