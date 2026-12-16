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
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.bson.Document;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.data.mongodb.MongoDatabaseFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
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
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@EnabledIfEnvironmentVariable(named = "AUTHORIZATION_TEST_MONGO_PORT", matches = "[0-9]{1,5}")
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class ExpenseAuthorizationTest {

    private static final String EXPENSES = "/api/expenses";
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
                + "?serverSelectionTimeoutMS=2000&connectTimeoutMS=2000");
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
        when(savingsService.getSavingsSuggestion(Map.of("Food", 10.0))).thenReturn("First account insight");
        when(savingsService.getSavingsSuggestion(Map.of("Travel", 25.0))).thenReturn("Second account insight");
        mvc.perform(get(EXPENSES + "/insights").header(HttpHeaders.AUTHORIZATION, bearer(first)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.suggestion").value("First account insight"));
        mvc.perform(get(EXPENSES + "/insights").header(HttpHeaders.AUTHORIZATION, bearer(second)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.suggestion").value("Second account insight"));
        verify(savingsService).getSavingsSuggestion(Map.of("Food", 10.0));
        verify(savingsService).getSavingsSuggestion(Map.of("Travel", 25.0));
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
    void manualAndReceiptCreationUseVerifiedOwnerAndServerIssuedIds() throws Exception {
        when(categoryService.categorize(any(String.class))).thenReturn("Other");
        when(screenshotService.extractExpenseFromImage(any(MultipartFile.class)))
                .thenReturn(Map.of("description", "Receipt fixture", "amount", "4.25", "ownerId", second.getId()));
        String body = json.writeValueAsString(Map.of("description", "Manual fixture", "amount", 5,
                "ownerId", second.getId(), "id", secondExpense.getId()));
        byte[] manual = mvc.perform(post(EXPENSES).header(HttpHeaders.AUTHORIZATION, bearer(first))
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsByteArray();
        var image = new MockMultipartFile("image", "fixture.png", "image/png", new byte[] {1});
        byte[] receipt = mvc.perform(multipart(EXPENSES + "/from-screenshot").file(image)
                        .header(HttpHeaders.AUTHORIZATION, bearer(first)).param("ownerId", second.getId()))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsByteArray();

        for (byte[] response : new byte[][] {manual, receipt}) {
            String createdId = json.readTree(response).get("id").asText();
            assertEquals(first.getId(), expenses.findById(createdId).orElseThrow().getOwnerId());
        }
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
