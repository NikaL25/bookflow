package com.bookflow.library;

import com.bookflow.library.author.entity.Author;
import com.bookflow.library.author.repository.AuthorRepository;
import com.bookflow.library.book.entity.Book;
import com.bookflow.library.book.repository.BookRepository;
import com.bookflow.library.category.entity.Category;
import com.bookflow.library.category.repository.CategoryRepository;
import com.bookflow.library.inventory.entity.BookCopy;
import com.bookflow.library.inventory.entity.BookCopyStatus;
import com.bookflow.library.inventory.repository.BookCopyRepository;
import com.bookflow.library.loan.entity.Loan;
import com.bookflow.library.loan.entity.LoanStatus;
import com.bookflow.library.loan.repository.LoanRepository;
import com.bookflow.library.loan.service.LoanOverdueService;
import com.bookflow.library.reservation.entity.Reservation;
import com.bookflow.library.reservation.entity.ReservationStatus;
import com.bookflow.library.reservation.repository.ReservationRepository;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.cache.CacheManager;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyFactory;
import java.security.interfaces.RSAPrivateKey;
import java.security.spec.PKCS8EncodedKeySpec;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.Base64;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Testcontainers
class LoanManagementIntegrationTest {

    private static final String TEST_REDIS_PASSWORD = "loan-mgmt-test-redis-pwd";

    @Container
    @ServiceConnection
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16-alpine")
            .withDatabaseName("library_db")
            .withUsername("library_user")
            .withPassword("library_test_pwd");

    @Container
    static GenericContainer<?> redis = new GenericContainer<>("redis:7-alpine")
            .withExposedPorts(6379)
            .withCommand("redis-server", "--requirepass", TEST_REDIS_PASSWORD);

    private static RSAPrivateKey signingKey;
    private static String adminToken;

    @BeforeAll
    static void initKeys() throws Exception {
        Path keysDir = Path.of("").toAbsolutePath().resolve("../../infrastructure/keys").normalize();
        String pem = Files.readString(keysDir.resolve("private.pem"), StandardCharsets.UTF_8)
                .replace("-----BEGIN PRIVATE KEY-----", "")
                .replace("-----END PRIVATE KEY-----", "")
                .replaceAll("\\s+", "");
        signingKey = (RSAPrivateKey) KeyFactory.getInstance("RSA")
                .generatePrivate(new PKCS8EncodedKeySpec(Base64.getDecoder().decode(pem)));

        adminToken = signToken(UUID.randomUUID(), List.of("USER", "ADMIN"));
    }

    @DynamicPropertySource
    static void registerDynamicProperties(DynamicPropertyRegistry registry) {
        Path keysDir = Path.of("").toAbsolutePath().resolve("../../infrastructure/keys").normalize();
        registry.add("app.jwt.public-key-location", () -> keysDir.resolve("public.pem").toUri().toString());
        registry.add("app.jwt.issuer", () -> "bookflow-auth-service");
        registry.add("spring.data.redis.host", redis::getHost);
        registry.add("spring.data.redis.port", () -> redis.getMappedPort(6379));
        registry.add("spring.data.redis.password", () -> TEST_REDIS_PASSWORD);
    }

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private LoanRepository loanRepository;

    @Autowired
    private ReservationRepository reservationRepository;

    @Autowired
    private BookCopyRepository bookCopyRepository;

    @Autowired
    private BookRepository bookRepository;

    @Autowired
    private AuthorRepository authorRepository;

    @Autowired
    private CategoryRepository categoryRepository;

    @Autowired
    private LoanOverdueService loanOverdueService;

    @Autowired
    private CacheManager cacheManager;

    private Author author;
    private Category category;

    @BeforeEach
    void setUp() {
        loanRepository.deleteAll();
        reservationRepository.deleteAll();
        bookCopyRepository.deleteAll();
        bookRepository.deleteAll();
        authorRepository.deleteAll();
        categoryRepository.deleteAll();
        cacheManager.getCacheNames().forEach(name -> {
            var cache = cacheManager.getCache(name);
            if (cache != null) {
                cache.clear();
            }
        });

        author = authorRepository.saveAndFlush(Author.builder()
                .firstName("Martin")
                .lastName("Kleppmann")
                .build());
        category = categoryRepository.saveAndFlush(Category.builder()
                .name("Distributed Systems")
                .build());
    }

    @Test
    void fullReservationToIssuanceToReturnToFifoQueueAdvancementWorkflow() throws Exception {
        Book book = createBook("978-1449373320", "Designing Data-Intensive Applications");
        BookCopy copy = createCopy(book, "DDIA-001");

        UUID userA = UUID.randomUUID();
        UUID userB = UUID.randomUUID();
        String tokenA = signToken(userA, List.of("USER"));
        String tokenB = signToken(userB, List.of("USER"));

        // 1. User A reserves available copy -> READY_FOR_PICKUP
        UUID resAId = reserveViaApi(tokenA, book.getId(), "READY_FOR_PICKUP");
        // 2. User B joins FIFO queue -> WAITING
        UUID resBId = reserveViaApi(tokenB, book.getId(), "WAITING");

        // 3. Regular USER cannot issue loans (403)
        mockMvc.perform(post("/api/admin/loans/issue")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenA)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "userId", userA,
                                "reservationId", resAId
                        ))))
                .andExpect(status().isForbidden());

        // 4. Invalid reservation ownership rejected (ADMIN tries issuing User A's reservation to User B -> 409)
        mockMvc.perform(post("/api/admin/loans/issue")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "userId", userB,
                                "reservationId", resAId
                        ))))
                .andExpect(status().isConflict());

        // 5. ADMIN issues User A's READY_FOR_PICKUP reservation -> 201 Created
        MvcResult issueRes = mockMvc.perform(post("/api/admin/loans/issue")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "userId", userA,
                                "reservationId", resAId
                        ))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.userId").value(userA.toString()))
                .andExpect(jsonPath("$.bookCopyId").value(copy.getId().toString()))
                .andExpect(jsonPath("$.reservationId").value(resAId.toString()))
                .andExpect(jsonPath("$.status").value("ACTIVE"))
                .andExpect(jsonPath("$.renewalCount").value(0))
                .andReturn();

        UUID loanId = extractId(issueRes);
        Loan persistedLoan = loanRepository.findById(loanId).orElseThrow();
        assertThat(persistedLoan.getDueDate()).isEqualTo(persistedLoan.getIssuedAt().plusDays(14));
        assertThat(bookCopyRepository.findById(copy.getId()).orElseThrow().getStatus()).isEqualTo(BookCopyStatus.LOANED);
        assertThat(reservationRepository.findById(resAId).orElseThrow().getStatus()).isEqualTo(ReservationStatus.FULFILLED);

        // 6. Duplicate issuance of the same reservation rejected (409)
        mockMvc.perform(post("/api/admin/loans/issue")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "userId", userA,
                                "reservationId", resAId
                        ))))
                .andExpect(status().isConflict());

        // 7. User B cannot view User A's loan (403)
        mockMvc.perform(get("/api/loans/" + loanId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenB))
                .andExpect(status().isForbidden());

        // 8. User A cannot renew while User B is waiting in queue (409)
        mockMvc.perform(post("/api/loans/" + loanId + "/renew")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenA))
                .andExpect(status().isConflict());

        // 9. ADMIN registers return -> Loan RETURNED, copy reassigned to User B (READY_FOR_PICKUP + copy RESERVED)
        mockMvc.perform(post("/api/admin/loans/" + loanId + "/return")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("RETURNED"))
                .andExpect(jsonPath("$.returnedAt").isNotEmpty());

        assertThat(bookCopyRepository.findById(copy.getId()).orElseThrow().getStatus()).isEqualTo(BookCopyStatus.RESERVED);
        Reservation promotedB = reservationRepository.findWithDetailsById(resBId).orElseThrow();
        assertThat(promotedB.getStatus()).isEqualTo(ReservationStatus.READY_FOR_PICKUP);
        assertThat(promotedB.getAssignedCopy().getId()).isEqualTo(copy.getId());

        // 10. Duplicate return rejected (409)
        mockMvc.perform(patch("/api/admin/loans/" + loanId + "/return")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
                .andExpect(status().isConflict());

        // 11. Loan history preserved on GET /api/loans/my
        mockMvc.perform(get("/api/loans/my")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenA))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.content[0].status").value("RETURNED"));
    }

    @Test
    void enforcesDirectIssuanceUnavailabilityExpiredReservationAndRenewalLimits() throws Exception {
        Book emptyBook = createBook("978-0134685991", "No Copy Book");
        Book book = createBook("978-0132350884", "Clean Code");
        BookCopy copy = createCopy(book, "CC-100");
        BookCopy copy2 = createCopy(book, "CC-101");

        UUID userId = UUID.randomUUID();
        String userToken = signToken(userId, List.of("USER"));

        // Issuance without an available copy rejected (409)
        mockMvc.perform(post("/api/admin/loans/issue")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "userId", userId,
                                "bookId", emptyBook.getId()
                        ))))
                .andExpect(status().isConflict());

        // Issuance of an expired READY_FOR_PICKUP reservation rejected (409)
        LocalDateTime past = LocalDateTime.now(ZoneOffset.UTC).minusHours(50);
        copy2.setStatus(BookCopyStatus.RESERVED);
        bookCopyRepository.saveAndFlush(copy2);
        Reservation expiredRes = reservationRepository.saveAndFlush(Reservation.builder()
                .userId(userId)
                .book(book)
                .assignedCopy(copy2)
                .status(ReservationStatus.READY_FOR_PICKUP)
                .createdAt(past.minusHours(1))
                .assignedAt(past)
                .expiresAt(past.plusHours(48))
                .build());

        mockMvc.perform(post("/api/admin/loans/issue")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "userId", userId,
                                "reservationId", expiredRes.getId()
                        ))))
                .andExpect(status().isConflict());

        // Direct issuance of available copy succeeds
        MvcResult directRes = mockMvc.perform(post("/api/admin/loans/issue")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "userId", userId,
                                "bookCopyId", copy.getId()
                        ))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("ACTIVE"))
                .andReturn();

        UUID loanId = extractId(directRes);
        LocalDateTime initialDueDate = loanRepository.findById(loanId).orElseThrow().getDueDate();

        // Renewal 1 & Renewal 2 succeed (+7 days each)
        mockMvc.perform(post("/api/loans/" + loanId + "/renew")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + userToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.renewalCount").value(1));

        mockMvc.perform(post("/api/loans/" + loanId + "/renew")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + userToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.renewalCount").value(2));

        assertThat(loanRepository.findById(loanId).orElseThrow().getDueDate())
                .isEqualTo(initialDueDate.plusDays(14));

        // Renewal 3 exceeds configured limit (2) -> 422 Unprocessable Entity
        mockMvc.perform(post("/api/loans/" + loanId + "/renew")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + userToken))
                .andExpect(status().isUnprocessableEntity());

        // Return loan, then renewal of returned loan rejected (409)
        mockMvc.perform(post("/api/admin/loans/" + loanId + "/return")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
                .andExpect(status().isOk());

        mockMvc.perform(post("/api/loans/" + loanId + "/renew")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + userToken))
                .andExpect(status().isConflict());
    }

    @Test
    void detectsOverdueLoansPreservesDatesOnReturnAndComputesStatistics() throws Exception {
        Book book = createBook("978-0321125217", "Domain-Driven Design");
        BookCopy copy1 = createCopy(book, "DDD-001");
        BookCopy copy2 = createCopy(book, "DDD-002");

        UUID userId = UUID.randomUUID();
        String userToken = signToken(userId, List.of("USER"));

        // Create an ACTIVE loan whose dueDate is already in the past
        copy1.setStatus(BookCopyStatus.LOANED);
        bookCopyRepository.saveAndFlush(copy1);
        LocalDateTime issued = LocalDateTime.now(ZoneOffset.UTC).minusDays(20);
        LocalDateTime originalDue = issued.plusDays(14);
        Loan pastDueLoan = loanRepository.saveAndFlush(Loan.builder()
                .userId(userId)
                .bookCopy(copy1)
                .issuedAt(issued)
                .dueDate(originalDue)
                .renewalCount(0)
                .status(LoanStatus.ACTIVE)
                .createdAt(issued)
                .build());

        // Overdue sweep transitions to OVERDUE and is idempotent on repeat
        assertThat(loanOverdueService.processOverdueLoans()).isEqualTo(1);
        assertThat(loanOverdueService.processOverdueLoans()).isZero();

        // Overdue loan cannot be renewed (409)
        mockMvc.perform(post("/api/loans/" + pastDueLoan.getId() + "/renew")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + userToken))
                .andExpect(status().isConflict());

        // Admin views overdue list & statistics; regular USER denied (403)
        mockMvc.perform(get("/api/admin/loans/overdue")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + userToken))
                .andExpect(status().isForbidden());

        mockMvc.perform(get("/api/admin/loans/overdue")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.content[0].status").value("OVERDUE"));

        mockMvc.perform(get("/api/admin/loans/statistics")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalBooks").value(1))
                .andExpect(jsonPath("$.totalCopies").value(2))
                .andExpect(jsonPath("$.availableCopies").value(1))
                .andExpect(jsonPath("$.loanedCopies").value(1))
                .andExpect(jsonPath("$.overdueLoans").value(1))
                .andExpect(jsonPath("$.activeLoans").value(0));

        // Returning an OVERDUE loan marks it RETURNED while retaining original issuedAt and dueDate
        mockMvc.perform(post("/api/admin/loans/" + pastDueLoan.getId() + "/return")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("RETURNED"));

        Loan returned = loanRepository.findById(pastDueLoan.getId()).orElseThrow();
        assertThat(returned.getIssuedAt()).isEqualToIgnoringNanos(issued);
        assertThat(returned.getDueDate()).isEqualToIgnoringNanos(originalDue);
        assertThat(returned.getReturnedAt()).isNotNull();
        assertThat(copy2.getId()).isNotNull();
    }

    @Test
    void enforcesPostgresPartialUniqueConstraintsForActiveLoansAndReservations() {
        Book book = createBook("978-0201633610", "Design Patterns");
        BookCopy copy = createCopy(book, "DP-001");
        LocalDateTime now = LocalDateTime.now(ZoneOffset.UTC);

        Reservation res = reservationRepository.saveAndFlush(Reservation.builder()
                .userId(UUID.randomUUID())
                .book(book)
                .assignedCopy(copy)
                .status(ReservationStatus.FULFILLED)
                .createdAt(now.minusHours(2))
                .assignedAt(now.minusHours(1))
                .expiresAt(now.plusHours(47))
                .fulfilledAt(now)
                .build());

        loanRepository.saveAndFlush(Loan.builder()
                .userId(res.getUserId())
                .bookCopy(copy)
                .reservation(res)
                .issuedAt(now)
                .dueDate(now.plusDays(14))
                .renewalCount(0)
                .status(LoanStatus.ACTIVE)
                .createdAt(now)
                .build());

        // uk_loans_active_copy blocks second active loan for same physical copy
        assertThatThrownBy(() -> loanRepository.saveAndFlush(Loan.builder()
                .userId(UUID.randomUUID())
                .bookCopy(copy)
                .issuedAt(now.plusSeconds(1))
                .dueDate(now.plusDays(14))
                .renewalCount(0)
                .status(LoanStatus.ACTIVE)
                .createdAt(now.plusSeconds(1))
                .build()))
                .isInstanceOf(DataIntegrityViolationException.class);

        // uk_loans_reservation_id blocks second loan for same reservation even on another copy
        BookCopy otherCopy = createCopy(book, "DP-002");
        assertThatThrownBy(() -> loanRepository.saveAndFlush(Loan.builder()
                .userId(res.getUserId())
                .bookCopy(otherCopy)
                .reservation(res)
                .issuedAt(now.plusSeconds(2))
                .dueDate(now.plusDays(14))
                .renewalCount(0)
                .status(LoanStatus.ACTIVE)
                .createdAt(now.plusSeconds(2))
                .build()))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    private Book createBook(String isbn, String title) {
        return bookRepository.saveAndFlush(Book.builder()
                .isbn(isbn)
                .title(title)
                .author(author)
                .category(category)
                .publicationYear(2020)
                .archived(false)
                .build());
    }

    private BookCopy createCopy(Book book, String code) {
        return bookCopyRepository.saveAndFlush(BookCopy.builder()
                .book(book)
                .inventoryCode(code)
                .status(BookCopyStatus.AVAILABLE)
                .build());
    }

    private UUID reserveViaApi(String token, UUID bookId, String expectedStatus) throws Exception {
        MvcResult res = mockMvc.perform(post("/api/reservations")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("bookId", bookId))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value(expectedStatus))
                .andReturn();
        return extractId(res);
    }

    private UUID extractId(MvcResult result) throws Exception {
        JsonNode node = objectMapper.readTree(result.getResponse().getContentAsString());
        return UUID.fromString(node.get("id").asText());
    }

    private static String signToken(UUID userId, List<String> roles) throws Exception {
        Instant now = Instant.now();
        JWTClaimsSet claims = new JWTClaimsSet.Builder()
                .subject(userId.toString())
                .issuer("bookflow-auth-service")
                .issueTime(Date.from(now))
                .expirationTime(Date.from(now.plusSeconds(900)))
                .jwtID(UUID.randomUUID().toString())
                .claim("email", "loan.test@bookflow.local")
                .claim("roles", roles)
                .build();
        SignedJWT signedJWT = new SignedJWT(new JWSHeader(JWSAlgorithm.RS256), claims);
        signedJWT.sign(new RSASSASigner(signingKey));
        return signedJWT.serialize();
    }
}
