package com.gitu.expense_tracker;

import com.gitu.expense_tracker.entity.Expense;
import com.gitu.expense_tracker.entity.MonthlyArchive;
import com.gitu.expense_tracker.entity.User;
import com.gitu.expense_tracker.repository.ExpenseRepository;
import com.gitu.expense_tracker.repository.MonthlyArchiveRepository;
import com.gitu.expense_tracker.repository.UserRepository;
import com.gitu.expense_tracker.security.JwtService;
import com.gitu.expense_tracker.service.CategoryService;
import com.gitu.expense_tracker.service.SavingsService;
import com.gitu.expense_tracker.service.ScreenshotService;
import jakarta.servlet.Filter;
import jakarta.servlet.http.Cookie;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.apache.poi.ss.usermodel.CellType;
import org.bson.Document;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.data.mongodb.MongoDatabaseFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import org.springframework.web.multipart.MultipartFile;
import tools.jackson.databind.ObjectMapper;

import java.io.ByteArrayInputStream;
import java.math.BigDecimal;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = "server.address=127.0.0.1")
@IsolatedSecurityTest
@EnabledIfEnvironmentVariable(named = "AUTHORIZATION_TEST_MONGO_PORT", matches = "[0-9]{1,5}")
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class ExpenseAuthorizationTest {

    private static final String EXPENSES = "/api/expenses";
    private static final String BROWSER_AUTH = "/api/auth/browser";
    private static final String BROWSER_ORIGIN = "https://ai-expense-tracker-frontend.netlify.app";
    private static final String REFRESH_COOKIE = "__Secure-expense-refresh";
    private static final String DATABASE = "phase4_authz_" + UUID.randomUUID().toString().replace("-", "");

    @Autowired
    private WebApplicationContext context;
    @Autowired
    @Qualifier("springSecurityFilterChain")
    private Filter securityFilterChain;
    @Autowired
    private JwtService jwtService;
    @Autowired
    private UserRepository users;
    @Autowired
    private ExpenseRepository expenses;
    @Autowired
    private MonthlyArchiveRepository archives;
    @Autowired
    private MongoDatabaseFactory mongo;
    @Autowired
    private ObjectMapper json;
    @Autowired
    private PasswordEncoder passwordEncoder;
    @LocalServerPort
    private int port;
    @MockitoBean
    private CategoryService categoryService;
    @MockitoBean
    private ScreenshotService screenshotService;
    @MockitoBean
    private SavingsService savingsService;

    private MockMvc mvc;
    private User first;
    private User second;
    private Expense firstExpense;
    private Expense secondExpense;
    private MonthlyArchive firstArchive;
    private MonthlyArchive secondArchive;

    @DynamicPropertySource
    static void isolatedMongo(DynamicPropertyRegistry properties) {
        int port = Integer.parseInt(System.getenv("AUTHORIZATION_TEST_MONGO_PORT"));
        properties.add("spring.mongodb.uri", () -> "mongodb://127.0.0.1:" + port + "/" + DATABASE
                + "?replicaSet=expense-test&directConnection=true&appName=expense-integrity-test"
                + "&serverSelectionTimeoutMS=2000&connectTimeoutMS=2000");
        properties.add("spring.mongodb.database", () -> DATABASE);
        properties.add("spring.data.mongodb.auto-index-creation", () -> true);
    }

    @BeforeEach
    void seedTwoAccounts() {
        mvc = MockMvcBuilders.webAppContextSetup(context).addFilters(securityFilterChain).build();
        first = user();
        second = user();
        firstExpense = expense(first, "First account expense", "Food", "10.00");
        secondExpense = expense(second, "Second account expense", "Travel", "25.00");
        firstArchive = archive(first, "First account archive");
        secondArchive = archive(second, "Second account archive");
    }

    @AfterAll
    void removeFixtureDatabase() {
        var database = mongo.getMongoDatabase();
        assertEquals(DATABASE, database.getName());
        database.drop();
    }

    @Test
    void registersAndLogsInAgainstMongoWithoutReturningPasswordMaterial() throws Exception {
        String email = "registration-" + UUID.randomUUID() + "@example.test";
        String password = "test-only-phrase-42";
        String credentials = json.writeValueAsString(Map.of("email", email, "password", password));
        byte[] registration = mvc.perform(post("/api/auth/register").contentType(MediaType.APPLICATION_JSON)
                        .content(credentials))
                .andExpect(status().isAccepted())
                .andReturn().getResponse().getContentAsByteArray();

        User stored = users.findByEmail(email).orElseThrow();
        assertTrue(passwordEncoder.matches(password, stored.getPasswordHash()));
        assertFalse(new String(registration, StandardCharsets.UTF_8).contains(stored.getPasswordHash()));

        byte[] login = mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON).content(credentials))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.user.id").value(stored.getId()))
                .andExpect(jsonPath("$.user.email").value(email))
                .andExpect(jsonPath("$.user.password").doesNotExist())
                .andExpect(jsonPath("$.user.passwordHash").doesNotExist())
                .andReturn().getResponse().getContentAsByteArray();
        assertFalse(new String(login, StandardCharsets.UTF_8).contains(stored.getPasswordHash()));
        String token = json.readTree(login).path("token").asText();
        assertEquals(stored.getId(), jwtService.parseSubject(token));
        mvc.perform(get(EXPENSES).header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(0));

        mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("email", email, "password", "another-test-phrase"))))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.message").value("Invalid email or password"))
                .andExpect(jsonPath("$.token").doesNotExist());

        mvc.perform(post("/api/auth/logout").header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isNoContent());
        mvc.perform(get(EXPENSES).header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void passwordRecoveryConsumesTheProofAndRevokesBrowserAndLegacySessions() throws Exception {
        String token = "R".repeat(43);
        first.setPasswordHash(passwordEncoder.encode("isolated-current-password"));
        first.setPasswordResetHash(HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                .digest(token.getBytes(StandardCharsets.US_ASCII))));
        String reset = json.writeValueAsString(Map.of("token", token, "newPassword", "isolated-updated-password"));
        first.setPasswordResetUntil(Instant.now().minusSeconds(20));
        users.save(first);
        mvc.perform(post("/api/auth/reset-password").contentType(MediaType.APPLICATION_JSON).content(reset))
                .andExpect(status().isBadRequest());
        var unchanged = users.findById(first.getId()).orElseThrow();
        assertEquals(first.getPasswordHash(), unchanged.getPasswordHash());
        assertEquals(first.getCredentialVersion(), unchanged.getCredentialVersion());

        first.setPasswordResetUntil(Instant.now().plusSeconds(300));
        users.save(first);
        String legacy = bearer(first);
        String login = json.writeValueAsString(Map.of("email", first.getEmail(), "password", "isolated-current-password"));
        var session = mvc.perform(post(BROWSER_AUTH + "/login").header(HttpHeaders.ORIGIN, BROWSER_ORIGIN)
                        .header("X-Expense-Session", "1").contentType(MediaType.APPLICATION_JSON).content(login))
                .andExpect(status().isOk()).andReturn().getResponse();
        String access = json.readTree(session.getContentAsByteArray()).get("token").asText();
        String cookie = session.getHeader(HttpHeaders.SET_COOKIE);
        String sessionId = cookie.split("Path=" + BROWSER_AUTH + "/")[1].split(";")[0];
        mvc.perform(post("/api/auth/reset-password").contentType(MediaType.APPLICATION_JSON).content(reset))
                .andExpect(status().isNoContent());
        mvc.perform(post("/api/auth/reset-password").contentType(MediaType.APPLICATION_JSON).content(reset))
                .andExpect(status().isBadRequest());
        mvc.perform(get(EXPENSES).header(HttpHeaders.AUTHORIZATION, legacy)).andExpect(status().isUnauthorized());
        mvc.perform(get(EXPENSES).header(HttpHeaders.AUTHORIZATION, "Bearer " + access)).andExpect(status().isUnauthorized());
        mvc.perform(post(BROWSER_AUTH + "/" + sessionId + "/refresh").header(HttpHeaders.ORIGIN, BROWSER_ORIGIN)
                        .header("X-Expense-Session", "1").cookie(new Cookie(REFRESH_COOKIE, cookie.substring(cookie.indexOf('=') + 1, cookie.indexOf(';'))))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"attempt\":\"" + "e".repeat(32) + "\"}"))
                .andExpect(status().isUnauthorized());
        var changed = users.findById(first.getId()).orElseThrow();
        assertTrue(passwordEncoder.matches("isolated-updated-password", changed.getPasswordHash()));
        assertTrue(changed.getEmailVerifiedAt() != null && changed.getPasswordResetHash() == null);
        assertTrue(expenses.existsById(firstExpense.getId()));
        mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON).content(login))
                .andExpect(status().isUnauthorized());
        var newLogin = mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content(login.replace("isolated-current-password", "isolated-updated-password")))
                .andExpect(status().isOk()).andReturn().getResponse();
        String newToken = json.readTree(newLogin.getContentAsByteArray()).get("token").asText();
        mvc.perform(get(EXPENSES).header(HttpHeaders.AUTHORIZATION, "Bearer " + newToken)).andExpect(status().isOk());
    }

    @Test
    void emailProofExpiresAndPasswordChangeRequiresTheCurrentPassword() throws Exception {
        String token = "V".repeat(43);
        first.setPasswordHash(passwordEncoder.encode("isolated-current-password"));
        first.setEmailVerificationHash(HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                .digest(token.getBytes(StandardCharsets.US_ASCII))));
        first.setEmailVerificationUntil(Instant.now().minusSeconds(20));
        users.save(first);
        String proof = json.writeValueAsString(Map.of("token", token));
        mvc.perform(post("/api/auth/verify-email").contentType(MediaType.APPLICATION_JSON).content(proof))
                .andExpect(status().isBadRequest());
        first.setEmailVerificationUntil(Instant.now().plusSeconds(300));
        users.save(first);
        mvc.perform(post("/api/auth/verify-email").contentType(MediaType.APPLICATION_JSON).content(proof))
                .andExpect(status().isNoContent());
        mvc.perform(post("/api/auth/verify-email").contentType(MediaType.APPLICATION_JSON).content(proof))
                .andExpect(status().isBadRequest());
        String legacy = bearer(first);
        String change = json.writeValueAsString(Map.of("currentPassword", "isolated-current-password", "newPassword", "isolated-new-password"));
        mvc.perform(post("/api/auth/change-password").header(HttpHeaders.AUTHORIZATION, legacy)
                        .contentType(MediaType.APPLICATION_JSON).content(change.replace("isolated-current-password", "wrong")))
                .andExpect(status().isBadRequest());
        mvc.perform(get(EXPENSES).header(HttpHeaders.AUTHORIZATION, legacy)).andExpect(status().isOk());
        mvc.perform(post("/api/auth/change-password").header(HttpHeaders.AUTHORIZATION, legacy)
                        .contentType(MediaType.APPLICATION_JSON).content(change)).andExpect(status().isNoContent());
        mvc.perform(get(EXPENSES).header(HttpHeaders.AUTHORIZATION, legacy)).andExpect(status().isUnauthorized());
    }

    @Test
    void rotatesRefreshWithSafeRetryAndRevokesTheFamilyOnReplay() throws Exception {
        BrowserLogin login = openBrowserSession();
        var attempt = UUID.randomUUID().toString().replace("-", "");
        var original = browserRefresh(login.id(), login.cookie(), attempt);
        var retry = browserRefresh(login.id(), login.cookie(), attempt);
        assertTrue(original.cookie().getValue().equals(retry.cookie().getValue()));
        assertFalse(login.cookie().getValue().equals(original.cookie().getValue()));
        mvc.perform(get(EXPENSES).header(HttpHeaders.AUTHORIZATION, "Bearer " + original.token()))
                .andExpect(status().isOk());

        mvc.perform(refreshRequest(login.id(), login.cookie(), UUID.randomUUID().toString().replace("-", "")))
                .andExpect(status().isUnauthorized());
        mvc.perform(get(EXPENSES).header(HttpHeaders.AUTHORIZATION, "Bearer " + original.token()))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void csrfChecksAndManualLogoutImmediatelyRevokeExistingAccess() throws Exception {
        BrowserLogin login = openBrowserSession();
        BrowserLogin other = openBrowserSession();
        assertFalse(login.cookie().getPath().equals(other.cookie().getPath()));
        mvc.perform(post(BROWSER_AUTH + "/" + login.id() + "/logout").cookie(login.cookie())
                        .header(HttpHeaders.ORIGIN, BROWSER_ORIGIN))
                .andExpect(status().isForbidden());
        mvc.perform(get(EXPENSES).header(HttpHeaders.AUTHORIZATION, "Bearer " + login.token()))
                .andExpect(status().isOk());
        mvc.perform(post(BROWSER_AUTH + "/" + login.id() + "/logout").cookie(login.cookie())
                        .header(HttpHeaders.ORIGIN, BROWSER_ORIGIN).header("X-Expense-Session", "1"))
                .andExpect(status().isNoContent());
        mvc.perform(get(EXPENSES).header(HttpHeaders.AUTHORIZATION, "Bearer " + login.token()))
                .andExpect(status().isUnauthorized());
        mvc.perform(get(EXPENSES).header(HttpHeaders.AUTHORIZATION, "Bearer " + other.token()))
                .andExpect(status().isOk());
    }

    @Test
    void protectedRequestExtendsAnActiveSessionAfterTheTouchInterval() throws Exception {
        BrowserLogin login = openBrowserSession();
        var sessions = mongo.getMongoDatabase().getCollection("browser_sessions");
        var id = new Document("_id", login.id());
        var prior = java.util.Date.from(java.time.Instant.now().plusSeconds(28 * 60));
        sessions.updateOne(id, new Document("$set", new Document("idleUntil", prior)));

        mvc.perform(get(EXPENSES).header(HttpHeaders.AUTHORIZATION, "Bearer " + login.token()))
                .andExpect(status().isOk());
        assertTrue(sessions.find(id).first().getDate("idleUntil").after(prior));
    }

    @Test
    void rejectsIdleAndAbsoluteExpiredSessionsAndTheirRefreshCredentials() throws Exception {
        for (String deadline : List.of("idleUntil", "absoluteUntil")) {
            BrowserLogin login = openBrowserSession();
            mongo.getMongoDatabase().getCollection("browser_sessions").updateOne(
                    new Document("_id", login.id()), new Document("$set", new Document(deadline, new java.util.Date(0))));
            mvc.perform(get(EXPENSES).header(HttpHeaders.AUTHORIZATION, "Bearer " + login.token()))
                    .andExpect(status().isUnauthorized());
            mvc.perform(refreshRequest(login.id(), login.cookie(), UUID.randomUUID().toString().replace("-", "")))
                    .andExpect(status().isUnauthorized());
        }
    }

    private BrowserLogin openBrowserSession() throws Exception {
        String email = "browser-" + UUID.randomUUID() + "@example.test";
        String credentials = json.writeValueAsString(Map.of("email", email, "password", "browser-fixture-password"));
        mvc.perform(post("/api/auth/register").contentType(MediaType.APPLICATION_JSON).content(credentials))
                .andExpect(status().isAccepted());
        var response = mvc.perform(post(BROWSER_AUTH + "/login").contentType(MediaType.APPLICATION_JSON)
                        .content(credentials).header(HttpHeaders.ORIGIN, BROWSER_ORIGIN).header("X-Expense-Session", "1"))
                .andExpect(status().isOk()).andReturn().getResponse();
        Cookie cookie = response.getCookie(REFRESH_COOKIE);
        assertTrue(cookie != null && cookie.isHttpOnly() && cookie.getSecure());
        assertTrue(response.getHeader(HttpHeaders.SET_COOKIE).contains("SameSite=Strict"));
        String id = cookie.getPath().substring(BROWSER_AUTH.length() + 1);
        return new BrowserLogin(id, json.readTree(response.getContentAsString()).path("token").asText(), cookie);
    }

    private BrowserLogin browserRefresh(String id, Cookie cookie, String attempt) throws Exception {
        var response = mvc.perform(refreshRequest(id, cookie, attempt))
                .andExpect(status().isOk()).andReturn().getResponse();
        return new BrowserLogin(id, json.readTree(response.getContentAsString()).path("token").asText(),
                response.getCookie(REFRESH_COOKIE));
    }

    private org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder refreshRequest(
            String id, Cookie cookie, String attempt) throws Exception {
        return post(BROWSER_AUTH + "/" + id + "/refresh").cookie(cookie)
                .header(HttpHeaders.ORIGIN, BROWSER_ORIGIN).header("X-Expense-Session", "1")
                .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(Map.of("attempt", attempt)));
    }

    private record BrowserLogin(String id, String token, Cookie cookie) {
    }

    @Test
    void rejectsObjectValuedScalarFieldsBeforeChangingMongoRecords() throws Exception {
        String bearer = bearer(first);
        var invalidDescription = Map.of("description", Map.of("label", "Fixture description"), "amount", 12);
        mvc.perform(post(EXPENSES).header(HttpHeaders.AUTHORIZATION, bearer)
                        .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(invalidDescription)))
                .andExpect(status().isBadRequest());
        var invalidCategory = Map.of("category", Map.of("label", "Bills"));
        mvc.perform(put(EXPENSES + "/{id}/category", firstExpense.getId()).header(HttpHeaders.AUTHORIZATION, bearer)
                        .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(invalidCategory)))
                .andExpect(status().isBadRequest());
        mvc.perform(get(EXPENSES).header(HttpHeaders.AUTHORIZATION, bearer))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].id").value(firstExpense.getId()));
        assertEquals(firstExpense, expenses.findById(firstExpense.getId()).orElseThrow());
        assertEquals(secondExpense, expenses.findById(secondExpense.getId()).orElseThrow());
    }

    @Test
    void expenseAndArchiveListsAreScopedAndHidePersistenceOwnership() throws Exception {
        mvc.perform(get(EXPENSES).header(HttpHeaders.AUTHORIZATION, bearer(first))
                        .param("ownerId", second.getId()).param("page", "0").param("size", "5"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].id").value(firstExpense.getId()))
                .andExpect(jsonPath("$[0].ownerId").doesNotExist());
        mvc.perform(get(EXPENSES + "/archives").header(HttpHeaders.AUTHORIZATION, bearer(second)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].id").value(secondArchive.getId()))
                .andExpect(jsonPath("$[0].ownerId").doesNotExist())
                .andExpect(jsonPath("$[0].categoryBreakdown").value(secondArchive.getCategoryBreakdown()));
    }

    @Test
    void categoryUpdatesRequireOwnershipAndOnlyModifyCategory() throws Exception {
        for (String id : new String[] {secondExpense.getId(), "missing-expense"}) {
            mvc.perform(put(EXPENSES + "/{id}/category", id).header(HttpHeaders.AUTHORIZATION, bearer(first))
                            .contentType(MediaType.APPLICATION_JSON).content("{\"category\":\"Bills\"}"))
                    .andExpect(status().isNotFound())
                    .andExpect(jsonPath("$.message").value("Expense not found"));
        }
        assertEquals(secondExpense, expenses.findById(secondExpense.getId()).orElseThrow());
        assertFalse(expenses.existsById("missing-expense"));

        String body = json.writeValueAsString(Map.of("category", "Bills", "ownerId", second.getId(),
                "id", secondExpense.getId(), "description", "Unexpected replacement"));
        mvc.perform(put(EXPENSES + "/{id}/category", firstExpense.getId())
                        .header(HttpHeaders.AUTHORIZATION, bearer(first)).contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(firstExpense.getId()))
                .andExpect(jsonPath("$.category").value("Bills"))
                .andExpect(jsonPath("$.description").value(firstExpense.getDescription()));
        assertEquals(first.getId(), expenses.findById(firstExpense.getId()).orElseThrow().getOwnerId());
    }

    @Test
    void individualDeletesDoNotAffectAnotherAccountOrDiscloseExistence() throws Exception {
        for (String id : new String[] {secondExpense.getId(), "missing-expense"}) {
            mvc.perform(delete(EXPENSES + "/{id}", id).header(HttpHeaders.AUTHORIZATION, bearer(first)))
                    .andExpect(status().isOk())
                    .andExpect(result -> assertEquals(0, result.getResponse().getContentAsByteArray().length));
        }
        for (String id : new String[] {secondArchive.getId(), "missing-archive"}) {
            mvc.perform(delete(EXPENSES + "/archives/{id}", id).header(HttpHeaders.AUTHORIZATION, bearer(first)))
                    .andExpect(status().isOk())
                    .andExpect(result -> assertEquals(0, result.getResponse().getContentAsByteArray().length));
        }
        assertTrue(expenses.existsById(secondExpense.getId()));
        assertTrue(archives.existsById(secondArchive.getId()));

        mvc.perform(delete(EXPENSES + "/{id}", firstExpense.getId()).header(HttpHeaders.AUTHORIZATION, bearer(first)))
                .andExpect(status().isOk());
        mvc.perform(delete(EXPENSES + "/archives/{id}", firstArchive.getId())
                        .header(HttpHeaders.AUTHORIZATION, bearer(first)))
                .andExpect(status().isOk());
        assertFalse(expenses.existsById(firstExpense.getId()));
        assertFalse(archives.existsById(firstArchive.getId()));
    }

    @Test
    void bulkCloseArchivesOnlyTheSignedInAccountsExpenses() throws Exception {
        mvc.perform(delete(EXPENSES).header(HttpHeaders.AUTHORIZATION, bearer(first)).param("ownerId", second.getId()))
                .andExpect(status().isOk());
        assertFalse(expenses.existsById(firstExpense.getId()));
        assertTrue(expenses.existsById(secondExpense.getId()));
        mvc.perform(get(EXPENSES + "/archives").header(HttpHeaders.AUTHORIZATION, bearer(first)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[0].totalAmount").value(10.0))
                .andExpect(jsonPath("$[0].categoryBreakdown").value("{\"Food\":10.00}"));
        mvc.perform(get(EXPENSES + "/archives").header(HttpHeaders.AUTHORIZATION, bearer(second)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].id").value(secondArchive.getId()));
    }

    @Test
    void insightsReceiveOnlyTheSignedInAccountsTotals() throws Exception {
        when(savingsService.getSavingsSuggestion(Map.of("Food", new BigDecimal("10.00"))))
                .thenReturn("First account insight");
        when(savingsService.getSavingsSuggestion(Map.of("Travel", new BigDecimal("25.00"))))
                .thenReturn("Second account insight");
        mvc.perform(get(EXPENSES + "/insights").header(HttpHeaders.AUTHORIZATION, bearer(first)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.suggestion").value("First account insight"));
        mvc.perform(get(EXPENSES + "/insights").header(HttpHeaders.AUTHORIZATION, bearer(second)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.suggestion").value("Second account insight"));
        verify(savingsService).getSavingsSuggestion(Map.of("Food", new BigDecimal("10.00")));
        verify(savingsService).getSavingsSuggestion(Map.of("Travel", new BigDecimal("25.00")));
    }

    @Test
    void exportedWorkbookContainsOnlyTheSignedInAccountsRecords() throws Exception {
        byte[] bytes = mvc.perform(get(EXPENSES + "/export").header(HttpHeaders.AUTHORIZATION, bearer(first)))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsByteArray();
        try (var workbook = new XSSFWorkbook(new ByteArrayInputStream(bytes))) {
            var sheet = workbook.getSheet("Expenses");
            assertEquals(3, sheet.getPhysicalNumberOfRows());
            assertEquals(firstExpense.getId(), sheet.getRow(1).getCell(0).getStringCellValue());
            assertEquals(firstExpense.getDescription(), sheet.getRow(1).getCell(1).getStringCellValue());
        }
    }

    @Test
    void manualCreationUsesVerifiedOwnerAndReceiptPreviewNeverWrites() throws Exception {
        when(categoryService.categorize(any(String.class))).thenReturn("Other");
        when(screenshotService.extractExpenseFromImage(any(MultipartFile.class)))
                .thenReturn(Map.of("description", "Receipt fixture", "amount", "4.25", "ownerId", second.getId()));
        String body = json.writeValueAsString(Map.of("description", "Manual fixture", "amount", 5,
                "ownerId", second.getId(), "id", secondExpense.getId()));
        byte[] manual = mvc.perform(post(EXPENSES).header(HttpHeaders.AUTHORIZATION, bearer(first))
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsByteArray();
        var image = new MockMultipartFile("image", "fixture.png", "image/png", new byte[] {1});
        long countBeforePreview = expenses.count();
        mvc.perform(multipart(EXPENSES + "/receipt-preview").file(image)
                        .header(HttpHeaders.AUTHORIZATION, bearer(first)).param("ownerId", second.getId()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.description").value("Receipt fixture"))
                .andExpect(jsonPath("$.id").doesNotExist()).andExpect(jsonPath("$.ownerId").doesNotExist());
        assertEquals(countBeforePreview, expenses.count());
        String createdId = json.readTree(manual).get("id").asText();
        assertEquals(first.getId(), expenses.findById(createdId).orElseThrow().getOwnerId());
        assertEquals(secondExpense, expenses.findById(secondExpense.getId()).orElseThrow());
    }

    @Test
    void anonymousRequestsAreLimitedToDocumentedPublicMethods() throws Exception {
        mvc.perform(get("/api/health")).andExpect(status().isOk());
        mvc.perform(get("/api/auth/login")).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/auth/future-route")).andExpect(status().isUnauthorized());
        mvc.perform(get(EXPENSES + "/export")).andExpect(status().isUnauthorized());
        mvc.perform(delete(EXPENSES)).andExpect(status().isUnauthorized());
    }

    @Test
    void validatesResourceIdentifiersAndCapsPublicOffsets() throws Exception {
        mvc.perform(delete(EXPENSES + "/{id}", "invalid!id").header(HttpHeaders.AUTHORIZATION, bearer(first)))
                .andExpect(status().isBadRequest());
        mvc.perform(delete(EXPENSES + "/archives/{id}", "invalid!id")
                        .header(HttpHeaders.AUTHORIZATION, bearer(first)))
                .andExpect(status().isBadRequest());
        mvc.perform(put(EXPENSES + "/{id}/category", "a".repeat(129))
                        .header(HttpHeaders.AUTHORIZATION, bearer(first))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"category\":\"Bills\"}"))
                .andExpect(status().isBadRequest());
        mvc.perform(get(EXPENSES).header(HttpHeaders.AUTHORIZATION, bearer(first))
                        .param("page", "100").param("size", "1000"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(0));
        for (String path : new String[] {EXPENSES, EXPENSES + "/archives"}) {
            mvc.perform(get(path).header(HttpHeaders.AUTHORIZATION, bearer(first))
                            .param("page", "2147483647").param("size", "1000"))
                    .andExpect(status().isBadRequest());
        }
        assertTrue(expenses.existsById(firstExpense.getId()));
        assertTrue(archives.existsById(firstArchive.getId()));
    }

    @Test
    void databaseIndexesEnforceUniqueEmailsAndMatchOwnerSorts() {
        Document email = index("users", "email");
        assertEquals(new Document("email", 1), email.get("key", Document.class));
        assertEquals(Boolean.TRUE, email.getBoolean("unique"));
        User duplicate = new User();
        duplicate.setEmail(first.getEmail());
        assertThrows(DuplicateKeyException.class, () -> users.insert(duplicate));

        assertIndexKeys("expenses", "owner_expense_date_id_idx", "expenseDate");
        assertIndexKeys("monthly_archive", "owner_archived_date_id_idx", "archivedDate");
    }

    @Test
    void archiveAggregationFollowsEveryOwnerScopedSlice() throws Exception {
        List<Expense> batch = IntStream.range(0, 250).mapToObj(index -> {
            Expense expense = new Expense();
            expense.setOwnerId(first.getId());
            expense.setDescription("Fixture " + index);
            expense.setCategory("Food");
            expense.setAmount(new BigDecimal("0.10"));
            expense.setExpenseDate(firstExpense.getExpenseDate());
            return expense;
        }).toList();
        expenses.insert(batch);

        mvc.perform(delete(EXPENSES).header(HttpHeaders.AUTHORIZATION, bearer(first)))
                .andExpect(status().isOk());
        mvc.perform(get(EXPENSES + "/archives").header(HttpHeaders.AUTHORIZATION, bearer(first)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].totalAmount").value(35.0));
        assertTrue(expenses.existsById(secondExpense.getId()));
    }

    @Test
    void rejectsAnonymousReceiptsAndExtraFileFieldsBeforeCallingTheService() throws Exception {
        var image = new MockMultipartFile("image", "fixture.png", "image/png", new byte[] {1});
        var extra = new MockMultipartFile("extra", "fixture.png", "image/png", new byte[] {1});
        mvc.perform(multipart(EXPENSES + "/receipt-preview").file(image))
                .andExpect(status().isUnauthorized());
        mvc.perform(multipart(EXPENSES + "/receipt-preview").file(image).file(extra)
                        .header(HttpHeaders.AUTHORIZATION, bearer(first)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Upload exactly one receipt image"));
        verifyNoInteractions(screenshotService);
    }

    @Test
    void servletEnforcesMultipartRequestCapBeforeCallingTheService() throws Exception {
        var header = ("--fixture\r\nContent-Disposition: form-data; name=\"image\"; filename=\"test.png\"\r\n"
                + "Content-Type: image/png\r\n\r\n").getBytes(StandardCharsets.US_ASCII);
        var footer = "\r\n--fixture--\r\n".getBytes(StandardCharsets.US_ASCII);
        // The file meets the file-size limit while its multipart envelope exceeds the request limit.
        var body = HttpRequest.BodyPublishers.concat(HttpRequest.BodyPublishers.ofByteArray(header),
                HttpRequest.BodyPublishers.ofByteArray(new byte[5 * 1024 * 1024]),
                HttpRequest.BodyPublishers.ofByteArray(footer));
        var request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + EXPENSES + "/receipt-preview"))
                .timeout(Duration.ofSeconds(10))
                .header(HttpHeaders.AUTHORIZATION, bearer(first))
                .header(HttpHeaders.CONTENT_TYPE, "multipart/form-data; boundary=fixture")
                .POST(body).build();
        try (var http = HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1).build()) {
            var response = http.send(request, HttpResponse.BodyHandlers.ofString());
            assertEquals(413, response.statusCode());
            assertEquals("Uploaded file exceeds the 5 MB limit", json.readTree(response.body()).path("message").asText());
        }
        verifyNoInteractions(screenshotService);
    }

    @Test
    void rejectsOversizedJsonAndInvalidReceiptAmountWithoutSaving() throws Exception {
        byte[] body = json.writeValueAsBytes(Map.of("description", "x".repeat(17 * 1024), "amount", 1));
        mvc.perform(post(EXPENSES).header(HttpHeaders.AUTHORIZATION, bearer(first))
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isPayloadTooLarge())
                .andExpect(jsonPath("$.message").value("Request body exceeds the 16 KiB limit"));
        when(screenshotService.extractExpenseFromImage(any(MultipartFile.class)))
                .thenReturn(Map.of("description", "Receipt fixture", "amount", "10000000000"));
        var image = new MockMultipartFile("image", "fixture.png", "image/png", new byte[] {1});
        mvc.perform(multipart(EXPENSES + "/receipt-preview").file(image).file(image)
                        .header(HttpHeaders.AUTHORIZATION, bearer(first)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Upload exactly one receipt image"));
        mvc.perform(multipart(EXPENSES + "/receipt-preview").file(image)
                        .header(HttpHeaders.AUTHORIZATION, bearer(first)))
                .andExpect(status().isBadRequest());
        mvc.perform(get(EXPENSES).header(HttpHeaders.AUTHORIZATION, bearer(first)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(1));
    }

    @Test
    void matchingIdempotencyKeyReturnsOneExpenseDuringConcurrentRetries() throws Exception {
        var bothCreating = new CyclicBarrier(2);
        when(categoryService.categorize("Retry fixture")).thenAnswer(call -> {
            bothCreating.await(10, TimeUnit.SECONDS);
            return "Food";
        });
        String body = "{\"description\":\"Retry fixture\",\"amount\":1.10,\"expenseDate\":\"2024-02-29\"}";
        String key = "fixture-request";
        try (var executor = Executors.newFixedThreadPool(2)) {
            var firstCall = executor.submit(() -> createKeyed(first, key, body));
            var secondCall = executor.submit(() -> createKeyed(first, key, body));
            assertEquals(firstCall.get(15, TimeUnit.SECONDS), secondCall.get(15, TimeUnit.SECONDS));
        }
        mvc.perform(get(EXPENSES).header(HttpHeaders.AUTHORIZATION, bearer(first)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(2));
        mvc.perform(post(EXPENSES).header(HttpHeaders.AUTHORIZATION, bearer(first)).header("Idempotency-Key", key)
                        .contentType(MediaType.APPLICATION_JSON).content(body.replace("1.10", "2.10")))
                .andExpect(status().isConflict());
        createKeyed(second, key, body.replace("Retry fixture", "Second account"));
        mvc.perform(get(EXPENSES).header(HttpHeaders.AUTHORIZATION, bearer(second)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(2));
    }

    @Test
    void keyedRequestsCannotResurrectDeletedOrArchivedExpenses() throws Exception {
        when(categoryService.categorize(any(String.class))).thenReturn("Other");
        String body = "{\"description\":\"Durable fixture\",\"amount\":0.01}";
        String removed = createKeyed(first, "delete-fixture", body);
        mvc.perform(delete(EXPENSES + "/" + removed).header(HttpHeaders.AUTHORIZATION, bearer(first)))
                .andExpect(status().isOk());
        createKeyed(first, "archive-fixture", body);
        mvc.perform(delete(EXPENSES).header(HttpHeaders.AUTHORIZATION, bearer(first)))
                .andExpect(status().isOk());
        for (String key : List.of("delete-fixture", "archive-fixture")) {
            mvc.perform(post(EXPENSES).header(HttpHeaders.AUTHORIZATION, bearer(first)).header("Idempotency-Key", key)
                            .contentType(MediaType.APPLICATION_JSON).content(body))
                    .andExpect(status().isConflict());
        }
        mvc.perform(get(EXPENSES).header(HttpHeaders.AUTHORIZATION, bearer(first)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(0));
    }

    @Test
    void ledgerTotalsIncludeAllRowsAndCursorSurvivesDeletionAheadOfIt() throws Exception {
        var fixture = new java.util.ArrayList<Expense>();
        for (int i = 0; i < 1001; i++) {
            var row = new Expense();
            row.setOwnerId(first.getId());
            row.setDescription("Page fixture " + i);
            row.setCategory("Food");
            row.setExpenseDate(LocalDate.of(2025, 1, 1));
            row.setAmount(new BigDecimal("0.01"));
            fixture.add(row);
        }
        expenses.insert(fixture);
        var firstPage = mvc.perform(get(EXPENSES).header("X-Expense-Ledger", "1").param("size", "1000")
                        .header(HttpHeaders.AUTHORIZATION, bearer(first)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.expenses.length()").value(1000))
                .andExpect(jsonPath("$.summary.count").value(1002)).andReturn().getResponse().getContentAsByteArray();
        var payload = json.readTree(firstPage);
        assertEquals(0, new BigDecimal(payload.get("summary").get("total").asText()).compareTo(new BigDecimal("20.01")));
        byte[] workbookBytes = mvc.perform(get(EXPENSES + "/export").header(HttpHeaders.AUTHORIZATION, bearer(first)))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsByteArray();
        try (var workbook = new XSSFWorkbook(new ByteArrayInputStream(workbookBytes))) {
            var sheet = workbook.getSheet("Expenses");
            assertEquals(1004, sheet.getLastRowNum());
            assertEquals(20.01, sheet.getRow(sheet.getLastRowNum()).getCell(3).getNumericCellValue());
        }
        String cursor = payload.get("nextCursor").asText();
        String topId = payload.get("expenses").get(0).get("id").asText();
        mvc.perform(delete(EXPENSES + "/" + topId).header(HttpHeaders.AUTHORIZATION, bearer(first)))
                .andExpect(status().isOk());
        var older = mvc.perform(get(EXPENSES).header("X-Expense-Ledger", "1").header("X-Ledger-Cursor", cursor)
                        .header(HttpHeaders.AUTHORIZATION, bearer(first)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.expenses.length()").value(2))
                .andReturn().getResponse().getContentAsByteArray();
        var firstIds = new java.util.HashSet<String>();
        payload.get("expenses").forEach(row -> firstIds.add(row.get("id").asText()));
        json.readTree(older).get("expenses").forEach(row -> assertFalse(firstIds.contains(row.get("id").asText())));
        mvc.perform(get(EXPENSES).header("X-Expense-Ledger", "1").header("X-Ledger-Cursor", "invalid")
                        .header(HttpHeaders.AUTHORIZATION, bearer(first)))
                .andExpect(status().isBadRequest());
    }

    @Test
    @EnabledIfEnvironmentVariable(named = "AUTHORIZATION_TEST_MONGO_FAILPOINTS", matches = "true")
    void archiveInsertRollsBackIfDeletingExpensesFails() throws Exception {
        var admin = mongo.getMongoDatabase("admin");
        try {
            admin.runCommand(new Document("configureFailPoint", "failCommand")
                    .append("mode", new Document("times", 1))
                    .append("data", new Document("failCommands", List.of("delete"))
                            .append("appName", "expense-integrity-test").append("errorCode", 2)));
            mvc.perform(delete(EXPENSES).header(HttpHeaders.AUTHORIZATION, bearer(first)))
                    .andExpect(status().isInternalServerError())
                    .andExpect(jsonPath("$.message").value("An unexpected error occurred"));
        } finally {
            admin.runCommand(new Document("configureFailPoint", "failCommand").append("mode", "off"));
        }
        assertTrue(expenses.existsById(firstExpense.getId()));
        mvc.perform(get(EXPENSES + "/archives").header(HttpHeaders.AUTHORIZATION, bearer(first)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(1));
        for (int attempt = 0; attempt < 2; attempt++) {
            mvc.perform(delete(EXPENSES).header(HttpHeaders.AUTHORIZATION, bearer(first)))
                    .andExpect(status().isOk());
        }
        assertFalse(expenses.existsById(firstExpense.getId()));
        mvc.perform(get(EXPENSES + "/archives").header(HttpHeaders.AUTHORIZATION, bearer(first)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(2));
    }

    @Test
    @EnabledIfEnvironmentVariable(named = "AUTHORIZATION_TEST_MONGO_FAILPOINTS", matches = "true")
    void archiveSnapshotKeepsExpensesCreatedWhileClosing() throws Exception {
        var admin = mongo.getMongoDatabase("admin");
        try (var executor = Executors.newSingleThreadExecutor()) {
            Document enabled = admin.runCommand(new Document("configureFailPoint", "failCommand")
                    .append("mode", "alwaysOn")
                    .append("data", new Document("failCommands", List.of("delete"))
                            .append("appName", "expense-integrity-test")
                            .append("blockConnection", true).append("blockTimeMS", 2000)));
            try {
                var close = executor.submit(() -> mvc.perform(delete(EXPENSES)
                                .header(HttpHeaders.AUTHORIZATION, bearer(first)))
                        .andExpect(status().isOk()));
                long targetCount = ((Number) enabled.get("count")).longValue() + 1;
                admin.runCommand(new Document("waitForFailPoint", "failCommand")
                        .append("timesEntered", targetCount).append("maxTimeMS", 5000));
                Expense later = expense(first, "Added after snapshot", "Other", "3.00");
                close.get(10, TimeUnit.SECONDS);

                assertFalse(expenses.existsById(firstExpense.getId()));
                assertTrue(expenses.existsById(later.getId()));
                mvc.perform(get(EXPENSES + "/archives").header(HttpHeaders.AUTHORIZATION, bearer(first)))
                        .andExpect(status().isOk()).andExpect(jsonPath("$[0].totalAmount").value(10.0));
            } finally {
                admin.runCommand(new Document("configureFailPoint", "failCommand").append("mode", "off"));
            }
        }
    }

    @Test
    void xlsxPreservesHistoricalAmountsBeyondExcelNumericPrecision() throws Exception {
        Expense legacy = expense(first, "Historical expense", "Other", "123456789012345.67");
        byte[] bytes = mvc.perform(get(EXPENSES + "/export").header(HttpHeaders.AUTHORIZATION, bearer(first)))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsByteArray();
        try (var workbook = new XSSFWorkbook(new ByteArrayInputStream(bytes))) {
            var sheet = workbook.getSheet("Expenses");
            var historicalRow = sheet.getRow(1);
            assertEquals(legacy.getId(), historicalRow.getCell(0).getStringCellValue());
            assertEquals(CellType.STRING, historicalRow.getCell(3).getCellType());
            assertEquals("123456789012345.67", historicalRow.getCell(3).getStringCellValue());
            assertEquals("123456789012355.67", sheet.getRow(sheet.getLastRowNum()).getCell(3).getStringCellValue());
        }
    }

    private String createKeyed(User owner, String key, String body) throws Exception {
        byte[] response = mvc.perform(post(EXPENSES).header(HttpHeaders.AUTHORIZATION, bearer(owner))
                        .header("Idempotency-Key", key).contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.createRequestKey").doesNotExist())
                .andReturn().getResponse().getContentAsByteArray();
        return json.readTree(response).get("id").asText();
    }

    private void assertIndexKeys(String collection, String name, String dateField) {
        Document keys = index(collection, name).get("key", Document.class);
        assertEquals(List.of("ownerId", dateField, "_id"), List.copyOf(keys.keySet()));
        assertEquals(new Document("ownerId", 1).append(dateField, -1).append("_id", -1), keys);

        Document plan = mongo.getMongoDatabase().getCollection(collection)
                .find(new Document("ownerId", first.getId()))
                .sort(new Document(dateField, -1).append("_id", -1))
                .hintString(name)
                .explain().get("queryPlanner", Document.class).get("winningPlan", Document.class);
        assertTrue(plan.toJson().contains(name));
        assertFalse(plan.toJson().contains("\"stage\": \"SORT\""));
    }

    private Document index(String collection, String name) {
        for (Document entry : mongo.getMongoDatabase().getCollection(collection).listIndexes()) {
            if (name.equals(entry.getString("name"))) {
                return entry;
            }
        }
        throw new AssertionError("Missing index " + name);
    }

    private User user() {
        User user = new User();
        user.setEmail(UUID.randomUUID() + "@example.test");
        return users.save(user);
    }

    private Expense expense(User owner, String description, String category, String amount) {
        Expense expense = new Expense();
        expense.setOwnerId(owner.getId());
        expense.setDescription(description);
        expense.setCategory(category);
        expense.setAmount(new BigDecimal(amount));
        expense.setExpenseDate(LocalDate.of(2025, 1, 1));
        return expenses.save(expense);
    }

    private MonthlyArchive archive(User owner, String label) {
        MonthlyArchive archive = new MonthlyArchive();
        archive.setOwnerId(owner.getId());
        archive.setMonthLabel(label);
        archive.setTotalAmount(new BigDecimal("7.00"));
        archive.setCategoryBreakdown("{\"Other\":7.00}");
        archive.setArchivedDate(LocalDate.of(2025, 1, 1));
        return archives.save(archive);
    }

    private String bearer(User user) {
        return "Bearer " + jwtService.generateToken(user.getId());
    }
}
