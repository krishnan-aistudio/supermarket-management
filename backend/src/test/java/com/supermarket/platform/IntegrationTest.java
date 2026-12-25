package com.supermarket.platform;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import com.supermarket.platform.notification.DeliveryException;
import com.supermarket.platform.notification.OtpEmailSender;
import com.supermarket.platform.notification.OtpSmsSender;
import com.supermarket.platform.user.domain.Role;
import com.supermarket.platform.user.domain.RoleRepository;
import com.supermarket.platform.user.domain.User;
import com.supermarket.platform.user.domain.UserRepository;
import java.net.URI;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.BeforeEach;
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.postgresql.PostgreSQLContainer;

/**
 * Runs the whole application against real PostgreSQL and Redis. Only the SMS and email providers are replaced.
 * Tests share one database, so each uses its own fresh phone numbers instead of cleaning up.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(IntegrationTest.Infrastructure.class)
public abstract class IntegrationTest {

    protected static final String PASSWORD = "correct-horse-7";

    @TestConfiguration(proxyBeanMethods = false)
    static class Infrastructure {

        @Bean
        @ServiceConnection
        PostgreSQLContainer postgres() {
            return new PostgreSQLContainer("postgres:16-alpine");
        }

        @Bean
        @ServiceConnection(name = "redis")
        GenericContainer<?> redis() {
            return new GenericContainer<>("redis:7-alpine").withExposedPorts(6379);
        }

        @Bean
        FakeSms fakeSms() {
            return new FakeSms();
        }
    }

    public static class FakeSms implements OtpSmsSender {

        private final Map<String, String> lastCode = new ConcurrentHashMap<>();
        volatile boolean failing;

        @Override
        public void send(String phoneE164, String code) {
            if (failing) {
                throw new DeliveryException("provider down");
            }
            lastCode.put(phoneE164, code);
        }

        public void setFailing(boolean failing) {
            this.failing = failing;
        }
    }

    public record Reply(int status, JsonNode body, MockHttpServletResponse raw) {

        public String text(String pointer) {
            return body.at(pointer).asString();
        }

        public String code() {
            return text("/code");
        }

        public double number(String pointer) {
            return body.at(pointer).asDouble();
        }
    }

    private static final AtomicInteger NEXT_PHONE = new AtomicInteger(ThreadLocalRandom.current().nextInt(10_000_000));

    @Autowired
    protected MockMvc mvc;
    @Autowired
    protected ObjectMapper json;
    @Autowired
    protected FakeSms sms;
    @MockitoBean
    protected OtpEmailSender email;
    @Autowired
    protected JdbcTemplate jdbc;
    @Autowired
    private UserRepository users;
    @Autowired
    private RoleRepository roles;
    @Autowired
    private PasswordEncoder passwords;
    @Autowired
    private TransactionTemplate transaction;

    @BeforeEach
    void resetProviders() {
        sms.setFailing(false);
        Mockito.reset(email);
    }

    protected static String newPhone() {
        return "+9198%08d".formatted(NEXT_PHONE.getAndIncrement());
    }

    protected Reply call(HttpMethod method, String path, String token, Object body) {
        return callFrom("10.0.0.1", method, path, token, body);
    }

    protected Reply callFrom(String ip, HttpMethod method, String path, String token, Object body) {
        return callFrom(ip, method, path, token, body, Map.of());
    }

    protected Reply callFrom(String ip, HttpMethod method, String path, String token, Object body, Map<String, String> headers) {
        try {
            var builder = request(method, URI.create("/api/v1" + path)).with(r -> {
                r.setRemoteAddr(ip);
                return r;
            });
            headers.forEach(builder::header);
            if (token != null) {
                builder.header("Authorization", "Bearer " + token);
            }
            if (body != null) {
                builder.contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body));
            }
            MockHttpServletResponse response = mvc.perform(builder).andReturn().getResponse();
            boolean pdf = MediaType.APPLICATION_PDF_VALUE.equals(response.getContentType());
            return new Reply(response.getStatus(), pdf ? json.nullNode() : json.readTree(response.getContentAsString()), response);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    /** Uploads a file, with an optional JSON part next to it. */
    protected Reply upload(HttpMethod method, String path, String token, byte[] file, String jsonPart, Object part) {
        try {
            var builder = multipart(method, URI.create("/api/v1" + path)).file(new MockMultipartFile("file", "upload", null, file));
            if (jsonPart != null) {
                builder.file(new MockMultipartFile(jsonPart, "", "application/json", json.writeValueAsBytes(part)));
            }
            MockHttpServletResponse response = mvc.perform(builder.header("Authorization", "Bearer " + token)).andReturn().getResponse();
            return new Reply(response.getStatus(), json.readTree(response.getContentAsString()), response);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    protected Reply post(String path, String token, Object body) {
        return call(HttpMethod.POST, path, token, body);
    }

    protected Reply get(String path, String token) {
        return call(HttpMethod.GET, path, token, null);
    }

    protected Reply put(String path, String token, Object body) {
        return call(HttpMethod.PUT, path, token, body);
    }

    protected Reply delete(String path, String token) {
        return call(HttpMethod.DELETE, path, token, null);
    }

    protected String lastCode(String phone) {
        return sms.lastCode.get(phone);
    }

    protected static String wrong(String code) {
        return code.equals("000000") ? "111111" : "000000";
    }

    protected Reply verify(Reply challenge, String challengePointer, String code) {
        return post("/auth/verify-otp", null, Map.of("challengeId", challenge.text(challengePointer), "code", code));
    }

    /** Signs a phone in with a code, creating the customer if the number is new. */
    protected Reply signInWithOtp(String phone) {
        Reply challenge = post("/auth/request-otp", null, Map.of("phone", phone));
        return verify(challenge, "/challengeId", lastCode(phone));
    }

    protected String customerToken() {
        return signInWithOtp(newPhone()).text("/accessToken");
    }

    protected UUID createUser(String phone, String... roleCodes) {
        return transaction.execute(status -> {
            User user = new User(phone, "Test " + String.join(" ", roleCodes));
            user.setPasswordHash(passwords.encode(PASSWORD));
            user.getRoles().addAll(roles.findByCodeIn(List.of(roleCodes)));
            return users.save(user).getId();
        });
    }

    /** Creates a staff member with this role and signs them in through the real login, second step included. */
    protected Reply signInStaff(String role) {
        String phone = newPhone();
        createUser(phone, role);
        return signInWithPassword(phone);
    }

    protected Reply signInWithPassword(String phone) {
        Reply login = post("/auth/login", null, Map.of("identifier", phone, "password", PASSWORD));
        if (login.text("/status").equals("OTP_REQUIRED")) {
            return verify(login, "/challenge/challengeId", lastCode(phone));
        }
        return new Reply(login.status(), login.body().get("tokens"), login.raw());
    }

    protected String adminToken() {
        return signInStaff(Role.ADMIN).text("/accessToken");
    }
}
