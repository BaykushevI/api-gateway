package dev.lifestyle.gateway;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.interfaces.RSAPrivateKey;
import java.security.interfaces.RSAPublicKey;
import java.time.Instant;
import java.util.Date;
import java.util.concurrent.atomic.AtomicReference;

import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/** Real RS256 tokens through the real gateway to a stand-in identity-service that records what reached it. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class GatewayTest {

	static final String ISSUER = "http://auth.test/application/o/platform-web/";
	static final String AUDIENCE = "platform-web";
	static final KeyPair KEYS = rsaKeys();
	static final AtomicReference<String> REACHED = new AtomicReference<>();

	@DynamicPropertySource
	static void servers(DynamicPropertyRegistry registry) throws Exception {
		byte[] jwks = new JWKSet(new RSAKey.Builder((RSAPublicKey) KEYS.getPublic()).keyID("test").build()).toString().getBytes();
		HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
		server.createContext("/jwks", exchange -> {
			exchange.sendResponseHeaders(200, jwks.length);
			exchange.getResponseBody().write(jwks);
			exchange.close();
		});
		// Stand-in for identity-service: records the path and Authorization header it received.
		server.createContext("/me", exchange -> {
			REACHED.set(exchange.getRequestURI().getPath() + " " + exchange.getRequestHeaders().getFirst("Authorization"));
			exchange.sendResponseHeaders(200, -1);
			exchange.close();
		});
		// Stand-in for food-service: the same recording, under its own path.
		server.createContext("/shopping", exchange -> {
			REACHED.set(exchange.getRequestURI().getPath() + " " + exchange.getRequestHeaders().getFirst("Authorization"));
			exchange.sendResponseHeaders(200, -1);
			exchange.close();
		});
		// Stand-ins for travel-service and notification-service.
		for (String path : new String[] { "/goals", "/cards" }) {
			server.createContext(path, exchange -> {
				REACHED.set(exchange.getRequestURI().getPath() + " " + exchange.getRequestHeaders().getFirst("Authorization"));
				exchange.sendResponseHeaders(200, -1);
				exchange.close();
			});
		}
		// Stand-in for finance-service.
		server.createContext("/expenses", exchange -> {
			REACHED.set(exchange.getRequestURI().getPath() + " " + exchange.getRequestHeaders().getFirst("Authorization"));
			exchange.sendResponseHeaders(200, -1);
			exchange.close();
		});
		server.start();
		String base = "http://127.0.0.1:" + server.getAddress().getPort();
		registry.add("spring.security.oauth2.resourceserver.jwt.jwk-set-uri", () -> base + "/jwks");
		registry.add("spring.security.oauth2.resourceserver.jwt.issuer-uri", () -> ISSUER);
		registry.add("spring.security.oauth2.resourceserver.jwt.audiences", () -> AUDIENCE);
		registry.add("IDENTITY_SERVICE_URI", () -> base);
		registry.add("FOOD_SERVICE_URI", () -> base);
		registry.add("FINANCE_SERVICE_URI", () -> base);
		registry.add("TRAVEL_SERVICE_URI", () -> base);
		registry.add("NOTIFICATION_SERVICE_URI", () -> base);
	}

	@LocalServerPort
	int port;

	final HttpClient http = HttpClient.newHttpClient();

	@BeforeEach
	void reset() {
		REACHED.set(null);
	}

	@Test
	void validTokenIsRoutedWithTheTokenUnchanged() throws Exception {
		String token = token(ISSUER, AUDIENCE, Instant.now().plusSeconds(60));
		assertThat(get("/api/identity/me", token)).isEqualTo(200);
		assertThat(REACHED.get()).isEqualTo("/me Bearer " + token);
	}

	@Test
	void foodRouteStripsTheApiPrefixToo() throws Exception {
		String token = token(ISSUER, AUDIENCE, Instant.now().plusSeconds(60));
		assertThat(get("/api/food/shopping", token)).isEqualTo(200);
		assertThat(REACHED.get()).isEqualTo("/shopping Bearer " + token);
		REACHED.set(null);
		assertThat(get("/api/food/shopping", null)).isEqualTo(401);
		assertThat(REACHED.get()).isNull();
	}

	@Test
	void financeRouteStripsTheApiPrefixToo() throws Exception {
		String token = token(ISSUER, AUDIENCE, Instant.now().plusSeconds(60));
		assertThat(get("/api/finance/expenses", token)).isEqualTo(200);
		assertThat(REACHED.get()).isEqualTo("/expenses Bearer " + token);
		REACHED.set(null);
		assertThat(get("/api/finance/expenses", null)).isEqualTo(401);
		assertThat(REACHED.get()).isNull();
	}

	@Test
	void travelAndNotificationRoutesStripTheApiPrefixToo() throws Exception {
		String token = token(ISSUER, AUDIENCE, Instant.now().plusSeconds(60));
		assertThat(get("/api/travel/goals", token)).isEqualTo(200);
		assertThat(REACHED.get()).isEqualTo("/goals Bearer " + token);
		assertThat(get("/api/notifications/cards", token)).isEqualTo(200);
		assertThat(REACHED.get()).isEqualTo("/cards Bearer " + token);
		REACHED.set(null);
		assertThat(get("/api/travel/goals", null)).isEqualTo(401);
		assertThat(REACHED.get()).isNull();
	}

	@Test
	void badTokensAreRejectedBeforeRouting() throws Exception {
		Instant later = Instant.now().plusSeconds(60);
		assertThat(get("/api/identity/me", null)).isEqualTo(401);
		for (String bad : new String[] {
				token("http://evil.test/", AUDIENCE, later),
				token(ISSUER, "another-client", later),
				token(ISSUER, AUDIENCE, Instant.now().minusSeconds(120)),
				idToken() }) {
			assertThat(get("/api/identity/me", bad)).isEqualTo(401);
		}
		assertThat(REACHED.get()).isNull();
	}

	@Test
	void unknownPathsAreNotRouted() throws Exception {
		assertThat(get("/me", token(ISSUER, AUDIENCE, Instant.now().plusSeconds(60)))).isEqualTo(404);
		assertThat(REACHED.get()).isNull();
	}

	@Test
	void healthNeedsNoToken() throws Exception {
		assertThat(get("/actuator/health/readiness", null)).isEqualTo(200);
	}

	int get(String path, String token) throws Exception {
		var request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path));
		if (token != null) {
			request.header("Authorization", "Bearer " + token);
		}
		return http.send(request.build(), HttpResponse.BodyHandlers.discarding()).statusCode();
	}

	static String token(String issuer, String audience, Instant expires) throws Exception {
		return sign(claims(issuer, audience, expires).claim("scope", "openid profile email").build());
	}

	/** Same issuer, audience and key as an access token, but no `scope` — what Authentik's ID token looks like. */
	static String idToken() throws Exception {
		return sign(claims(ISSUER, AUDIENCE, Instant.now().plusSeconds(60)).build());
	}

	static JWTClaimsSet.Builder claims(String issuer, String audience, Instant expires) {
		return new JWTClaimsSet.Builder().issuer(issuer).audience(audience).subject("someone")
			.issueTime(new Date()).expirationTime(Date.from(expires));
	}

	static String sign(JWTClaimsSet claims) throws Exception {
		var jwt = new SignedJWT(new JWSHeader.Builder(JWSAlgorithm.RS256).keyID("test").build(), claims);
		jwt.sign(new RSASSASigner((RSAPrivateKey) KEYS.getPrivate()));
		return jwt.serialize();
	}

	static KeyPair rsaKeys() {
		try {
			KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
			generator.initialize(2048);
			return generator.generateKeyPair();
		}
		catch (Exception e) {
			throw new IllegalStateException(e);
		}
	}

}
