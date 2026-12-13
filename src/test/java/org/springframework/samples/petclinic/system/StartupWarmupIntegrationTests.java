package org.springframework.samples.petclinic.system;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.atLeast;
import static org.mockito.Mockito.verify;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;

/**
 * Runs the warmup against the real application: the fake sign-in must get past CSRF and
 * reach the password hash, and nothing may be written.
 */
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT,
		properties = { "vetcore.scheduling.enabled=false", "server.servlet.session.cookie.secure=true" })
@ExtendWith(OutputCaptureExtension.class)
class StartupWarmupIntegrationTests {

	@Autowired
	StartupWarmup warmup;

	@Autowired
	JdbcTemplate jdbc;

	@MockitoSpyBean
	PasswordEncoder encoder;

	@LocalServerPort
	int port;

	@Test
	void signInReachesThePasswordHashAndNothingIsWritten(CapturedOutput output) {
		String before = counts();

		this.warmup.runForPort(this.port);

		assertThat(output).contains("pages 90/90, logins 15/15, steps 15/15 succeeded");
		verify(this.encoder, atLeast(15)).matches(any(), any());
		assertThat(counts()).isEqualTo(before);
	}

	private String counts() {
		return this.jdbc.queryForObject("select count(*) from users", Integer.class) + "/"
				+ this.jdbc.queryForObject("select count(*) from reservations", Integer.class) + "/"
				+ this.jdbc.queryForObject("select sum(reserved_count) from treatment_schedules", Integer.class);
	}

}
