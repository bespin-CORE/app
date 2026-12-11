package org.springframework.samples.petclinic.account;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.security.crypto.password.PasswordEncoder;

/**
 * New hashes use the configured cost, and hashes made at the old cost of 10 still verify.
 */
class PasswordEncoderStrengthTests {

	private static final String COST_10_HASH = "$2a$10$COjn3KqiIk5tmEvIqUIP5OJ4UXN6BsQJslrN1HXUNCNy7eV0X5u.m";

	private final PasswordEncoder encoder = new SecurityConfig().passwordEncoder(8);

	@Test
	void newHashesUseCostEight() {
		String hash = this.encoder.encode("LoadTest1234!");
		assertThat(hash).startsWith("$2a$08$");
		assertThat(this.encoder.matches("LoadTest1234!", hash)).isTrue();
	}

	@Test
	void hashesMadeAtCostTenStillVerify() {
		assertThat(this.encoder.matches("LoadTest1234!", COST_10_HASH)).isTrue();
		assertThat(this.encoder.matches("wrong-password", COST_10_HASH)).isFalse();
	}

}
