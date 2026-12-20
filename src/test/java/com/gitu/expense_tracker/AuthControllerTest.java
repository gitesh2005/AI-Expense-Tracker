package com.gitu.expense_tracker;

import com.gitu.expense_tracker.controller.AuthController;
import com.gitu.expense_tracker.dto.LoginRequest;
import com.gitu.expense_tracker.dto.RegisterRequest;
import com.gitu.expense_tracker.entity.User;
import com.gitu.expense_tracker.exception.GlobalExceptionHandler;
import com.gitu.expense_tracker.repository.UserRepository;
import com.gitu.expense_tracker.security.ApiRateLimits;
import com.gitu.expense_tracker.security.BrowserSessions;
import com.gitu.expense_tracker.security.JwtService;
import com.gitu.expense_tracker.service.AuthService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import tools.jackson.databind.ObjectMapper;

import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.matches;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class AuthControllerTest {

    private static final String EMAIL = "person@example.test";
    private static final String PASSWORD = "synthetic-example-password";
    private static final String TOKEN = "synthetic-test-token";

    private final UserRepository repository = mock(UserRepository.class);
    private final JwtService jwtService = mock(JwtService.class);
    private final BrowserSessions sessions = mock(BrowserSessions.class);
    private final BCryptPasswordEncoder encoder = spy(new BCryptPasswordEncoder(10));
    private final ObjectMapper json = new ObjectMapper();
    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.standaloneSetup(new AuthController(new AuthService(repository, encoder, jwtService,
                        new ApiRateLimits(), sessions, mock(com.gitu.expense_tracker.service.AccountSecurityService.class)), sessions))
                .setControllerAdvice(new GlobalExceptionHandler())
                .build();
    }

    @Test
    void registrationAccepts72Utf8BytesAndStoresOnlyBCryptHash() throws Exception {
        String password = "é".repeat(36);
        when(repository.save(any(User.class))).thenAnswer(invocation -> {
            User user = invocation.getArgument(0);
            assertTrue(user.getPasswordHash().startsWith("$2a$10$"));
            assertTrue(encoder.matches(password, user.getPasswordHash()));
            user.setId("user-id");
            return user;
        });
        mvc.perform(credentials("register", "Person@Example.Test", password))
                .andExpect(status().isAccepted())
                .andExpect(content().string(""));
    }

    @Test
    void rejectsRegistrationBeyondBCryptByteLimitWithoutWriting() throws Exception {
        mvc.perform(credentials("register", EMAIL, "é".repeat(36) + "x"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Password must be valid Unicode and at most 72 UTF-8 bytes"));
        verifyNoInteractions(repository, jwtService);
    }

    @Test
    void registrationRejectsShortPasswordsAndInvalidEmails() throws Exception {
        mvc.perform(credentials("register", "invalid-address", "short"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors.email").exists())
                .andExpect(jsonPath("$.fieldErrors.password").exists());
        verifyNoInteractions(repository, jwtService);
    }

    @Test
    void newAndDuplicateRegistrationsUseSameResponse() throws Exception {
        when(repository.save(any(User.class))).thenAnswer(invocation -> invocation.getArgument(0))
                .thenThrow(new DuplicateKeyException("internal test detail"));

        for (int attempt = 0; attempt < 2; attempt++) {
            mvc.perform(credentials("register", EMAIL, PASSWORD))
                    .andExpect(status().isAccepted())
                    .andExpect(content().string(""));
        }
        verifyNoInteractions(jwtService);
    }

    @Test
    void loginAcceptsExistingBCryptHashAndNormalizesEmail() throws Exception {
        User user = new User();
        user.setId("user-id");
        user.setEmail(EMAIL);
        user.setPasswordHash(new BCryptPasswordEncoder(BCryptPasswordEncoder.BCryptVersion.$2B, 8).encode(PASSWORD));
        when(repository.findByEmail(EMAIL)).thenReturn(Optional.of(user));
        when(sessions.open("user-id")).thenReturn(new BrowserSessions.Issued("test-session", "user-id", "",
                java.time.Duration.ofMinutes(15)));
        when(jwtService.generateToken("user-id", "test-session")).thenReturn(TOKEN);

        mvc.perform(credentials("login", "PERSON@example.test", PASSWORD))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.token").value(TOKEN))
                .andExpect(jsonPath("$.user.email").value(EMAIL))
                .andExpect(jsonPath("$.user.passwordHash").doesNotExist());
    }

    @Test
    void missingAccountAndWrongPasswordUseBCryptAndReturnTheSameFailure() throws Exception {
        User user = new User();
        user.setPasswordHash(new BCryptPasswordEncoder(10).encode(PASSWORD));
        when(repository.findByEmail(EMAIL)).thenReturn(Optional.of(user)).thenReturn(Optional.empty());

        for (int attempt = 0; attempt < 2; attempt++) {
            mvc.perform(credentials("login", EMAIL, "wrong-password"))
                    .andExpect(status().isUnauthorized())
                    .andExpect(jsonPath("$.message").value("Invalid email or password"));
        }
        verify(encoder).matches("wrong-password", user.getPasswordHash());
        verify(encoder, times(2)).matches(eq("wrong-password"), matches("^\\$2a\\$10\\$.*"));
        verifyNoInteractions(jwtService);
    }

    @Test
    void loginRejectsOversizedPasswordsBeforeLookingUpAccount() throws Exception {
        mvc.perform(credentials("login", EMAIL, "é".repeat(37)))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.message").value("Invalid email or password"));
        verifyNoInteractions(repository, jwtService);
    }

    @Test
    void credentialsAndPasswordHashesAreExcludedFromSerializationAndDebugStrings() {
        LoginRequest login = new LoginRequest(EMAIL, PASSWORD);
        RegisterRequest register = new RegisterRequest(EMAIL, PASSWORD);
        User user = new User();
        user.setPasswordHash("synthetic-hash");
        assertFalse(json.writeValueAsString(login).contains("password"));
        assertFalse(json.writeValueAsString(register).contains("password"));
        assertFalse(json.writeValueAsString(user).contains("passwordHash"));
        assertFalse(login.toString().contains(PASSWORD));
        assertFalse(register.toString().contains(PASSWORD));
        assertFalse(user.toString().contains(user.getPasswordHash()));
    }

    private MockHttpServletRequestBuilder credentials(String endpoint, String email, String password) {
        return post("/api/auth/" + endpoint)
                .contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("email", email, "password", password)));
    }
}
