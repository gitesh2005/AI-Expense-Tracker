package com.gitu.expense_tracker;

import com.gitu.expense_tracker.entity.User;
import com.gitu.expense_tracker.repository.ExpenseRepository;
import com.gitu.expense_tracker.repository.UserRepository;
import com.gitu.expense_tracker.security.JwtService;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import jakarta.servlet.Filter;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpHeaders;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.util.Optional;
import java.util.Date;
import java.nio.charset.StandardCharsets;
import java.time.Instant;

import static org.hamcrest.Matchers.containsString;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@IsolatedSecurityTest
class JwtAuthenticationTest {

    private static final String USER_ID = "test-user";
    private static final String EXPENSES = "/api/expenses";

    @Autowired
    private WebApplicationContext context;
    @Autowired
    @Qualifier("springSecurityFilterChain")
    private Filter securityFilterChain;
    @Autowired
    private JwtService jwtService;
    @MockitoBean
    private UserRepository users;
    @MockitoBean
    private ExpenseRepository expenses;
    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context).addFilters(securityFilterChain).build();
    }

    @Test
    void authorizesVerifiedSubjectOnceAndUsesItForOwnerLookup() throws Exception {
        User user = new User();
        user.setId(USER_ID);
        user.setEmail("person@example.test");
        when(users.findById(USER_ID)).thenReturn(Optional.of(user));
        when(expenses.findAllByOwnerId(eq(USER_ID), any(Pageable.class))).thenReturn(Page.empty());

        mvc.perform(get(EXPENSES).header(HttpHeaders.AUTHORIZATION, "bearer " + jwtService.generateToken(USER_ID)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$").isArray());
        verify(users).findById(USER_ID);
        verify(expenses).findAllByOwnerId(eq(USER_ID), any(Pageable.class));
    }

    @Test
    void rejectsMissingAndMalformedCredentialsWithoutDatabaseAccess() throws Exception {
        mvc.perform(get(EXPENSES))
                .andExpect(status().isUnauthorized())
                .andExpect(header().string(HttpHeaders.WWW_AUTHENTICATE, "Bearer"));
        mvc.perform(get(EXPENSES).header(HttpHeaders.AUTHORIZATION, "Bearer malformed"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.message").value("Authentication is required"));
        verifyNoInteractions(users, expenses);
    }

    @Test
    void rejectsExpiredAndUnsupportedAlgorithmTokensAtTheHttpBoundary() throws Exception {
        Instant now = Instant.now();
        var fixtureKey = Keys.hmacShaKeyFor(IsolatedSecurityTest.JWT_FIXTURE.getBytes(StandardCharsets.UTF_8));
        String expired = Jwts.builder().subject(USER_ID).issuer("ai-expense-tracker")
                .audience().add("ai-expense-tracker-api").and()
                .issuedAt(Date.from(now.minusSeconds(120))).expiration(Date.from(now.minusSeconds(60)))
                .signWith(fixtureKey).compact();
        String differentAlgorithm = new JwtService("a".repeat(48), 3600).generateToken(USER_ID);
        for (String token : new String[] {expired, differentAlgorithm}) {
            mvc.perform(get(EXPENSES).header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                    .andExpect(status().isUnauthorized())
                    .andExpect(header().string(HttpHeaders.WWW_AUTHENTICATE, "Bearer"))
                    .andExpect(jsonPath("$.message").value("Authentication is required"));
        }
        verifyNoInteractions(users, expenses);
    }

    @Test
    void rejectsAmbiguousAuthorizationHeaders() throws Exception {
        mvc.perform(get(EXPENSES).header(HttpHeaders.AUTHORIZATION,
                        "Bearer " + jwtService.generateToken(USER_ID), "Bearer malformed"))
                .andExpect(status().isUnauthorized());
        verifyNoInteractions(users, expenses);
    }

    @Test
    void rejectsValidTokenForRemovedAccount() throws Exception {
        when(users.findById(USER_ID)).thenReturn(Optional.empty());
        mvc.perform(get(EXPENSES).header(HttpHeaders.AUTHORIZATION, "Bearer " + jwtService.generateToken(USER_ID)))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.message").value("Authentication is required"));
        verify(users).findById(USER_ID);
        verifyNoInteractions(expenses);
    }

    @Test
    void standaloneHstsRequiresRealTlsAndIgnoresForwardedProto() throws Exception {
        mvc.perform(get("/api/health").header("X-Forwarded-Proto", "https"))
                .andExpect(status().isOk())
                .andExpect(header().doesNotExist("Strict-Transport-Security"));
        mvc.perform(get("/api/health").secure(true))
                .andExpect(status().isOk())
                .andExpect(header().string("Strict-Transport-Security", containsString("max-age=31536000")));
    }
}
