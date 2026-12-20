package com.gitu.expense_tracker.security;

import com.gitu.expense_tracker.IsolatedSecurityTest;

import com.gitu.expense_tracker.entity.User;
import com.gitu.expense_tracker.repository.ExpenseRepository;
import com.gitu.expense_tracker.repository.UserRepository;
import jakarta.servlet.Filter;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.time.Duration;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicLong;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.options;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@IsolatedSecurityTest
class ApiRateLimitHttpTest {
    private static final String ORIGIN = "https://ai-expense-tracker-frontend.netlify.app";
    private static final String EXPENSES = "/api/expenses";

    @Autowired
    private WebApplicationContext context;
    @Autowired
    @Qualifier("springSecurityFilterChain")
    private Filter chain;
    @Autowired
    private JwtService jwt;
    @Autowired
    private AtomicLong ticks;
    @MockitoBean
    private UserRepository users;
    @MockitoBean
    private ExpenseRepository expenses;
    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        ticks.addAndGet(Duration.ofMinutes(2).toNanos());
        mvc = MockMvcBuilders.webAppContextSetup(context).addFilters(chain).build();
    }

    @Test
    void loginLimitsNormalizedAccountAndKeepsExistingErrorShape() throws Exception {
        for (int index = 0; index < 5; index++) {
            login("First@Example.Test").andExpect(status().isUnauthorized());
        }
        login("first@example.test")
                .andExpect(status().isTooManyRequests())
                .andExpect(header().string(HttpHeaders.RETRY_AFTER, "60"))
                .andExpect(header().string(HttpHeaders.ACCESS_CONTROL_EXPOSE_HEADERS, containsString(HttpHeaders.RETRY_AFTER)))
                .andExpect(jsonPath("$.message").value("Too many requests. Please wait before trying again."));
        verify(users, times(5)).findByEmail("first@example.test");
        ticks.addAndGet(Duration.ofMinutes(1).toNanos());
        login("first@example.test").andExpect(status().isUnauthorized());
    }

    @Test
    void registrationUsesActualPeerAndRunsBeforeBodyValidation() throws Exception {
        for (int index = 0; index < 15; index++) {
            mvc.perform(post("/api/auth/register").header("X-Forwarded-For", "fixture-" + index)
                            .contentType(MediaType.APPLICATION_JSON).content("{}"))
                    .andExpect(status().isBadRequest());
        }
        mvc.perform(post("/api/auth/register").header("CF-Connecting-IP", "192.0.2.11")
                        .header(HttpHeaders.ORIGIN, ORIGIN).contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isTooManyRequests())
                .andExpect(header().string(HttpHeaders.RETRY_AFTER, "60"))
                .andExpect(header().string(HttpHeaders.ACCESS_CONTROL_EXPOSE_HEADERS, containsString(HttpHeaders.RETRY_AFTER)))
                .andExpect(jsonPath("$.status").value(429));
        verifyNoInteractions(users);
    }

    @Test
    void aiQuotaIsSharedByAccountAcrossRoutesAndDoesNotConsumeOtherAccountsQuota() throws Exception {
        String first = bearer("first");
        String second = bearer("second");
        when(expenses.findAllByOwnerId(eq("first"), any(Pageable.class))).thenReturn(Page.empty());
        when(expenses.findAllByOwnerId(eq("second"), any(Pageable.class))).thenReturn(Page.empty());
        for (int index = 0; index < 10; index++) {
            mvc.perform(get(EXPENSES + "/insights").header(HttpHeaders.AUTHORIZATION, first))
                    .andExpect(status().isOk());
        }
        mvc.perform(post(EXPENSES).header(HttpHeaders.AUTHORIZATION, first)
                        .contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isTooManyRequests());
        mvc.perform(post(EXPENSES + "/receipt-preview").header(HttpHeaders.AUTHORIZATION, first))
                .andExpect(status().isTooManyRequests());
        mvc.perform(get(EXPENSES + "/insights").header(HttpHeaders.AUTHORIZATION, second))
                .andExpect(status().isOk());
        mvc.perform(options(EXPENSES + "/insights").header(HttpHeaders.ORIGIN, ORIGIN)
                        .header(HttpHeaders.ACCESS_CONTROL_REQUEST_METHOD, "GET"))
                .andExpect(status().isOk());
    }

    private org.springframework.test.web.servlet.ResultActions login(String email) throws Exception {
        return mvc.perform(post("/api/auth/login").header(HttpHeaders.ORIGIN, ORIGIN)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"" + email + "\",\"password\":\"fixture-only\"}"));
    }

    private String bearer(String id) {
        User user = new User();
        user.setId(id);
        user.setEmail(id + "@example.test");
        when(users.findById(id)).thenReturn(Optional.of(user));
        return "Bearer " + jwt.generateToken(id);
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class TestClock {
        @Bean
        AtomicLong ticks() {
            return new AtomicLong();
        }

        @Bean
        @Primary
        ApiRateLimits testRateLimits(AtomicLong ticks) {
            return new ApiRateLimits(ticks::get);
        }
    }
}
