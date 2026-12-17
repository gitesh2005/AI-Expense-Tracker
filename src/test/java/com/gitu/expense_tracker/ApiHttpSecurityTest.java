package com.gitu.expense_tracker;

import com.gitu.expense_tracker.entity.User;
import com.gitu.expense_tracker.repository.ExpenseRepository;
import com.gitu.expense_tracker.repository.UserRepository;
import com.gitu.expense_tracker.security.JwtService;
import jakarta.servlet.Filter;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.util.Optional;
import java.util.UUID;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.options;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {"RENDER=true", "app.cors.allowed-origins="})
@IsolatedSecurityTest
@ExtendWith(OutputCaptureExtension.class)
class ApiHttpSecurityTest {
    private static final String FRONTEND = "https://ai-expense-tracker-frontend.netlify.app";
    private static final String EXPENSES = "/api/expenses";
    private static final String SUBJECT = "header-test-account";

    @Autowired
    private WebApplicationContext context;
    @Autowired
    @Qualifier("springSecurityFilterChain")
    private Filter securityFilterChain;
    @Autowired
    private JwtService jwt;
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
    void allowsApprovedBrowserPreflightWithoutCookiesOrAuthentication() throws Exception {
        mvc.perform(options(EXPENSES).header(HttpHeaders.ORIGIN, FRONTEND)
                        .header(HttpHeaders.ACCESS_CONTROL_REQUEST_METHOD, "POST")
                        .header(HttpHeaders.ACCESS_CONTROL_REQUEST_HEADERS, "authorization, content-type, idempotency-key"))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN, FRONTEND))
                .andExpect(header().string(HttpHeaders.ACCESS_CONTROL_ALLOW_HEADERS, containsString("idempotency-key")))
                .andExpect(header().string(HttpHeaders.ACCESS_CONTROL_MAX_AGE, "600"))
                .andExpect(header().doesNotExist(HttpHeaders.ACCESS_CONTROL_ALLOW_CREDENTIALS));
        verifyNoInteractions(users, expenses);
    }

    @Test
    void rejectsUnapprovedOriginsMethodsAndHeaders() throws Exception {
        for (String origin : new String[]{"https://other.example.test", "null", "http://localhost:5173"}) {
            mvc.perform(get(EXPENSES).header(HttpHeaders.ORIGIN, origin))
                    .andExpect(status().isForbidden())
                    .andExpect(header().doesNotExist(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN));
        }
        mvc.perform(options(EXPENSES).header(HttpHeaders.ORIGIN, FRONTEND)
                        .header(HttpHeaders.ACCESS_CONTROL_REQUEST_METHOD, "PATCH"))
                .andExpect(status().isForbidden());
        mvc.perform(options(EXPENSES).header(HttpHeaders.ORIGIN, FRONTEND)
                        .header(HttpHeaders.ACCESS_CONTROL_REQUEST_METHOD, "GET")
                        .header(HttpHeaders.ACCESS_CONTROL_REQUEST_HEADERS, "x-unapproved-header"))
                .andExpect(status().isForbidden());
        verifyNoInteractions(users, expenses);
    }

    @Test
    void bearerResponseHasNoStoreAndBrowserProtectionHeadersBehindRender() throws Exception {
        User user = new User();
        user.setId(SUBJECT);
        user.setEmail("fixture@example.test");
        when(users.findById(SUBJECT)).thenReturn(Optional.of(user));
        when(expenses.findAllByOwnerId(eq(SUBJECT), any(Pageable.class))).thenReturn(Page.empty());

        mvc.perform(get(EXPENSES).header(HttpHeaders.ORIGIN, FRONTEND)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + jwt.generateToken(SUBJECT)))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN, FRONTEND))
                .andExpect(header().string(HttpHeaders.ACCESS_CONTROL_EXPOSE_HEADERS, containsString("Content-Disposition")))
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, containsString("no-store")))
                .andExpect(header().string("X-Content-Type-Options", "nosniff"))
                .andExpect(header().string("Referrer-Policy", "no-referrer"))
                .andExpect(header().string("X-Frame-Options", "DENY"))
                .andExpect(header().string("Content-Security-Policy", containsString("frame-ancestors 'none'")))
                .andExpect(header().string("Strict-Transport-Security", containsString("max-age=31536000")))
                .andExpect(header().string("Strict-Transport-Security", containsString("includeSubDomains")))
                .andExpect(header().doesNotExist(HttpHeaders.SET_COOKIE));
    }

    @Test
    void browserManagedCredentialsCannotAuthorizeWritesAnd401IsCorsReadable() throws Exception {
        mvc.perform(post(EXPENSES).header(HttpHeaders.ORIGIN, FRONTEND)
                        .cookie(new Cookie("token", jwt.generateToken(SUBJECT)))
                        .header(HttpHeaders.AUTHORIZATION, "Basic dGVzdDp0ZXN0")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"description\":\"Lunch\",\"amount\":1}"))
                .andExpect(status().isUnauthorized())
                .andExpect(header().string(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN, FRONTEND))
                .andExpect(header().string(HttpHeaders.WWW_AUTHENTICATE, "Bearer"))
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, containsString("no-store")))
                .andExpect(header().doesNotExist(HttpHeaders.SET_COOKIE));
        verifyNoInteractions(users, expenses);
    }

    @Test
    void usesFreshServerCorrelationIdsAndOmitsRawRequestPathsAndHeaders() throws Exception {
        String marker = "phase13-private-route-fixture";
        var response = mvc.perform(get(EXPENSES + "/" + marker)
                        .header(HttpHeaders.ORIGIN, FRONTEND)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + marker)
                        .header("X-Request-ID", marker))
                .andExpect(status().isUnauthorized())
                .andExpect(header().string(HttpHeaders.ACCESS_CONTROL_EXPOSE_HEADERS, containsString("X-Request-ID")))
                .andExpect(jsonPath("$.path").value("/api"))
                .andExpect(content().string(not(containsString(marker))))
                .andReturn().getResponse();
        UUID errorId = UUID.fromString(response.getHeader("X-Request-ID"));
        var health = mvc.perform(get("/api/health"))
                .andExpect(status().isOk())
                .andExpect(content().json("{\"status\":\"UP\"}", org.springframework.test.json.JsonCompareMode.STRICT))
                .andReturn().getResponse();
        assertNotEquals(errorId, UUID.fromString(health.getHeader("X-Request-ID")));
    }

    @Test
    void unexpectedFailuresDoNotEchoExceptionTextInResponsesOrLogs(CapturedOutput output) throws Exception {
        String marker = "phase13-private-exception-fixture";
        String bearer = authorizeFixture();
        when(expenses.findAllByOwnerId(eq(SUBJECT), any(Pageable.class)))
                .thenThrow(new IllegalArgumentException(marker));

        mvc.perform(get(EXPENSES).header(HttpHeaders.AUTHORIZATION, bearer))
                .andExpect(status().isInternalServerError())
                .andExpect(header().exists("X-Request-ID"))
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
                .andExpect(jsonPath("$.message").value("An unexpected error occurred"))
                .andExpect(jsonPath("$.trace").doesNotExist())
                .andExpect(content().string(not(containsString(marker))));
        assertFalse(output.getAll().contains(marker));
        assertFalse(output.getAll().contains(bearer));
    }

    @Test
    void databaseUnavailabilityIsGenericInAuthenticationAndMvc() throws Exception {
        String marker = "phase13-private-database-fixture";
        String bearer = authorizeFixture();
        when(expenses.findAllByOwnerId(eq(SUBJECT), any(Pageable.class)))
                .thenThrow(new DataAccessResourceFailureException(marker));
        mvc.perform(get(EXPENSES).header(HttpHeaders.AUTHORIZATION, bearer))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.message").value("The service is temporarily unavailable"))
                .andExpect(content().string(not(containsString(marker))));

        when(users.findById(SUBJECT)).thenThrow(new DataAccessResourceFailureException(marker));
        mvc.perform(get(EXPENSES).header(HttpHeaders.AUTHORIZATION, bearer))
                .andExpect(status().isServiceUnavailable())
                .andExpect(header().exists("X-Request-ID"))
                .andExpect(jsonPath("$.message").value("The service is temporarily unavailable"))
                .andExpect(content().string(not(containsString(marker))));
    }

    @Test
    void usesRouteTemplatesAndKeepsForbiddenAndUnknownRoutesDistinct() throws Exception {
        String marker = "phase13-private-record-fixture";
        String bearer = authorizeFixture();
        mvc.perform(put(EXPENSES + "/" + marker + "/category")
                        .header(HttpHeaders.AUTHORIZATION, bearer)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"category\":\"Unsupported\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.path").value("/api/expenses/{id}/category"))
                .andExpect(jsonPath("$.message").value("Invalid category"))
                .andExpect(content().string(not(containsString(marker))));
        when(expenses.findAllByOwnerId(eq(SUBJECT), any(Pageable.class))).thenThrow(new AccessDeniedException(marker));
        mvc.perform(get(EXPENSES).header(HttpHeaders.AUTHORIZATION, bearer))
                .andExpect(status().isForbidden())
                .andExpect(content().string(not(containsString(marker))));
        mvc.perform(get("/actuator/env").header(HttpHeaders.AUTHORIZATION, bearer))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.path").value("/api"));
    }

    private String authorizeFixture() {
        User user = new User();
        user.setId(SUBJECT);
        user.setEmail("fixture@example.test");
        when(users.findById(SUBJECT)).thenReturn(Optional.of(user));
        return "Bearer " + jwt.generateToken(SUBJECT);
    }
}
