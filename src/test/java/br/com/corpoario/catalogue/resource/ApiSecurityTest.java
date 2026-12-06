package br.com.corpoario.catalogue.resource;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Base64;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.logging.Handler;
import java.util.logging.LogRecord;
import java.util.logging.Logger;
import java.util.logging.SimpleFormatter;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import br.com.corpoario.catalogue.repository.CollageRepository;

import io.quarkus.test.common.QuarkusTestResource;
import io.quarkus.test.junit.QuarkusTest;
import io.restassured.response.ValidatableResponse;
import io.smallrye.jwt.build.Jwt;

import jakarta.inject.Inject;
import jakarta.transaction.Transactional;

import static io.restassured.RestAssured.given;
import static io.restassured.http.ContentType.JSON;
import static org.hamcrest.Matchers.allOf;
import static org.hamcrest.Matchers.emptyOrNullString;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.greaterThanOrEqualTo;
import static org.hamcrest.Matchers.hasItems;
import static org.hamcrest.Matchers.lessThan;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.nullValue;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import static br.com.corpoario.catalogue.resource.TestTokens.tokenWithGroups;
import static br.com.corpoario.catalogue.resource.TestTokens.validToken;

/** Attacks on the protected endpoint and checks that nothing sensitive is exposed. */
@QuarkusTest
@QuarkusTestResource(value = TestJwtKeys.class, restrictToAnnotatedClass = true)
@QuarkusTestResource(value = UsersStub.class, restrictToAnnotatedClass = true)
class ApiSecurityTest {
    private static final String COLLAGE = """
        {"title": "Modern Art", "price": 100.00, "imageUrl": "https://imageurl.com/art.png"}
        """;

    @Inject
    CollageRepository repository;

    private final List<LogRecord> logRecords = new CopyOnWriteArrayList<>();
    private Handler logHandler;

    @BeforeEach
    @Transactional
    void setUp() throws IOException {
        repository.deleteAll();
        UsersStub.reset();

        logRecords.clear();
        logHandler = new Handler() {
            @Override
            public void publish(LogRecord record) {
                logRecords.add(record);
            }

            @Override
            public void flush() {}

            @Override
            public void close() {}
        };
        Logger.getLogger("").addHandler(logHandler);
    }

    @AfterEach
    void removeLogHandler() {
        Logger.getLogger("").removeHandler(logHandler);
    }

    // Forged or altered tokens

    @Test
    void shouldRejectUnsignedToken() {
        String unsigned = encode("{\"alg\":\"none\",\"typ\":\"JWT\"}") + "." + encode(artistClaims()) + ".";

        postWithAuthorization("Bearer " + unsigned).statusCode(401);
        assertNoCollagePersisted();
    }

    @Test
    void shouldRejectTokenSignedWithHmacInsteadOfRsa() throws Exception {
        String signingInput = encode("{\"alg\":\"HS256\",\"typ\":\"JWT\"}") + "." + encode(artistClaims());
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec("any-secret".getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
        String signature = Base64.getUrlEncoder().withoutPadding()
            .encodeToString(mac.doFinal(signingInput.getBytes(StandardCharsets.UTF_8)));

        postWithAuthorization("Bearer " + signingInput + "." + signature).statusCode(401);
        assertNoCollagePersisted();
    }

    @Test
    void shouldRejectTokenWhosePayloadWasAlteredAfterSigning() {
        String[] customerToken = tokenWithGroups(Set.of("CUSTOMER")).split("\\.");
        String promoted = customerToken[0] + "." + encode(artistClaims()) + "." + customerToken[2];

        postWithAuthorization("Bearer " + promoted).statusCode(401);
        assertNoCollagePersisted();
    }

    @Test
    void shouldRejectTokenThatIsNotValidYet() {
        String token = Jwt.issuer("users")
            .subject(UUID.randomUUID().toString())
            .groups("ARTIST")
            .claim("nbf", System.currentTimeMillis() / 1000 + 3600)
            .expiresIn(Duration.ofHours(2))
            .sign();

        postWithAuthorization("Bearer " + token).statusCode(401);
        assertNoCollagePersisted();
    }

    // Credentials sent in a way the service does not accept

    @Test
    void shouldRejectNonBearerAuthorizationScheme() {
        postWithAuthorization("Basic " + encode("artist:password")).statusCode(401);
        assertNoCollagePersisted();
    }

    @Test
    void shouldRejectEmptyBearerToken() {
        postWithAuthorization("Bearer ").statusCode(401);
        assertNoCollagePersisted();
    }

    @Test
    void shouldIgnoreTokenSentInQueryStringOrCookie() {
        String token = validToken();

        given().contentType(JSON).body(COLLAGE)
            .cookie("access_token", token).cookie("Bearer", token)
        .when().post("/collages?access_token=" + token)
        .then().statusCode(401);
        assertNoCollagePersisted();
    }

    // Authorization must come from the signed groups claim and nothing else

    @Test
    void shouldNotTrustRoleClaimsOtherThanGroups() {
        String token = Jwt.issuer("users")
            .subject(UUID.randomUUID().toString())
            .claim("role", "ARTIST")
            .claim("roles", List.of("ARTIST"))
            .expiresIn(Duration.ofHours(1))
            .sign();

        postWithAuthorization("Bearer " + token).statusCode(403);
        assertNoCollagePersisted();
    }

    @Test
    void shouldMatchTheArtistRoleCaseSensitively() {
        postWithAuthorization("Bearer " + tokenWithGroups(Set.of("artist"))).statusCode(403);
        assertNoCollagePersisted();
    }

    @Test
    void shouldNotTrustARoleSentInTheRequestBody() {
        given().contentType(JSON)
            .auth().oauth2(tokenWithGroups(Set.of("CUSTOMER")))
            .body("""
                {"title": "Modern Art", "price": 100.00, "imageUrl": "https://imageurl.com/art.png",
                 "role": "ARTIST", "roles": ["ARTIST"]}
                """)
        .when().post("/collages")
        .then().statusCode(403);
        assertNoCollagePersisted();
    }

    @Test
    void shouldCheckTheRoleBeforeValidatingTheBody() {
        given().contentType(JSON)
            .auth().oauth2(tokenWithGroups(Set.of("CUSTOMER")))
            .body("{\"title\": \" \", \"price\": -1, \"imageUrl\": \"\"}")
        .when().post("/collages")
        .then().statusCode(403).body(emptyOrNullString());
    }

    @ParameterizedTest
    @ValueSource(strings = { "/collages", "/collages/00000000-0000-4000-8000-000000000000", "/artist-profile" })
    void shouldIgnoreAnInvalidTokenOnPublicEndpoints(String path) throws Exception {
        List<String> invalidTokens = List.of(
            "not-a-jwt",
            Jwt.issuer("users").subject(UUID.randomUUID().toString()).groups("ARTIST")
                .expiresIn(Duration.ofSeconds(-60)).sign(),
            Jwt.issuer("someone-else").subject(UUID.randomUUID().toString()).groups("ARTIST")
                .expiresIn(Duration.ofHours(1)).sign(),
            Jwt.issuer("users").subject(UUID.randomUUID().toString()).groups("ARTIST")
                .expiresIn(Duration.ofHours(1)).sign(TestJwtKeys.generateKeyPair().getPrivate()));

        for (String token : invalidTokens) {
            int withoutToken = given().when().get(path).statusCode();
            given().header("Authorization", "Bearer " + token)
                .when().get(path)
                .then().statusCode(withoutToken);
        }
    }

    @ParameterizedTest
    @ValueSource(strings = { "PUT", "PATCH", "DELETE" })
    void shouldNotExposeWritesOtherThanPost(String method) {
        String id = UUID.randomUUID().toString();

        for (String path : List.of("/collages", "/collages/" + id)) {
            given().when().request(method, path)
                .then().statusCode(allOf(greaterThanOrEqualTo(400), lessThan(500)));
            given().auth().oauth2(validToken()).when().request(method, path)
                .then().statusCode(allOf(greaterThanOrEqualTo(400), lessThan(500)));
        }
    }

    // Nothing sensitive in responses or logs

    @ParameterizedTest
    @ValueSource(ints = { 401, 403, 500 })
    void shouldNotEchoTheTokenOrLeakDetailsInErrorResponses(int usersStatus) {
        String token = validToken();
        UsersStub.respondWith(usersStatus);

        String body = postWithAuthorization("Bearer " + token).extract().asString();

        assertFalse(body.contains(token), "the response must not repeat the token");
        assertFalse(body.contains("Bearer"), "the response must not repeat the credential scheme");
        assertFalse(body.contains("Exception") || body.contains("\tat "), "the response must not expose a stack trace");
    }

    @Test
    void shouldNeverWriteTokensToTheLog() {
        List<String> tokens = List.of(
            validToken(),
            validToken(),
            validToken(),
            Jwt.issuer("users").subject(UUID.randomUUID().toString()).expiresIn(Duration.ofSeconds(-60)).sign(),
            Jwt.issuer("someone-else").subject(UUID.randomUUID().toString()).expiresIn(Duration.ofHours(1)).sign());
        int[] usersStatuses = { 401, 403, 500, 204, 204 };

        for (int i = 0; i < tokens.size(); i++) {
            UsersStub.respondWith(usersStatuses[i]);
            postWithAuthorization("Bearer " + tokens.get(i));
        }
        UsersStub.shutDown();
        String unreachable = validToken();
        postWithAuthorization("Bearer " + unreachable);
        postWithAuthorization("Bearer not-a-jwt");

        assertFalse(logRecords.isEmpty(), "the log handler captured nothing, so this test proves nothing");
        List<String> secrets = new java.util.ArrayList<>(tokens);
        secrets.add(unreachable);
        for (LogRecord record : logRecords) {
            String text = new SimpleFormatter().formatMessage(record) + " " + record.getThrown();
            for (String secret : secrets) {
                for (String part : secret.split("\\.")) {
                    assertFalse(text.contains(part), "a token fragment was logged: " + record.getLoggerName());
                }
            }
        }
    }

    // Contract

    @Test
    void shouldDocumentWhichEndpointsNeedAToken() {
        given().queryParam("format", "json")
        .when().get("/q/openapi")
        .then()
            .statusCode(200)
            .body("paths.'/collages'.post.security[0].bearerAuth", equalTo(List.of()))
            .body("paths.'/collages'.post.responses.keySet()", hasItems("401", "403", "503", "504"))
            .body("paths.'/collages'.get.security", nullValue());
    }

    private ValidatableResponse postWithAuthorization(String authorization) {
        return given().contentType(JSON)
            .header("Authorization", authorization)
            .body(COLLAGE)
            .when().post("/collages")
            .then();
    }

    private void assertNoCollagePersisted() {
        given()
        .when().get("/collages")
        .then()
            .statusCode(200)
            .body("size()", equalTo(0));
    }

    private static String artistClaims() {
        return "{\"iss\":\"users\",\"sub\":\"" + UUID.randomUUID() + "\",\"groups\":[\"ARTIST\"],\"exp\":"
            + (System.currentTimeMillis() / 1000 + 3600) + "}";
    }

    private static String encode(String value) {
        return Base64.getUrlEncoder().withoutPadding().encodeToString(value.getBytes(StandardCharsets.UTF_8));
    }
}
