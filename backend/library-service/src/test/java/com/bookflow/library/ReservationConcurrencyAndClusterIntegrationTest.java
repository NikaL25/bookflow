package com.bookflow.library;

import com.bookflow.library.author.entity.Author;
import com.bookflow.library.author.repository.AuthorRepository;
import com.bookflow.library.book.entity.Book;
import com.bookflow.library.book.repository.BookRepository;
import com.bookflow.library.category.entity.Category;
import com.bookflow.library.category.repository.CategoryRepository;
import com.bookflow.library.exception.BusinessRuleException;
import com.bookflow.library.inventory.entity.BookCopy;
import com.bookflow.library.inventory.entity.BookCopyStatus;
import com.bookflow.library.inventory.repository.BookCopyRepository;
import com.bookflow.library.reservation.dto.ReservationRequest;
import com.bookflow.library.reservation.dto.ReservationResponse;
import com.bookflow.library.reservation.entity.Reservation;
import com.bookflow.library.reservation.entity.ReservationStatus;
import com.bookflow.library.reservation.repository.ReservationRepository;
import com.bookflow.library.reservation.service.ReservationExpirationService;
import com.bookflow.library.reservation.service.ReservationQueueService;
import com.bookflow.library.reservation.service.ReservationService;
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
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest
@ActiveProfiles("test")
@Testcontainers
class ReservationConcurrencyAndClusterIntegrationTest {

    private static final String TEST_REDIS_PASSWORD = "concurrency-test-redis-pwd";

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
    private ReservationService reservationService;

    @Autowired
    private ReservationQueueService reservationQueueService;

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
                .firstName("Brian")
                .lastName("Goetz")
                .build());
        category = categoryRepository.saveAndFlush(Category.builder()
                .name("Concurrency")
                .build());
    }

    @Test
    void concurrentReservationRequestsNeverDoubleAllocateLastAvailableCopy() throws Exception {
        Book book = createBook("978-0321349606", "Java Concurrency in Practice");
        BookCopy soleCopy = createCopy(book, "JCIP-001", BookCopyStatus.AVAILABLE);

        int concurrentUsers = 12;
        ExecutorService pool = Executors.newFixedThreadPool(concurrentUsers);
        CountDownLatch readyLatch = new CountDownLatch(concurrentUsers);
        CountDownLatch startGate = new CountDownLatch(1);
        List<Future<ReservationResponse>> futures = new ArrayList<>();

        try {
            for (int i = 0; i < concurrentUsers; i++) {
                UUID userId = UUID.randomUUID();
                futures.add(pool.submit(() -> {
                    readyLatch.countDown();
                    startGate.await(10, TimeUnit.SECONDS);
                    return reservationService.createReservation(userId, new ReservationRequest(book.getId()));
                }));
            }

            assertThat(readyLatch.await(10, TimeUnit.SECONDS)).isTrue();
            startGate.countDown();

            List<ReservationResponse> responses = new ArrayList<>();
            for (Future<ReservationResponse> f : futures) {
                responses.add(f.get(30, TimeUnit.SECONDS));
            }

            long readyCount = responses.stream().filter(r -> r.status() == ReservationStatus.READY_FOR_PICKUP).count();
            long waitingCount = responses.stream().filter(r -> r.status() == ReservationStatus.WAITING).count();

            assertThat(readyCount).isEqualTo(1);
            assertThat(waitingCount).isEqualTo(concurrentUsers - 1);

            List<Reservation> persistedReady = reservationRepository
                    .findByBookIdAndStatusOrderByCreatedAtAscIdAsc(book.getId(), ReservationStatus.READY_FOR_PICKUP);
            assertThat(persistedReady).hasSize(1);
            assertThat(persistedReady.getFirst().getAssignedCopy().getId()).isEqualTo(soleCopy.getId());
            assertThat(bookCopyRepository.findById(soleCopy.getId()).orElseThrow().getStatus())
                    .isEqualTo(BookCopyStatus.RESERVED);
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void concurrentRequestsBySameUserAcrossFiveBooksStrictlyEnforceMaxThreeLimit() throws Exception {
        List<Book> books = new ArrayList<>();
        for (int i = 1; i <= 5; i++) {
            books.add(createBook("978-000000000" + i, "Book " + i));
        }

        UUID singleUser = UUID.randomUUID();
        ExecutorService pool = Executors.newFixedThreadPool(5);
        CountDownLatch readyLatch = new CountDownLatch(5);
        CountDownLatch startGate = new CountDownLatch(1);
        List<Future<Boolean>> futures = new ArrayList<>();

        try {
            for (Book b : books) {
                futures.add(pool.submit(() -> {
                    readyLatch.countDown();
                    startGate.await(10, TimeUnit.SECONDS);
                    try {
                        reservationService.createReservation(singleUser, new ReservationRequest(b.getId()));
                        return true;
                    } catch (BusinessRuleException ex) {
                        return false;
                    }
                }));
            }

            assertThat(readyLatch.await(10, TimeUnit.SECONDS)).isTrue();
            startGate.countDown();

            int succeeded = 0;
            int rejected = 0;
            for (Future<Boolean> f : futures) {
                if (f.get(30, TimeUnit.SECONDS)) succeeded++;
                else rejected++;
            }

            assertThat(succeeded).isEqualTo(3);
            assertThat(rejected).isEqualTo(2);
            assertThat(reservationRepository.countByUserIdAndStatusIn(singleUser, ReservationService.ACTIVE_STATUSES))
                    .isEqualTo(3);
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void concurrentCopyAllocationAssignsMultipleCopiesStrictlyInFifoOrderWithoutOverlap() throws Exception {
        Book book = createBook("978-0134494166", "Clean Architecture");
        LocalDateTime base = LocalDateTime.now(ZoneOffset.UTC).minusMinutes(10);

        List<Reservation> waiting = new ArrayList<>();
        for (int i = 0; i < 5; i++) {
            waiting.add(reservationRepository.saveAndFlush(Reservation.builder()
                    .userId(UUID.randomUUID())
                    .book(book)
                    .status(ReservationStatus.WAITING)
                    .createdAt(base.plusSeconds(i * 10L))
                    .build()));
        }

        // Release 3 physical copies simultaneously and race 4 threads calling assignAvailableCopies
        createCopy(book, "CA-001", BookCopyStatus.AVAILABLE);
        createCopy(book, "CA-002", BookCopyStatus.AVAILABLE);
        createCopy(book, "CA-003", BookCopyStatus.AVAILABLE);

        ExecutorService pool = Executors.newFixedThreadPool(4);
        CountDownLatch ready = new CountDownLatch(4);
        CountDownLatch go = new CountDownLatch(1);
        List<Future<Integer>> futures = new ArrayList<>();

        try {
            for (int i = 0; i < 4; i++) {
                futures.add(pool.submit(() -> {
                    ready.countDown();
                    go.await(10, TimeUnit.SECONDS);
                    return reservationQueueService.assignAvailableCopies(book.getId());
                }));
            }
            assertThat(ready.await(10, TimeUnit.SECONDS)).isTrue();
            go.countDown();

            int totalAssigned = 0;
            for (Future<Integer> f : futures) {
                totalAssigned += f.get(30, TimeUnit.SECONDS);
            }
            assertThat(totalAssigned).isEqualTo(3);

            List<Reservation> readyList = reservationRepository
                    .findByBookIdAndStatusOrderByCreatedAtAscIdAsc(book.getId(), ReservationStatus.READY_FOR_PICKUP);
            List<Reservation> stillWaiting = reservationRepository
                    .findByBookIdAndStatusOrderByCreatedAtAscIdAsc(book.getId(), ReservationStatus.WAITING);

            assertThat(readyList).hasSize(3);
            assertThat(stillWaiting).hasSize(2);

            // Oldest 3 waiting reservations received the 3 distinct copies
            Set<UUID> promotedIds = readyList.stream().map(Reservation::getId).collect(Collectors.toSet());
            assertThat(promotedIds).containsExactlyInAnyOrder(
                    waiting.get(0).getId(),
                    waiting.get(1).getId(),
                    waiting.get(2).getId()
            );
            Set<UUID> assignedCopyIds = readyList.stream()
                    .map(r -> r.getAssignedCopy().getId())
                    .collect(Collectors.toSet());
            assertThat(assignedCopyIds).hasSize(3);
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void coordinatesExpirationSafelyAcrossTwoIndependentLibraryServiceInstances() throws Exception {
        LocalDateTime past = LocalDateTime.now(ZoneOffset.UTC).minusHours(50);
        List<UUID> waitingIds = new ArrayList<>();
        List<UUID> expiredTargetIds = new ArrayList<>();

        for (int i = 1; i <= 5; i++) {
            Book book = createBook("978-059651774" + i, "Cluster Book " + i);
            BookCopy copy = createCopy(book, "CL-" + i, BookCopyStatus.RESERVED);

            Reservation expiredReady = reservationRepository.saveAndFlush(Reservation.builder()
                    .userId(UUID.randomUUID())
                    .book(book)
                    .assignedCopy(copy)
                    .status(ReservationStatus.READY_FOR_PICKUP)
                    .createdAt(past.minusHours(1))
                    .assignedAt(past)
                    .expiresAt(past.plusHours(48)) // 2 hours in the past
                    .build());
            expiredTargetIds.add(expiredReady.getId());

            Reservation nextWaiting = reservationRepository.saveAndFlush(Reservation.builder()
                    .userId(UUID.randomUUID())
                    .book(book)
                    .status(ReservationStatus.WAITING)
                    .createdAt(past.plusMinutes(5))
                    .build());
            waitingIds.add(nextWaiting.getId());
        }

        // Launch two independent Library Service Spring contexts pointing at the same PostgreSQL & Redis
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
                "--app.reservation.scheduler-enabled=false"
        };

        try (ConfigurableApplicationContext instance1 = new SpringApplicationBuilder(LibraryServiceApplication.class)
                .properties("app.instance-id=library-service-1")
                .run(commonArgs);
             ConfigurableApplicationContext instance2 = new SpringApplicationBuilder(LibraryServiceApplication.class)
                     .properties("app.instance-id=library-service-2")
                     .run(commonArgs)) {

            ReservationExpirationService svc1 = instance1.getBean(ReservationExpirationService.class);
            ReservationExpirationService svc2 = instance2.getBean(ReservationExpirationService.class);

            ExecutorService pool = Executors.newFixedThreadPool(2);
            CountDownLatch ready = new CountDownLatch(2);
            CountDownLatch go = new CountDownLatch(1);
            try {
                Callable<Integer> task1 = () -> {
                    ready.countDown();
                    go.await(10, TimeUnit.SECONDS);
                    return svc1.processExpiredReservations();
                };
                Callable<Integer> task2 = () -> {
                    ready.countDown();
                    go.await(10, TimeUnit.SECONDS);
                    return svc2.processExpiredReservations();
                };

                Future<Integer> f1 = pool.submit(task1);
                Future<Integer> f2 = pool.submit(task2);
                assertThat(ready.await(10, TimeUnit.SECONDS)).isTrue();
                go.countDown();

                int count1 = f1.get(30, TimeUnit.SECONDS);
                int count2 = f2.get(30, TimeUnit.SECONDS);

                // Total expired across both instances must equal 5 with zero duplicate processing
                assertThat(count1 + count2).isEqualTo(5);

                // Verify every expired reservation is EXPIRED and every waiting user became READY_FOR_PICKUP
                for (UUID expiredId : expiredTargetIds) {
                    assertThat(reservationRepository.findById(expiredId).orElseThrow().getStatus())
                            .isEqualTo(ReservationStatus.EXPIRED);
                }
                for (UUID waitingId : waitingIds) {
                    Reservation promoted = reservationRepository.findWithDetailsById(waitingId).orElseThrow();
                    assertThat(promoted.getStatus()).isEqualTo(ReservationStatus.READY_FOR_PICKUP);
                    assertThat(promoted.getAssignedCopy()).isNotNull();
                }

                // Subsequent runs on both instances are strictly idempotent
                assertThat(svc1.processExpiredReservations()).isZero();
                assertThat(svc2.processExpiredReservations()).isZero();
            } finally {
                pool.shutdownNow();
            }
        }
    }

    @Test
    void rollsBackCopyAndReservationMutationsAtomicallyWhenAssignmentFails() {
        Book book = createBook("978-0135957059", "The Pragmatic Programmer");
        BookCopy copy = createCopy(book, "PRAG-001", BookCopyStatus.AVAILABLE);

        Reservation waiting = reservationRepository.saveAndFlush(Reservation.builder()
                .userId(UUID.randomUUID())
                .book(book)
                .status(ReservationStatus.WAITING)
                .createdAt(LocalDateTime.now(ZoneOffset.UTC).minusMinutes(1))
                .build());

        assertThatThrownBy(() -> transactionTemplate.executeWithoutResult(status -> {
            int assigned = reservationQueueService.assignAvailableCopies(book.getId());
            assertThat(assigned).isEqualTo(1);
            throw new IllegalStateException("Simulated downstream persistence failure");
        })).isInstanceOf(IllegalStateException.class);

        // Both copy status and reservation status must be rolled back completely in PostgreSQL
        assertThat(bookCopyRepository.findById(copy.getId()).orElseThrow().getStatus())
                .isEqualTo(BookCopyStatus.AVAILABLE);
        Reservation reloaded = reservationRepository.findWithDetailsById(waiting.getId()).orElseThrow();
        assertThat(reloaded.getStatus()).isEqualTo(ReservationStatus.WAITING);
        assertThat(reloaded.getAssignedCopy()).isNull();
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
