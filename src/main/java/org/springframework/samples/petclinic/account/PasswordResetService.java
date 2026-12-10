package org.springframework.samples.petclinic.account;

import java.time.Clock;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.Map;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.samples.petclinic.mail.*;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.session.FindByIndexNameSessionRepository;
import org.springframework.session.Session;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

@Service
public class PasswordResetService {

	private final UserEmailRepository emails;

	private final AppUserRepository users;

	private final AccountTokenService tokens;

	private final AccountTokenRepository tokenRows;

	private final MailComposer composer;

	private final MailOutboxService outbox;

	private final MailProperties properties;

	private final PasswordEncoder encoder;

	private final ObjectProvider<FindByIndexNameSessionRepository<? extends Session>> sessionsProvider;

	private final Clock clock;

	private final TransactionTemplate transactions;

	public PasswordResetService(UserEmailRepository emails, AppUserRepository users, AccountTokenService tokens,
			AccountTokenRepository tokenRows, MailComposer composer, MailOutboxService outbox,
			MailProperties properties, PasswordEncoder encoder,
			ObjectProvider<FindByIndexNameSessionRepository<? extends Session>> sessionsProvider, Clock clock,
			PlatformTransactionManager manager) {
		this.emails = emails;
		this.users = users;
		this.tokens = tokens;
		this.tokenRows = tokenRows;
		this.composer = composer;
		this.outbox = outbox;
		this.properties = properties;
		this.encoder = encoder;
		this.sessionsProvider = sessionsProvider;
		this.clock = clock;
		this.transactions = new TransactionTemplate(manager);
	}

	@Transactional
	public void requestReset(String rawEmail) {
		if (EmailAddresses.hasControlCharacters(rawEmail))
			return;
		String email = EmailAddresses.normalize(rawEmail);
		if (!EmailAddresses.isValid(email))
			return;
		this.emails.findByVerifiedEmail(email).ifPresent(row -> {
			AppUser user = this.users.findByIdForUpdate(row.getUserId()).orElseThrow();
			if (!user.getUsername().equals(email))
				return;
			if (this.emails.findByVerifiedEmail(email)
				.filter(current -> current.getUserId().equals(user.getId()))
				.isEmpty())
				return;
			if (this.tokens.issuedSince(row.getUserId(), TokenPurpose.RESET_PASSWORD,
					LocalDateTime.now(this.clock).minusHours(1)) >= 3)
				return;
			String raw = this.tokens.issue(user, TokenPurpose.RESET_PASSWORD, email, Duration.ofMinutes(30));
			String link = this.properties.baseUrl() + "/password/reset?token=" + raw;
			this.outbox.enqueue(MailKind.RESET_PASSWORD, email,
					this.composer.compose(MailKind.RESET_PASSWORD, Map.of("link", link)));
		});
	}

	/**
	 * Hashes the new password outside the transaction. Inside it the hash would run while
	 * holding both a pooled DB connection and the user's row lock ({@code FOR UPDATE}).
	 * The token is checked once before hashing so invalid links never spend CPU on
	 * BCrypt, and checked again under the lock because it may be consumed in between.
	 */
	public boolean reset(String raw, String password) {
		if (password == null || password.length() < 8 || password.length() > 64)
			return false;
		if (this.tokens.findValid(raw, TokenPurpose.RESET_PASSWORD).isEmpty())
			return false;
		String encoded = this.encoder.encode(password);
		return Boolean.TRUE.equals(this.transactions.execute(status -> apply(raw, encoded)));
	}

	private boolean apply(String raw, String encoded) {
		var candidate = this.tokens.findValid(raw, TokenPurpose.RESET_PASSWORD);
		if (candidate.isEmpty())
			return false;
		AppUser user = this.users.findByIdForUpdate(candidate.get().getUserId()).orElseThrow();
		var token = this.tokens.consume(raw, TokenPurpose.RESET_PASSWORD);
		if (token.isEmpty())
			return false;
		user.setPassword(encoded);
		this.users.save(user);
		this.tokenRows.invalidateUnused(user.getId(), TokenPurpose.RESET_PASSWORD, LocalDateTime.now(this.clock));
		FindByIndexNameSessionRepository<? extends Session> sessions = this.sessionsProvider.getIfAvailable();
		if (sessions != null) {
			sessions.findByPrincipalName(user.getUsername()).keySet().forEach(sessions::deleteById);
		}
		return true;
	}

	public boolean valid(String raw) {
		return this.tokens.findValid(raw, TokenPurpose.RESET_PASSWORD).isPresent();
	}

}
