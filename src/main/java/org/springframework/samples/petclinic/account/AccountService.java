package org.springframework.samples.petclinic.account;

import java.time.Clock;
import java.time.LocalDateTime;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

@Service
public class AccountService {

	private final AppUserRepository users;

	private final PasswordEncoder encoder;

	private final Clock clock;

	private final UserEmailService emails;

	private final TransactionTemplate transactions;

	public AccountService(AppUserRepository users, PasswordEncoder encoder, Clock clock, UserEmailService emails,
			PlatformTransactionManager manager) {
		this.users = users;
		this.encoder = encoder;
		this.clock = clock;
		this.emails = emails;
		this.transactions = new TransactionTemplate(manager);
	}

	/**
	 * Hashes the password before the transaction opens. A BCrypt hash costs tens of
	 * milliseconds of CPU, and an open transaction holds a pooled DB connection for that
	 * whole time, so hashing inside it shrinks the effective Hikari pool under signup
	 * load.
	 */
	public AppUser register(SignupForm form) {
		String encoded = this.encoder.encode(form.getPassword());
		return this.transactions.execute(status -> {
			AppUser user = new AppUser();
			user.setUsername(form.getUsername());
			user.setPassword(encoded);
			user.setDisplayName(form.getDisplayName());
			user.setCreatedAt(LocalDateTime.now(this.clock));
			try {
				this.users.saveAndFlush(user);
			}
			catch (DataIntegrityViolationException ex) {
				throw new DuplicateUsernameException(ex);
			}
			this.emails.requestVerification(user, user.getUsername());
			return user;
		});
	}

	public static class DuplicateUsernameException extends RuntimeException {

		public DuplicateUsernameException(Throwable cause) {
			super(cause);
		}

	}

}
