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
import com.bookflow.library.loan.dto.LoanRequest;
import com.bookflow.library.loan.dto.LoanResponse;
import com.bookflow.library.loan.entity.Loan;
import com.bookflow.library.loan.entity.LoanStatus;
import com.bookflow.library.loan.repository.LoanRepository;
import com.bookflow.library.loan.service.LoanOverdueService;
import com.bookflow.library.loan.service.LoanService;
import com.bookflow.library.reservation.entity.Reservation;
import com.bookflow.library.reservation.entity.ReservationStatus;
import com.bookflow.library.reservation.repository.ReservationRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.cache.CacheManager;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest
@ActiveProfiles("test")
@Testcontainers
class LoanConcurrencyAndClusterIntegrationTest {

    private static final String TEST_REDIS_PASSWORD = "loan-concurrency-redis-pwd";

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

    @Autowired
    private TransactionTemplate transactionTemplate;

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
                .firstName("Doug")
                .lastName("Lea")
                .build());
        category = categoryRepository.saveAndFlush(Category.builder()
                .name("Systems")
                .build());
    }

    @Test
    void concurrentIssuanceAttemptsNeverIssueSamePhysicalCopyTwice() throws Exception {
        Book book = createBook("978-0201310092", "Concurrent Programming in Java");
        BookCopy copy = createCopy(book, "CPJ-001", BookCopyStatus.AVAILABLE);

        int threads = 10;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch ready = new CountDownLatch(threads);
        CountDownLatch go = new CountDownLatch(1);
        List<Future<Boolean>> futures = new ArrayList<>();

        try {
            for (int i = 0; i < threads; i++) {
                UUID userId = UUID.randomUUID();
                futures.add(pool.submit(() -> {
                    ready.countDown();
                    go.await(10, TimeUnit.SECONDS);
                    try {
                        loanService.issueLoan(new LoanRequest(userId, null, copy.getId(), book.getId()));
                        return true;
                    } catch (RuntimeException ex) {
                        return false;
                    }
                }));
            }

            assertThat(ready.await(10, TimeUnit.SECONDS)).isTrue();
            go.countDown();

            int succeeded = 0;
            int failed = 0;
            for (Future<Boolean> f : futures) {
                if (f.get(30, TimeUnit.SECONDS)) succeeded++;
                else failed++;
            }

            assertThat(succeeded).isEqualTo(1);
            assertThat(failed).isEqualTo(threads - 1);
            assertThat(loanRepository.countByStatus(LoanStatus.ACTIVE)).isEqualTo(1);
            assertThat(bookCopyRepository.findById(copy.getId()).orElseThrow().getStatus())
                    .isEqualTo(BookCopyStatus.LOANED);
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void concurrentReturnAttemptsCompleteExactlyOnceAndAdvanceQueueCleanly() throws Exception {
        Book book = createBook("978-0131103627", "The C Programming Language");
        BookCopy copy = createCopy(book, "KNR-001", BookCopyStatus.AVAILABLE);

        LoanResponse issued = loanService.issueLoan(new LoanRequest(UUID.randomUUID(), null, copy.getId(), book.getId()));

        Reservation waitingUser = reservationRepository.saveAndFlush(Reservation.builder()
                .userId(UUID.randomUUID())
                .book(book)
                .status(ReservationStatus.WAITING)
                .createdAt(LocalDateTime.now(ZoneOffset.UTC).minusMinutes(5))
                .build());

        int threads = 6;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch ready = new CountDownLatch(threads);
        CountDownLatch go = new CountDownLatch(1);
        List<Future<Boolean>> futures = new ArrayList<>();

        try {
            for (int i = 0; i < threads; i++) {
                futures.add(pool.submit(() -> {
                    ready.countDown();
                    go.await(10, TimeUnit.SECONDS);
                    try {
                        loanService.returnLoan(issued.id());
                        return true;
                    } catch (RuntimeException ex) {
                        return false;
                    }
                }));
            }

            assertThat(ready.await(10, TimeUnit.SECONDS)).isTrue();
            go.countDown();

            int succeeded = 0;
            int rejected = 0;
            for (Future<Boolean> f : futures) {
                if (f.get(30, TimeUnit.SECONDS)) succeeded++;
                else rejected++;
            }

            assertThat(succeeded).isEqualTo(1);
            assertThat(rejected).isEqualTo(threads - 1);
            assertThat(loanRepository.findById(issued.id()).orElseThrow().getStatus()).isEqualTo(LoanStatus.RETURNED);
            assertThat(bookCopyRepository.findById(copy.getId()).orElseThrow().getStatus()).isEqualTo(BookCopyStatus.RESERVED);

            Reservation promoted = reservationRepository.findWithDetailsById(waitingUser.getId()).orElseThrow();
            assertThat(promoted.getStatus()).isEqualTo(ReservationStatus.READY_FOR_PICKUP);
            assertThat(promoted.getAssignedCopy().getId()).isEqualTo(copy.getId());
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void coordinatesOverdueProcessingAcrossTwoIndependentLibraryServiceInstances() throws Exception {
        LocalDateTime pastIssued = LocalDateTime.now(ZoneOffset.UTC).minusDays(25);
        List<UUID> loanIds = new ArrayList<>();

        for (int i = 1; i <= 6; i++) {
            Book book = createBook("978-059652068" + i, "Overdue Book " + i);
            BookCopy copy = createCopy(book, "OVD-" + i, BookCopyStatus.LOANED);
            Loan loan = loanRepository.saveAndFlush(Loan.builder()
                    .userId(UUID.randomUUID())
                    .bookCopy(copy)
                    .issuedAt(pastIssued)
                    .dueDate(pastIssued.plusDays(14))
                    .renewalCount(0)
                    .status(LoanStatus.ACTIVE)
                    .createdAt(pastIssued)
                    .build());
            loanIds.add(loan.getId());
        }

        Path publicKeyPath = Path.of("").toAbsolutePath()
                .resolve("../../infrastructure/keys/public.pem").normalize();

        String[] commonArgs = new String[]{
                "--server.port=0",
                "--spring.profiles.active=test",
                "--spring.datasource.url=" + postgres.getJdbcUrl(),
                "--spring.datasource.username=" + postgres.getUsername(),
                "--spring.datasource.password=" + postgres.getPassword(),
                "--spring.data.redis.host=" + redis.getHost(),
                "--spring.data.redis.port=" + redis.getMappedPort(6379),
                "--spring.data.redis.password=" + TEST_REDIS_PASSWORD,
                "--app.jwt.public-key-location=" + publicKeyPath.toUri(),
                "--app.jwt.issuer=bookflow-auth-service",
                "--app.reservation.scheduler-enabled=false",
                "--app.loan.scheduler-enabled=false",
                "--app.loan.overdue-batch-size=2"
        };

        try (ConfigurableApplicationContext instance1 = new SpringApplicationBuilder(LibraryServiceApplication.class)
                .properties("app.instance-id=library-service-1")
                .run(commonArgs);
             ConfigurableApplicationContext instance2 = new SpringApplicationBuilder(LibraryServiceApplication.class)
                     .properties("app.instance-id=library-service-2")
                     .run(commonArgs)) {

            LoanOverdueService svc1 = instance1.getBean(LoanOverdueService.class);
            LoanOverdueService svc2 = instance2.getBean(LoanOverdueService.class);

            ExecutorService pool = Executors.newFixedThreadPool(2);
            CountDownLatch ready = new CountDownLatch(2);
            CountDownLatch go = new CountDownLatch(1);
            try {
                Callable<Integer> t1 = () -> {
                    ready.countDown();
                    go.await(10, TimeUnit.SECONDS);
                    return svc1.processOverdueLoans();
                };
                Callable<Integer> t2 = () -> {
                    ready.countDown();
                    go.await(10, TimeUnit.SECONDS);
                    return svc2.processOverdueLoans();
                };

                Future<Integer> f1 = pool.submit(t1);
                Future<Integer> f2 = pool.submit(t2);
                assertThat(ready.await(10, TimeUnit.SECONDS)).isTrue();
                go.countDown();

                int updated1 = f1.get(30, TimeUnit.SECONDS);
                int updated2 = f2.get(30, TimeUnit.SECONDS);

                // Total claimed across both instances equals 6 with zero duplicate processing
                assertThat(updated1 + updated2).isEqualTo(6);
                for (UUID id : loanIds) {
                    assertThat(loanRepository.findById(id).orElseThrow().getStatus()).isEqualTo(LoanStatus.OVERDUE);
                }

                // Subsequent runs are strictly idempotent
                assertThat(svc1.processOverdueLoans()).isZero();
                assertThat(svc2.processOverdueLoans()).isZero();
            } finally {
                pool.shutdownNow();
            }
        }
    }

    @Test
    void rollsBackReturnCopyReleaseAndQueueAllocationAtomicallyOnFailure() {
        Book book = createBook("978-0136083252", "Clean Coder");
        BookCopy copy = createCopy(book, "CCODER-001", BookCopyStatus.AVAILABLE);
        LoanResponse issued = loanService.issueLoan(new LoanRequest(UUID.randomUUID(), null, copy.getId(), book.getId()));

        Reservation waiting = reservationRepository.saveAndFlush(Reservation.builder()
                .userId(UUID.randomUUID())
                .book(book)
                .status(ReservationStatus.WAITING)
                .createdAt(LocalDateTime.now(ZoneOffset.UTC).minusMinutes(2))
                .build());

        assertThatThrownBy(() -> transactionTemplate.executeWithoutResult(status -> {
            LoanResponse returned = loanService.returnLoan(issued.id());
            assertThat(returned.status()).isEqualTo(LoanStatus.RETURNED);
            throw new IllegalStateException("Simulated rollback after return");
        })).isInstanceOf(IllegalStateException.class);

        // Loan, copy, and waiting reservation must all be rolled back cleanly
        Loan reloadedLoan = loanRepository.findById(issued.id()).orElseThrow();
        assertThat(reloadedLoan.getStatus()).isEqualTo(LoanStatus.ACTIVE);
        assertThat(reloadedLoan.getReturnedAt()).isNull();
        assertThat(bookCopyRepository.findById(copy.getId()).orElseThrow().getStatus()).isEqualTo(BookCopyStatus.LOANED);

        Reservation reloadedRes = reservationRepository.findWithDetailsById(waiting.getId()).orElseThrow();
        assertThat(reloadedRes.getStatus()).isEqualTo(ReservationStatus.WAITING);
        assertThat(reloadedRes.getAssignedCopy()).isNull();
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

    private BookCopy createCopy(Book book, String code, BookCopyStatus status) {
        return bookCopyRepository.saveAndFlush(BookCopy.builder()
                .book(book)
                .inventoryCode(code)
                .status(status)
                .build());
    }
}
