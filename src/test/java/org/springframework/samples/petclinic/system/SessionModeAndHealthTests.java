package org.springframework.samples.petclinic.system;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.DatabaseMetaData;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.util.ArrayList;
import java.util.List;

import javax.sql.DataSource;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.health.contributor.Health;
import org.springframework.boot.health.contributor.Status;
import org.springframework.boot.restclient.RestTemplateBuilder;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.web.server.LocalManagementPort;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.data.redis.connection.RedisConnection;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.samples.petclinic.PetClinicApplication;
import org.springframework.web.client.RestTemplate;

@SpringBootTest(classes = PetClinicApplication.class, webEnvironment = WebEnvironment.RANDOM_PORT,
		properties = { "management.server.port=0", "vetcore.session.mode=jdbc" })
class SessionModeAndHealthTests {

	@LocalServerPort
	int port;

	@LocalManagementPort
	int managementPort;

	@Autowired
	private RestTemplateBuilder builder;

	@Test
	void interimJdbcModeExposesDrHealthAndSeparatedManagementProbes() {
		RestTemplate appClient = this.builder.baseUri("http://localhost:" + this.port).build();
		ResponseEntity<String> drHealth = appClient.getForEntity("/dr-health", String.class);
		assertThat(drHealth.getStatusCode()).isEqualTo(HttpStatus.OK);
		assertThat(drHealth.getBody()).contains("UP");

		RestTemplate mgmtClient = this.builder.baseUri("http://localhost:" + this.managementPort).build();
		ResponseEntity<String> readiness = mgmtClient.getForEntity("/actuator/health/readiness", String.class);
		assertThat(readiness.getStatusCode()).isEqualTo(HttpStatus.OK);
		assertThat(readiness.getBody()).contains("UP");
	}

	@Test
	void forwardedHttpsHeadersProduceHttpsRedirectAndSecureSessionCookie() throws Exception {
		List<String> httpsHeaders = sendRawGet("/reservations", "bespin-core.cloud", "https", "443");
		assertThat(httpsHeaders).anyMatch(line -> line.equalsIgnoreCase("Location: https://bespin-core.cloud/login"));
		assertThat(httpsHeaders)
			.anyMatch(line -> line.toLowerCase().startsWith("set-cookie: session=") && line.contains("Secure"));

		List<String> httpHeaders = sendRawGet("/reservations", "bespin-core.cloud", "http", "80");
		assertThat(httpHeaders)
			.anyMatch(line -> line.toLowerCase().startsWith("set-cookie: session=") && !line.contains("Secure"));
	}

	private List<String> sendRawGet(String path, String host, String forwardedProto, String forwardedPort)
			throws Exception {
		try (Socket socket = new Socket("localhost", this.port)) {
			OutputStream out = socket.getOutputStream();
			String req = "GET " + path + " HTTP/1.1\r\n" + "Host: " + host + "\r\n" + "X-Forwarded-Proto: "
					+ forwardedProto + "\r\n" + "X-Forwarded-Port: " + forwardedPort + "\r\n"
					+ "Connection: close\r\n\r\n";
			out.write(req.getBytes(StandardCharsets.US_ASCII));
			out.flush();

			BufferedReader reader = new BufferedReader(
					new InputStreamReader(socket.getInputStream(), StandardCharsets.US_ASCII));
			List<String> headers = new ArrayList<>();
			String line;
			while ((line = reader.readLine()) != null && !line.isEmpty()) {
				headers.add(line);
			}
			return headers;
		}
	}

	@Test
	void valkeyModeWithoutHostFailsFastOnStartup() {
		assertThatThrownBy(() -> new SpringApplicationBuilder(PetClinicApplication.class).web(WebApplicationType.NONE)
			.run("--vetcore.session.mode=valkey", "--VALKEY_HOST=", "--spring.docker.compose.enabled=false"))
			.isInstanceOf(IllegalStateException.class)
			.hasMessageContaining("VALKEY_HOST");
	}

	@Test
	void valkeyValidatorSucceedsOnlyWhenPingReturnsPong() {
		RedisConnection connection = mock(RedisConnection.class);
		when(connection.ping()).thenReturn("PONG");
		RedisConnectionFactory factory = mock(RedisConnectionFactory.class);
		when(factory.getConnection()).thenReturn(connection);

		ValkeySessionValidator validator = new ValkeySessionValidator("valkey.internal",
				new StaticObjectProvider<>(factory));
		validator.afterSingletonsInstantiated();

		when(connection.ping()).thenThrow(new RuntimeException("connection refused"));
		assertThatThrownBy(validator::afterSingletonsInstantiated).isInstanceOf(IllegalStateException.class)
			.hasMessageContaining("Failed to connect to Valkey");
	}

	@Test
	void jdbcModeStartsCleanlyForGcpProfile() {
		try (var ctx = new SpringApplicationBuilder(PetClinicApplication.class).web(WebApplicationType.SERVLET)
			.run("--spring.profiles.active=gcp-prod", "--database=h2", "--spring.datasource.url=jdbc:h2:mem:gcp-test",
					"--spring.datasource.username=sa", "--spring.datasource.password=", "--spring.sql.init.mode=always",
					"--server.port=0", "--management.server.port=0", "--spring.docker.compose.enabled=false")) {
			assertThat(ctx.getEnvironment().getProperty("vetcore.session.mode")).isEqualTo("jdbc");
			assertThat(ctx.getBeansOfType(org.springframework.session.jdbc.JdbcIndexedSessionRepository.class))
				.hasSize(1);
			assertThat(ctx.getEnvironment().getProperty("spring.cache.type")).isEqualTo("none");
			assertThat(ctx.getEnvironment().getProperty("vetcore.scheduling.enabled")).isEqualTo("true");
			assertThat(ctx.getEnvironment().getProperty("server.servlet.session.cookie.secure")).isEqualTo("true");
			assertThat(ctx.getBean(org.springframework.samples.petclinic.account.PasswordResetService.class))
				.isNotNull();
		}
	}

	@Test
	void dbWritableHealthIndicatorChecksMySqlGlobalReadOnly() throws Exception {
		assertThat(probeMySqlReadOnly(0).getStatus()).isEqualTo(Status.UP);
		assertThat(probeMySqlReadOnly(1).getStatus()).isEqualTo(Status.DOWN);
	}

	private static Health probeMySqlReadOnly(int writableFlagResult) throws Exception {
		ResultSet rs = mock(ResultSet.class);
		when(rs.next()).thenReturn(true);
		when(rs.getInt(1)).thenReturn(writableFlagResult == 0 ? 1 : 0);

		PreparedStatement stmt = mock(PreparedStatement.class);
		when(stmt.executeQuery()).thenReturn(rs);

		DatabaseMetaData meta = mock(DatabaseMetaData.class);
		when(meta.getDatabaseProductName()).thenReturn("MySQL");

		Connection conn = mock(Connection.class);
		when(conn.getMetaData()).thenReturn(meta);
		when(conn.prepareStatement("SELECT @@global.read_only = 0")).thenReturn(stmt);

		DataSource ds = mock(DataSource.class);
		when(ds.getConnection()).thenReturn(conn);

		return new DbWritableHealthIndicator(new StaticObjectProvider<>(ds)).health();
	}

	@Test
	void valkeyModeEnablesRedisCacheAndIndexedSession() {
		var env = new org.springframework.mock.env.MockEnvironment().withProperty("vetcore.session.mode", "valkey")
			.withProperty("spring.data.redis.host", "valkey.internal");
		new SessionModeEnvironmentPostProcessor().postProcessEnvironment(env,
				new SpringApplicationBuilder(PetClinicApplication.class).application());

		assertThat(env.getProperty("spring.cache.type")).isEqualTo("redis");
		assertThat(env.getProperty("spring.session.data.redis.repository-type")).isEqualTo("indexed");
		assertThat(env.getProperty("spring.session.data.redis.configure-action")).isEqualTo("none");
		assertThat(env.getProperty("management.endpoint.health.group.readiness.include"))
			.isEqualTo("readinessState,dbConnectivity,redis");
	}

	@Test
	void cacheErrorHandlerSwallowsExceptionsForDbFallback() {
		org.springframework.cache.Cache cache = mock(org.springframework.cache.Cache.class);
		when(cache.getName()).thenReturn("vets");
		var handler = new CacheConfiguration().errorHandler();

		handler.handleCacheGetError(new RuntimeException("valkey down"), cache, "all");
		handler.handleCachePutError(new RuntimeException("valkey down"), cache, "all", "v");
		handler.handleCacheEvictError(new RuntimeException("valkey down"), cache, "all");
		handler.handleCacheClearError(new RuntimeException("valkey down"), cache);
	}

	private static final class StaticObjectProvider<T> implements org.springframework.beans.factory.ObjectProvider<T> {

		private final T instance;

		private StaticObjectProvider(T instance) {
			this.instance = instance;
		}

		@Override
		public T getObject() {
			return this.instance;
		}

		@Override
		public T getIfAvailable() {
			return this.instance;
		}

		@Override
		public T getIfUnique() {
			return this.instance;
		}

	}

}
