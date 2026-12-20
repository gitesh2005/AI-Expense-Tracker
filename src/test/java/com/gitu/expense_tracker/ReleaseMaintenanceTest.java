package com.gitu.expense_tracker;

import com.gitu.expense_tracker.repository.ExpenseRepository;
import com.gitu.expense_tracker.repository.UserRepository;
import com.gitu.expense_tracker.security.BrowserSessions;
import jakarta.servlet.Filter;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpHeaders;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.head;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.options;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {"app.release.maintenance=true", "app.cors.allowed-origins="})
@IsolatedSecurityTest
class ReleaseMaintenanceTest {
    private static final String ORIGIN = "https://ai-expense-tracker-frontend.netlify.app";

    @Autowired
    private WebApplicationContext context;
    @Autowired
    @Qualifier("springSecurityFilterChain")
    private Filter security;
    @MockitoBean
    private BrowserSessions sessions;
    @MockitoBean
    private UserRepository users;
    @MockitoBean
    private ExpenseRepository expenses;
    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context).addFilters(security).build();
    }

    @Test
    void freezesApiBeforeAuthenticationAndPreservesCors() throws Exception {
        mvc.perform(post("/api/auth/register").header(HttpHeaders.ORIGIN, ORIGIN))
                .andExpect(status().isServiceUnavailable())
                .andExpect(header().string(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN, ORIGIN))
                .andExpect(header().string(HttpHeaders.RETRY_AFTER, "120"))
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
                .andExpect(jsonPath("$.status").value(503));
        mvc.perform(get("/api/expenses").header(HttpHeaders.AUTHORIZATION, "Bearer invalid"))
                .andExpect(status().isServiceUnavailable());
        mvc.perform(post("/api/expenses")).andExpect(status().isServiceUnavailable());
        mvc.perform(post("/api/health")).andExpect(status().isServiceUnavailable());
        verifyNoInteractions(users, expenses, sessions);
    }

    @Test
    void leavesHealthAndApprovedPreflightAvailable() throws Exception {
        mvc.perform(get("/api/health")).andExpect(status().isOk());
        mvc.perform(head("/api/health")).andExpect(status().isOk());
        mvc.perform(options("/api/expenses").header(HttpHeaders.ORIGIN, ORIGIN)
                        .header(HttpHeaders.ACCESS_CONTROL_REQUEST_METHOD, "POST"))
                .andExpect(status().isOk());
        verifyNoInteractions(users, expenses, sessions);
    }
}
