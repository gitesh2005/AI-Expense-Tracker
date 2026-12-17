package com.gitu.expense_tracker.service;

import com.gitu.expense_tracker.IsolatedSecurityTest;
import com.gitu.expense_tracker.entity.Expense;
import com.gitu.expense_tracker.entity.User;
import com.gitu.expense_tracker.repository.ExpenseRepository;
import com.gitu.expense_tracker.repository.UserRepository;
import com.gitu.expense_tracker.security.JwtService;
import jakarta.servlet.Filter;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpHeaders;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import tools.jackson.databind.ObjectMapper;

import javax.imageio.ImageIO;
import java.io.ByteArrayInputStream;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@IsolatedSecurityTest
class ReceiptWorkflowTest {
    private static final String ROUTE = "/api/expenses/from-screenshot";
    private static final String ACCOUNT = "receipt-test-account";
    private static final String JPEG_DATA_URL = "data:image/jpeg;base64,";

    @Autowired
    private WebApplicationContext context;
    @Autowired
    @Qualifier("springSecurityFilterChain")
    private Filter securityFilterChain;
    @Autowired
    private JwtService jwt;
    @Autowired
    private ObjectMapper json;
    @MockitoBean
    private UserRepository users;
    @MockitoBean
    private ExpenseRepository expenses;
    @MockitoBean
    private GroqClient groq;
    private MockMvc mvc;
    private String bearer;

    @BeforeEach
    void configureAuthenticatedFixture() {
        mvc = MockMvcBuilders.webAppContextSetup(context).addFilters(securityFilterChain).build();
        var user = new User();
        user.setId(ACCOUNT);
        user.setEmail("receipt-test@example.test");
        when(users.findById(ACCOUNT)).thenReturn(Optional.of(user));
        bearer = "Bearer " + jwt.generateToken(ACCOUNT);
    }

    @Test
    void normalizesWebpAndReturnsTheSavedReceiptForTheAuthenticatedOwner() throws Exception {
        when(groq.enabled()).thenReturn(true);
        when(groq.complete(anyString(), anyString(), any(), eq(500), eq(true)))
                .thenReturn("{\"description\":\"Lunch fixture\",\"amount\":9.25}");
        when(expenses.insert(any(Expense.class))).thenAnswer(call -> {
            Expense saved = call.getArgument(0);
            saved.setId("saved-receipt");
            return saved;
        });
        mvc.perform(multipart(ROUTE).file(receipt()).header(HttpHeaders.AUTHORIZATION, bearer)
                        .param("ownerId", "another-test-account"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value("saved-receipt"))
                .andExpect(jsonPath("$.description").value("Lunch fixture"))
                .andExpect(jsonPath("$.amount").value(9.25))
                .andExpect(jsonPath("$.category").value("Food"))
                .andExpect(jsonPath("$.expenseDate").isString())
                .andExpect(jsonPath("$.ownerId").doesNotExist());

        var providerInput = ArgumentCaptor.forClass(Object.class);
        verify(groq).complete(anyString(), anyString(), providerInput.capture(), eq(500), eq(true));
        String data = json.valueToTree(providerInput.getValue()).at("/1/image_url/url").asText();
        assertTrue(data.startsWith(JPEG_DATA_URL));
        byte[] jpeg = Base64.getDecoder().decode(data.substring(JPEG_DATA_URL.length()));
        assertEquals(1, ImageIO.read(new ByteArrayInputStream(jpeg)).getWidth());
        var written = ArgumentCaptor.forClass(Expense.class);
        verify(expenses).insert(written.capture());
        assertEquals(ACCOUNT, written.getValue().getOwnerId());
        assertEquals(new BigDecimal("9.25"), written.getValue().getAmount());
    }

    @Test
    void rejectsUnexpectedProviderFieldsBeforeAnyExpenseWrite() throws Exception {
        when(groq.enabled()).thenReturn(true);
        when(groq.complete(anyString(), anyString(), any(), eq(500), eq(true)))
                .thenReturn("{\"description\":\"Lunch fixture\",\"amount\":9.25,\"ownerId\":\"another-test-account\"}");
        mvc.perform(multipart(ROUTE).file(receipt()).header(HttpHeaders.AUTHORIZATION, bearer))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Could not extract valid expense details. Try a different screenshot."));
        verifyNoInteractions(expenses);
    }

    @Test
    void rejectsNonImageBytesBeforeProviderOrPersistence() throws Exception {
        var file = new MockMultipartFile("image", "receipt.png", "image/png",
                "plain test fixture".getBytes(StandardCharsets.UTF_8));
        mvc.perform(multipart(ROUTE).file(file).header(HttpHeaders.AUTHORIZATION, bearer))
                .andExpect(status().isBadRequest());
        verifyNoInteractions(groq, expenses);
    }

    @Test
    void providerUnavailabilityReturnsSafe503WithoutWritingAnExpense() throws Exception {
        when(groq.enabled()).thenReturn(true);
        when(groq.complete(anyString(), anyString(), any(), eq(500), eq(true)))
                .thenThrow(new GroqClient.Unavailable());
        mvc.perform(multipart(ROUTE).file(receipt()).header(HttpHeaders.AUTHORIZATION, bearer))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.message").value("Screenshot processing is temporarily unavailable"));
        verifyNoInteractions(expenses);
    }

    private static MockMultipartFile receipt() {
        return new MockMultipartFile("image", "receipt.webp", "image/webp", ReceiptImageTest.WEBP);
    }
}
