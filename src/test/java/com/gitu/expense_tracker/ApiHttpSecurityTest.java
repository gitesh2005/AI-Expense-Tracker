package com.gitu.expense_tracker;

import com.gitu.expense_tracker.entity.User;
import com.gitu.expense_tracker.repository.ExpenseRepository;
import com.gitu.expense_tracker.repository.UserRepository;
import com.gitu.expense_tracker.security.JwtService;
import jakarta.servlet.Filter;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.util.Optional;

import static org.hamcrest.Matchers.containsString;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.options;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {"RENDER=true", "app.cors.allowed-origins="})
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
}
