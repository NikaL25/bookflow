package com.bookflow.library;

import com.bookflow.library.author.dto.AuthorPatchRequest;
import com.bookflow.library.author.entity.Author;
import com.bookflow.library.author.repository.AuthorRepository;
import com.bookflow.library.author.service.AuthorService;
import com.bookflow.library.book.entity.Book;
import com.bookflow.library.book.repository.BookRepository;
import com.bookflow.library.book.request.BookUpdateRequest;
import com.bookflow.library.book.response.BookAvailabilityCounts;
import com.bookflow.library.book.response.BookResponse;
import com.bookflow.library.book.service.BookAvailabilityService;
import com.bookflow.library.book.service.BookService;
import com.bookflow.library.category.dto.CategoryPatchRequest;
import com.bookflow.library.category.entity.Category;
import com.bookflow.library.category.repository.CategoryRepository;
import com.bookflow.library.category.service.CategoryService;
import com.bookflow.library.common.CatalogCacheInvalidator;
import com.bookflow.library.common.PageResponse;
import com.bookflow.library.inventory.dto.BookCopyCreateRequest;
import com.bookflow.library.inventory.dto.BookCopyStatusUpdateRequest;
import com.bookflow.library.inventory.entity.BookCopy;
import com.bookflow.library.inventory.entity.BookCopyStatus;
import com.bookflow.library.inventory.repository.BookCopyRepository;
import com.bookflow.library.inventory.service.BookCopyService;
import com.bookflow.library.loan.dto.LoanRequest;
import com.bookflow.library.loan.dto.LoanResponse;
import com.bookflow.library.loan.repository.LoanRepository;
import com.bookflow.library.loan.service.LoanService;
import com.bookflow.library.reservation.dto.ReservationRequest;
import com.bookflow.library.reservation.dto.ReservationResponse;
import com.bookflow.library.reservation.repository.ReservationRepository;
import com.bookflow.library.reservation.service.ReservationService;
import com.bookflow.library.security.AuthenticatedUser;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import jakarta.persistence.EntityManagerFactory;
import org.hibernate.SessionFactory;
import org.hibernate.stat.Statistics;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.cache.CacheManager;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.redis.connection.RedisConnection;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.net.ServerSocket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyFactory;
import java.security.interfaces.RSAPrivateKey;
import java.security.spec.PKCS8EncodedKeySpec;
import java.time.Instant;
import java.util.Base64;
import java.util.Date;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = "spring.jpa.properties.hibernate.generate_statistics=true")
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Testcontainers
class RedisCachingAndPerformanceIntegrationTest {

    private static final String TEST_REDIS_PASSWORD = "phase9-cache-redis-pwd";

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
    private static String userToken;

    @BeforeAll
    static void initKeys() throws Exception {
        Path keysDir = Path.of("").toAbsolutePath().resolve("../../infrastructure/keys").normalize();
        String pem = Files.readString(keysDir.resolve("private.pem"), StandardCharsets.UTF_8)
                .replace("-----BEGIN PRIVATE KEY-----", "")
                .replace("-----END PRIVATE KEY-----", "")
                .replaceAll("\\s+", "");
        signingKey = (RSAPrivateKey) KeyFactory.getInstance("RSA")
                .generatePrivate(new PKCS8EncodedKeySpec(Base64.getDecoder().decode(pem)));
        userToken = signToken(UUID.randomUUID(), List.of("USER"));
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
    private EntityManagerFactory entityManagerFactory;

    @Autowired
    private RedisConnectionFactory redisConnectionFactory;

    @Autowired
    private CacheManager cacheManager;

    @Autowired
    private CatalogCacheInvalidator cacheInvalidator;

    @Autowired
    private TransactionTemplate transactionTemplate;

    @Autowired
    private BookService bookService;

    @Autowired
    private BookAvailabilityService bookAvailabilityService;

    @Autowired
    private AuthorService authorService;

    @Autowired
    private CategoryService categoryService;

    @Autowired
    private BookCopyService bookCopyService;

    @Autowired
    private ReservationService reservationService;

    @Autowired
    private LoanService loanService;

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
        clearAllCaches();

        author = authorRepository.saveAndFlush(Author.builder()
                .firstName("Eric")
                .lastName("Evans")
                .biography("Author of Domain-Driven Design")
                .build());
        category = categoryRepository.saveAndFlush(Category.builder()
                .name("Software Design")
                .description("Architecture and domain modeling")
                .build());
    }

    @Test
    void firstReadPopulatesRedisSecondReadHitsCacheWithZeroSqlAndConfiguredTtls() throws Exception {
        Book book = createBook("978-0321125217", "Domain-Driven Design", author, category);
        createCopy(book, "DDD-001", BookCopyStatus.AVAILABLE);

        Statistics stats = hibernateStats(entityManagerFactory);

        // 1) Individual book GET populates both `books` and `bookAvailability` caches
        stats.clear();
        mockMvc.perform(get("/api/books/{id}", book.getId())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + userToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.title").value("Domain-Driven Design"))
                .andExpect(jsonPath("$.availableCopies").value(1));
        assertThat(stats.getPrepareStatementCount()).isGreaterThan(0);

        String bookKey = "bookflow:library:books::" + book.getId();
        String availabilityKey = "bookflow:library:bookAvailability::" + book.getId();
        assertRedisJsonKeyWithTtlRange(bookKey, "Domain-Driven Design", 250, 300);
        assertRedisJsonKeyWithTtlRange(availabilityKey, "availableCopies", 1, 45);

        stats.clear();
        mockMvc.perform(get("/api/books/{id}", book.getId())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + userToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.title").value("Domain-Driven Design"))
                .andExpect(jsonPath("$.availableCopies").value(1));
        assertThat(stats.getPrepareStatementCount()).isZero();

        // Direct availability service read is also a 0-SQL Redis hit
        stats.clear();
        BookAvailabilityCounts cachedCounts = bookAvailabilityService.computeForBook(book.getId());
        assertThat(cachedCounts.availableCopies()).isEqualTo(1);
        assertThat(stats.getPrepareStatementCount()).isZero();

        // 2) Book catalog search populates `bookCatalog` cache with <= 120s TTL
        stats.clear();
        mockMvc.perform(get("/api/books?query=domain&page=0&size=10&sort=title,asc")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + userToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].title").value("Domain-Driven Design"));
        assertThat(stats.getPrepareStatementCount()).isGreaterThan(0);

        stats.clear();
        mockMvc.perform(get("/api/books?query=domain&page=0&size=10&sort=title,asc")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + userToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].title").value("Domain-Driven Design"));
        assertThat(stats.getPrepareStatementCount()).isZero();

        // 3) Author detail & list caches (<= 900s TTL)
        stats.clear();
        mockMvc.perform(get("/api/authors/{id}", author.getId())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + userToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.lastName").value("Evans"));
        assertThat(stats.getPrepareStatementCount()).isGreaterThan(0);
        assertRedisJsonKeyWithTtlRange("bookflow:library:authors::" + author.getId(), "Evans", 850, 900);

        stats.clear();
        mockMvc.perform(get("/api/authors/{id}", author.getId())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + userToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.lastName").value("Evans"));
        assertThat(stats.getPrepareStatementCount()).isZero();

        stats.clear();
        mockMvc.perform(get("/api/authors?page=0&size=10&sort=lastName,asc")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + userToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].lastName").value("Evans"));
        assertThat(stats.getPrepareStatementCount()).isGreaterThan(0);

        stats.clear();
        mockMvc.perform(get("/api/authors?page=0&size=10&sort=lastName,asc")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + userToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].lastName").value("Evans"));
        assertThat(stats.getPrepareStatementCount()).isZero();

        // 4) Category detail & list caches (<= 1800s TTL)
        stats.clear();
        mockMvc.perform(get("/api/categories/{id}", category.getId())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + userToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("Software Design"));
        assertThat(stats.getPrepareStatementCount()).isGreaterThan(0);
        assertRedisJsonKeyWithTtlRange("bookflow:library:categories::" + category.getId(), "Software Design", 1750, 1800);

        stats.clear();
        mockMvc.perform(get("/api/categories/{id}", category.getId())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + userToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("Software Design"));
        assertThat(stats.getPrepareStatementCount()).isZero();

        stats.clear();
        mockMvc.perform(get("/api/categories?page=0&size=10&sort=name,asc")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + userToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].name").value("Software Design"));
        assertThat(stats.getPrepareStatementCount()).isGreaterThan(0);

        stats.clear();
        mockMvc.perform(get("/api/categories?page=0&size=10&sort=name,asc")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + userToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].name").value("Software Design"));
        assertThat(stats.getPrepareStatementCount()).isZero();
    }

    @Test
    void catalogSearchExecutesBoundedQueriesWithoutNPlusOneAndServesSecondPageFromCache() throws Exception {
        Author author2 = authorRepository.saveAndFlush(Author.builder().firstName("Martin").lastName("Fowler").build());
        Category category2 = categoryRepository.saveAndFlush(Category.builder().name("Refactoring").build());

        for (int i = 1; i <= 10; i++) {
            Book b = createBook(
                    String.format("978-00000000%02d", i),
                    String.format("Catalog Book %02d", i),
                    i % 2 == 0 ? author : author2,
                    i % 2 == 0 ? category : category2
            );
            createCopy(b, "PERF-" + i + "-A", BookCopyStatus.AVAILABLE);
            createCopy(b, "PERF-" + i + "-B", BookCopyStatus.MAINTENANCE);
        }

        clearAllCaches();
        Statistics stats = hibernateStats(entityManagerFactory);
        stats.clear();

        mockMvc.perform(get("/api/books?page=0&size=20&sort=title,asc")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + userToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(10))
                .andExpect(jsonPath("$.content.length()").value(10))
                .andExpect(jsonPath("$.content[0].totalCopies").value(2))
                .andExpect(jsonPath("$.content[0].availableCopies").value(1))
                .andExpect(jsonPath("$.content[0].maintenanceCopies").value(1));

        // 1 paged fetch with @EntityGraph(author, category) + optional 1 count + 1 batch availability GROUP BY <= 3
        long uncachedSqlCount = stats.getPrepareStatementCount();
        assertThat(uncachedSqlCount).isBetween(2L, 3L);

        // Second call serves entire 10-book page directly from Redis with 0 SQL statements
        stats.clear();
        mockMvc.perform(get("/api/books?page=0&size=20&sort=title,asc")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + userToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(10));
        assertThat(stats.getPrepareStatementCount()).isZero();
    }

    @Test
    void cacheEntriesExpireAfterConfiguredTtl() throws Exception {
        Book book = createBook("978-0134685991", "Effective Java", author, category);
        createCopy(book, "EJ-001", BookCopyStatus.AVAILABLE);

        try (ConfigurableApplicationContext shortTtlCtx = startSecondaryContext(
                "library-service-ttl",
                "--app.cache.book-details-ttl-seconds=2",
                "--app.cache.availability-ttl-seconds=2"
        )) {
            BookService shortTtlBookService = shortTtlCtx.getBean(BookService.class);
            Statistics ctxStats = hibernateStats(shortTtlCtx.getBean(EntityManagerFactory.class));

            ctxStats.clear();
            assertThat(shortTtlBookService.getById(book.getId()).title()).isEqualTo("Effective Java");
            assertThat(ctxStats.getPrepareStatementCount()).isGreaterThan(0);

            // Immediate repeat hits Redis (0 SQL)
            ctxStats.clear();
            assertThat(shortTtlBookService.getById(book.getId()).title()).isEqualTo("Effective Java");
            assertThat(ctxStats.getPrepareStatementCount()).isZero();

            // Wait past 2-second TTL
            Thread.sleep(2400);

            assertThat(redisKeyExists("bookflow:library:books::" + book.getId())).isFalse();
            assertThat(redisKeyExists("bookflow:library:bookAvailability::" + book.getId())).isFalse();

            // Subsequent read re-queries PostgreSQL and repopulates Redis
            ctxStats.clear();
            assertThat(shortTtlBookService.getById(book.getId()).title()).isEqualTo("Effective Java");
            assertThat(ctxStats.getPrepareStatementCount()).isGreaterThan(0);
            assertThat(redisKeyExists("bookflow:library:books::" + book.getId())).isTrue();
        }
    }

    @Test
    void bookAuthorCategoryAndInventoryMutationsInvalidateDependentCaches() {
        Book book = createBook("978-0201633610", "Design Patterns", author, category);
        BookCopy copy1 = createCopy(book, "DP-001", BookCopyStatus.AVAILABLE);
        PageRequest pageable = PageRequest.of(0, 10, Sort.by("title").ascending());

        // Warm all relevant caches
        assertThat(bookService.getById(book.getId()).title()).isEqualTo("Design Patterns");
        assertThat(bookService.search(null, null, null, null, null, null, null, false, pageable).content()).hasSize(1);
        assertThat(bookAvailabilityService.computeForBook(book.getId()).availableCopies()).isEqualTo(1);
        assertThat(authorService.getById(author.getId()).lastName()).isEqualTo("Evans");
        assertThat(categoryService.getById(category.getId()).name()).isEqualTo("Software Design");

        // 1) Book PATCH invalidates book detail & catalog search
        bookService.patch(book.getId(), new BookUpdateRequest(null, "Design Patterns (2nd Ed)", null, null, null, null, null));
        assertThat(bookService.getById(book.getId()).title()).isEqualTo("Design Patterns (2nd Ed)");
        assertThat(bookService.search(null, null, null, null, null, null, null, false, pageable)
                .content().getFirst().title()).isEqualTo("Design Patterns (2nd Ed)");

        // 2) Author PATCH invalidates author caches AND dependent book/search caches
        authorService.patch(author.getId(), new AuthorPatchRequest(null, "Gamma", null, null));
        assertThat(authorService.getById(author.getId()).lastName()).isEqualTo("Gamma");
        assertThat(bookService.getById(book.getId()).author().lastName()).isEqualTo("Gamma");
        assertThat(bookService.search(null, null, null, null, null, null, null, false, pageable)
                .content().getFirst().author().lastName()).isEqualTo("Gamma");

        // 3) Category PATCH invalidates category caches AND dependent book/search caches
        categoryService.patch(category.getId(), new CategoryPatchRequest("Object-Oriented Design", null));
        assertThat(categoryService.getById(category.getId()).name()).isEqualTo("Object-Oriented Design");
        assertThat(bookService.getById(book.getId()).category().name()).isEqualTo("Object-Oriented Design");
        assertThat(bookService.search(null, null, null, null, null, null, null, false, pageable)
                .content().getFirst().category().name()).isEqualTo("Object-Oriented Design");

        // 4) Copy creation invalidates availability, book details, and catalog search
        var copy2 = bookCopyService.addCopy(book.getId(), new BookCopyCreateRequest("DP-002"));
        assertThat(bookAvailabilityService.computeForBook(book.getId()).availableCopies()).isEqualTo(2);
        assertThat(bookService.getById(book.getId()).totalCopies()).isEqualTo(2);

        // 5) Copy status change invalidates availability & book details
        bookCopyService.updateStatus(copy2.id(), new BookCopyStatusUpdateRequest(BookCopyStatus.MAINTENANCE));
        BookResponse afterMaintenance = bookService.getById(book.getId());
        assertThat(afterMaintenance.availableCopies()).isEqualTo(1);
        assertThat(afterMaintenance.maintenanceCopies()).isEqualTo(1);

        // 6) Copy deletion invalidates availability & book details
        bookCopyService.deleteCopy(copy2.id());
        assertThat(bookService.getById(book.getId()).totalCopies()).isEqualTo(1);
        assertThat(bookAvailabilityService.computeForBook(book.getId()).maintenanceCopies()).isZero();

        // 7) Book archive (soft delete because copy1 exists) invalidates book details & catalog search
        bookService.deleteOrArchive(book.getId());
        assertThat(bookService.getById(book.getId()).archived()).isTrue();
        assertThat(bookService.search(null, null, null, null, null, null, null, false, pageable).content()).isEmpty();
        assertThat(copy1.getId()).isNotNull();
    }

    @Test
    void reservationAllocationCancellationLoanIssuanceAndReturnInvalidateAvailabilityCaches() {
        Book book = createBook("978-0132350884", "Clean Code", author, category);
        createCopy(book, "CC-001", BookCopyStatus.AVAILABLE);
        UUID readerId = UUID.randomUUID();
        AuthenticatedUser reader = new AuthenticatedUser(readerId, "reader@bookflow.local", Set.of("USER"));

        // Warm caches
        assertThat(bookService.getById(book.getId()).availableCopies()).isEqualTo(1);
        assertThat(bookAvailabilityService.computeForBook(book.getId()).availableCopies()).isEqualTo(1);

        // 1) Reservation allocation (AVAILABLE -> RESERVED) invalidates caches
        ReservationResponse readyReservation = reservationService.createReservation(
                readerId, new ReservationRequest(book.getId()));
        BookResponse afterReserve = bookService.getById(book.getId());
        assertThat(afterReserve.availableCopies()).isZero();
        assertThat(afterReserve.reservedCopies()).isEqualTo(1);
        assertThat(bookAvailabilityService.computeForBook(book.getId()).reservedCopies()).isEqualTo(1);

        // 2) Reservation cancellation (RESERVED -> AVAILABLE) invalidates caches
        reservationService.cancelReservation(readyReservation.id(), reader);
        BookResponse afterCancel = bookService.getById(book.getId());
        assertThat(afterCancel.availableCopies()).isEqualTo(1);
        assertThat(afterCancel.reservedCopies()).isZero();

        // 3) Re-reserve + Loan issuance (RESERVED -> LOANED) invalidates caches
        ReservationResponse reservation2 = reservationService.createReservation(
                readerId, new ReservationRequest(book.getId()));
        assertThat(bookService.getById(book.getId()).reservedCopies()).isEqualTo(1);

        LoanResponse loan = loanService.issueLoan(new LoanRequest(readerId, reservation2.id(), null, null));
        BookResponse afterIssue = bookService.getById(book.getId());
        assertThat(afterIssue.reservedCopies()).isZero();
        assertThat(afterIssue.loanedCopies()).isEqualTo(1);
        assertThat(bookAvailabilityService.computeForBook(book.getId()).loanedCopies()).isEqualTo(1);

        // 4) Loan return (LOANED -> AVAILABLE) invalidates caches
        loanService.returnLoan(loan.id());
        BookResponse afterReturn = bookService.getById(book.getId());
        assertThat(afterReturn.loanedCopies()).isZero();
        assertThat(afterReturn.availableCopies()).isEqualTo(1);
        assertThat(bookAvailabilityService.computeForBook(book.getId()).availableCopies()).isEqualTo(1);
    }

    @Test
    void transactionRollbackPreservesCachedEntriesWhileCommitInvalidates() {
        Book book = createBook("978-0135957059", "The Pragmatic Programmer", author, category);
        String bookKey = "bookflow:library:books::" + book.getId();

        // Populate cache
        assertThat(bookService.getById(book.getId()).title()).isEqualTo("The Pragmatic Programmer");
        assertThat(redisKeyExists(bookKey)).isTrue();

        // Trigger eviction inside a transaction that rolls back -> Redis entry MUST survive
        assertThatThrownBy(() -> transactionTemplate.executeWithoutResult(status -> {
            cacheInvalidator.evictBookAndAvailability(book.getId());
            throw new IllegalStateException("Simulated database failure before commit");
        })).isInstanceOf(IllegalStateException.class);

        assertThat(redisKeyExists(bookKey)).isTrue();

        // Now perform a real committed mutation -> Redis entry IS evicted after commit
        bookService.patch(book.getId(), new BookUpdateRequest(
                null, "The Pragmatic Programmer (20th Anniv)", null, null, null, null, null));
        assertThat(redisKeyExists(bookKey)).isFalse();
        assertThat(bookService.getById(book.getId()).title()).isEqualTo("The Pragmatic Programmer (20th Anniv)");
    }

    @Test
    void malformedCacheEntryFallsBackToPostgresAndSelfHeals() throws Exception {
        Book book = createBook("978-1491950357", "Designing Data-Intensive Applications", author, category);
        String bookKey = "bookflow:library:books::" + book.getId();

        // Corrupt Redis value directly with invalid JSON
        try (RedisConnection connection = redisConnectionFactory.getConnection()) {
            connection.stringCommands().set(
                    bookKey.getBytes(StandardCharsets.UTF_8),
                    "{corrupt-not-valid-json".getBytes(StandardCharsets.UTF_8)
            );
        }

        Statistics stats = hibernateStats(entityManagerFactory);
        stats.clear();

        // Graceful fallback to PostgreSQL -> HTTP 200 with valid BookResponse
        mockMvc.perform(get("/api/books/{id}", book.getId())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + userToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.title").value("Designing Data-Intensive Applications"));
        assertThat(stats.getPrepareStatementCount()).isGreaterThan(0);

        // Cache entry was purged and self-healed -> subsequent read hits Redis with 0 SQL
        stats.clear();
        mockMvc.perform(get("/api/books/{id}", book.getId())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + userToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.title").value("Designing Data-Intensive Applications"));
        assertThat(stats.getPrepareStatementCount()).isZero();
    }

    @Test
    void redisOutageDegradesGracefullyToPostgresWithoutErrors() throws Exception {
        Book book = createBook("978-0596007126", "Head First Design Patterns", author, category);
        createCopy(book, "HFDP-001", BookCopyStatus.AVAILABLE);

        int closedPort;
        try (ServerSocket socket = new ServerSocket(0)) {
            closedPort = socket.getLocalPort();
        }

        try (ConfigurableApplicationContext outageCtx = new SpringApplicationBuilder(LibraryServiceApplication.class)
                .properties("app.instance-id=library-service-redis-outage")
                .run(
                        "--server.port=0",
                        "--spring.profiles.active=test",
                        "--spring.datasource.url=" + postgres.getJdbcUrl(),
                        "--spring.datasource.username=" + postgres.getUsername(),
                        "--spring.datasource.password=" + postgres.getPassword(),
                        "--spring.data.redis.host=127.0.0.1",
                        "--spring.data.redis.port=" + closedPort,
                        "--spring.data.redis.password=" + TEST_REDIS_PASSWORD,
                        "--spring.data.redis.timeout=250ms",
                        "--spring.data.redis.connect-timeout=250ms",
                        "--spring.data.redis.lettuce.shutdown-timeout=50ms",
                        "--app.jwt.public-key-location=" + publicKeyUri(),
                        "--app.jwt.issuer=bookflow-auth-service"
                )) {
            BookService outageBookService = outageCtx.getBean(BookService.class);
            BookAvailabilityService outageAvailability = outageCtx.getBean(BookAvailabilityService.class);

            // Reads degrade cleanly to PostgreSQL even though Redis is unreachable
            BookResponse fetched = outageBookService.getById(book.getId());
            assertThat(fetched.title()).isEqualTo("Head First Design Patterns");
            assertThat(fetched.availableCopies()).isEqualTo(1);
            assertThat(outageAvailability.computeForBook(book.getId()).availableCopies()).isEqualTo(1);

            PageResponse<BookResponse> searchPage = outageBookService.search(
                    "design", null, null, null, null, null, null, false, PageRequest.of(0, 10)
            );
            assertThat(searchPage.content()).hasSize(1);

            // Committed write also succeeds even though post-commit Redis eviction cannot reach Redis
            BookResponse updated = outageBookService.patch(book.getId(), new BookUpdateRequest(
                    null, "Head First Design Patterns (Updated)", null, null, null, null, null
            ));
            assertThat(updated.title()).isEqualTo("Head First Design Patterns (Updated)");
        }
    }

    @Test
    void multiInstanceClusterSharesRedisCacheAndPropagatesInvalidationAcrossInstances() {
        Book book = createBook("978-0321349606", "Java Concurrency in Practice", author, category);
        createCopy(book, "JCIP-001", BookCopyStatus.AVAILABLE);
        PageRequest pageable = PageRequest.of(0, 10, Sort.by("title").ascending());

        try (ConfigurableApplicationContext instance1 = startSecondaryContext("library-service-1");
             ConfigurableApplicationContext instance2 = startSecondaryContext("library-service-2")) {

            BookService bookService1 = instance1.getBean(BookService.class);
            BookService bookService2 = instance2.getBean(BookService.class);
            BookCopyService copyService2 = instance2.getBean(BookCopyService.class);
            Statistics stats1 = hibernateStats(instance1.getBean(EntityManagerFactory.class));
            Statistics stats2 = hibernateStats(instance2.getBean(EntityManagerFactory.class));

            // 1) Instance 1 populates shared Redis caches
            stats1.clear();
            BookResponse fromInst1 = bookService1.getById(book.getId());
            assertThat(fromInst1.title()).isEqualTo("Java Concurrency in Practice");
            assertThat(fromInst1.availableCopies()).isEqualTo(1);
            assertThat(stats1.getPrepareStatementCount()).isGreaterThan(0);

            PageResponse<BookResponse> pageFromInst1 = bookService1.search(
                    "concurrency", null, null, null, null, null, null, false, pageable);
            assertThat(pageFromInst1.content()).hasSize(1);

            // 2) Instance 2 reads the exact same book & search page directly from shared Redis (0 SQL!)
            stats2.clear();
            BookResponse fromInst2 = bookService2.getById(book.getId());
            PageResponse<BookResponse> pageFromInst2 = bookService2.search(
                    "concurrency", null, null, null, null, null, null, false, pageable);
            assertThat(fromInst2.title()).isEqualTo("Java Concurrency in Practice");
            assertThat(fromInst2.availableCopies()).isEqualTo(1);
            assertThat(pageFromInst2.content()).hasSize(1);
            assertThat(stats2.getPrepareStatementCount()).isZero();

            // 3) Instance 2 updates book title -> invalidates shared Redis after commit
            bookService2.patch(book.getId(), new BookUpdateRequest(
                    null, "Java Concurrency in Practice (Revised)", null, null, null, null, null));

            // 4) Instance 1 misses invalidated Redis key and fetches fresh title from PostgreSQL
            stats1.clear();
            BookResponse refreshedInst1 = bookService1.getById(book.getId());
            assertThat(refreshedInst1.title()).isEqualTo("Java Concurrency in Practice (Revised)");
            assertThat(stats1.getPrepareStatementCount()).isGreaterThan(0);

            // 5) Instance 2 adds a physical copy -> invalidates shared availability/book caches
            copyService2.addCopy(book.getId(), new BookCopyCreateRequest("JCIP-002"));

            stats1.clear();
            BookResponse withTwoCopies = bookService1.getById(book.getId());
            assertThat(withTwoCopies.totalCopies()).isEqualTo(2);
            assertThat(withTwoCopies.availableCopies()).isEqualTo(2);
            assertThat(stats1.getPrepareStatementCount()).isGreaterThan(0);
        }
    }

    private ConfigurableApplicationContext startSecondaryContext(String instanceId, String... extraArgs) {
        List<String> args = new java.util.ArrayList<>(List.of(
                "--server.port=0",
                "--spring.profiles.active=test",
                "--spring.datasource.url=" + postgres.getJdbcUrl(),
                "--spring.datasource.username=" + postgres.getUsername(),
                "--spring.datasource.password=" + postgres.getPassword(),
                "--spring.data.redis.host=" + redis.getHost(),
                "--spring.data.redis.port=" + redis.getMappedPort(6379),
                "--spring.data.redis.password=" + TEST_REDIS_PASSWORD,
                "--spring.jpa.properties.hibernate.generate_statistics=true",
                "--app.jwt.public-key-location=" + publicKeyUri(),
                "--app.jwt.issuer=bookflow-auth-service"
        ));
        args.addAll(List.of(extraArgs));
        return new SpringApplicationBuilder(LibraryServiceApplication.class)
                .properties("app.instance-id=" + instanceId)
                .run(args.toArray(String[]::new));
    }

    private static String publicKeyUri() {
        return Path.of("").toAbsolutePath()
                .resolve("../../infrastructure/keys/public.pem")
                .normalize()
                .toUri()
                .toString();
    }

    private void assertRedisJsonKeyWithTtlRange(String key, String expectedSubstring, long minTtlSeconds, long maxTtlSeconds) {
        try (RedisConnection connection = redisConnectionFactory.getConnection()) {
            byte[] keyBytes = key.getBytes(StandardCharsets.UTF_8);
            byte[] raw = connection.stringCommands().get(keyBytes);
            assertThat(raw).as("Expected Redis key %s to exist", key).isNotNull();
            // Ensure JSON serialization, never Java binary serialization (0xAC 0xED)
            assertThat(raw[0]).isNotEqualTo((byte) 0xAC);
            String json = new String(raw, StandardCharsets.UTF_8);
            assertThat(json).contains(expectedSubstring);

            Long ttlSeconds = connection.keyCommands().ttl(keyBytes);
            assertThat(ttlSeconds).isNotNull();
            assertThat(ttlSeconds).isBetween(minTtlSeconds, maxTtlSeconds);
        }
    }

    private boolean redisKeyExists(String key) {
        try (RedisConnection connection = redisConnectionFactory.getConnection()) {
            Boolean exists = connection.keyCommands().exists(key.getBytes(StandardCharsets.UTF_8));
            return Boolean.TRUE.equals(exists);
        }
    }

    private void clearAllCaches() {
        cacheManager.getCacheNames().forEach(name -> {
            var cache = cacheManager.getCache(name);
            if (cache != null) {
                cache.clear();
            }
        });
    }

    private static Statistics hibernateStats(EntityManagerFactory emf) {
        return emf.unwrap(SessionFactory.class).getStatistics();
    }

    private Book createBook(String isbn, String title, Author bookAuthor, Category bookCategory) {
        return bookRepository.saveAndFlush(Book.builder()
                .isbn(isbn)
                .title(title)
                .description("Reference book")
                .publisher("Addison-Wesley")
                .publicationYear(2003)
                .author(bookAuthor)
                .category(bookCategory)
                .archived(false)
                .build());
    }

    private BookCopy createCopy(Book book, String code, BookCopyStatus status) {
        return bookCopyRepository.saveAndFlush(BookCopy.builder()
                .inventoryCode(code)
                .book(book)
                .status(status)
                .build());
    }

    private static String signToken(UUID userId, List<String> roles) throws Exception {
        Instant now = Instant.now();
        JWTClaimsSet claims = new JWTClaimsSet.Builder()
                .subject(userId.toString())
                .issuer("bookflow-auth-service")
                .claim("email", "reader@bookflow.local")
                .claim("roles", roles)
                .jwtID(UUID.randomUUID().toString())
                .issueTime(Date.from(now))
                .expirationTime(Date.from(now.plusSeconds(900)))
                .build();
        SignedJWT signedJWT = new SignedJWT(new JWSHeader(JWSAlgorithm.RS256), claims);
        signedJWT.sign(new RSASSASigner(signingKey));
        return signedJWT.serialize();
    }
}
