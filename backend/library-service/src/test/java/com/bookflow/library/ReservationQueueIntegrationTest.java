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
import com.bookflow.library.reservation.entity.Reservation;
import com.bookflow.library.reservation.entity.ReservationStatus;
import com.bookflow.library.reservation.repository.ReservationRepository;
import com.bookflow.library.reservation.service.ReservationExpirationService;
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
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Testcontainers
class ReservationQueueIntegrationTest {

    private static final String TEST_REDIS_PASSWORD = "res-queue-test-redis-pwd";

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
    private ReservationExpirationService expirationService;

    @Autowired
    private CacheManager cacheManager;

    private Author defaultAuthor;
    private Category defaultCategory;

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

        defaultAuthor = authorRepository.saveAndFlush(Author.builder()
                .firstName("Robert")
                .lastName("Martin")
                .build());
        defaultCategory = categoryRepository.saveAndFlush(Category.builder()
                .name("Software Craft")
                .build());
    }

    @Test
    void enforcesImmediateAllocationFifoQueueOrderingCancellationAndReassignment() throws Exception {
        Book book = createBook("978-0132350884", "Clean Code");
        BookCopy copy1 = createCopy(book, "CC-001");

        UUID userA = UUID.randomUUID();
        UUID userB = UUID.randomUUID();
        UUID userC = UUID.randomUUID();
        String tokenA = signToken(userA, List.of("USER"));
        String tokenB = signToken(userB, List.of("USER"));
        String tokenC = signToken(userC, List.of("USER"));

        // User A reserves while copy1 is available -> READY_FOR_PICKUP immediately, 48h window
        MvcResult resA = mockMvc.perform(post("/api/reservations")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenA)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "bookId", book.getId(),
                                "userId", UUID.randomUUID() // must be ignored in favor of JWT sub
                        ))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.userId").value(userA.toString()))
                .andExpect(jsonPath("$.status").value("READY_FOR_PICKUP"))
                .andExpect(jsonPath("$.assignedCopyId").value(copy1.getId().toString()))
                .andExpect(jsonPath("$.queuePosition").doesNotExist())
                .andExpect(jsonPath("$.expiresAt").isNotEmpty())
                .andReturn();

        UUID resAId = extractId(resA);
        Reservation persistedA = reservationRepository.findById(resAId).orElseThrow();
        assertThat(persistedA.getExpiresAt()).isEqualTo(persistedA.getAssignedAt().plusHours(48));
        assertThat(bookCopyRepository.findById(copy1.getId()).orElseThrow().getStatus())
                .isEqualTo(BookCopyStatus.RESERVED);

        // User B and User C join FIFO queue
        UUID resBId = createReservationViaApi(tokenB, book.getId(), "WAITING", 1);
        UUID resCId = createReservationViaApi(tokenC, book.getId(), "WAITING", 2);

        // Regular USER sees anonymized queue summary + own position
        mockMvc.perform(get("/api/books/" + book.getId() + "/queue")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenC))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.waitingCount").value(2))
                .andExpect(jsonPath("$.readyForPickupCount").value(1))
                .andExpect(jsonPath("$.currentUserQueuePosition").value(2))
                .andExpect(jsonPath("$.entries.length()").value(0));

        // ADMIN inspects full FIFO queue via /api/admin/reservations/queue/{bookId}
        mockMvc.perform(get("/api/admin/reservations/queue/" + book.getId())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.waitingCount").value(2))
                .andExpect(jsonPath("$.entries.length()").value(2))
                .andExpect(jsonPath("$.entries[0].reservationId").value(resBId.toString()))
                .andExpect(jsonPath("$.entries[0].queuePosition").value(1))
                .andExpect(jsonPath("$.entries[1].reservationId").value(resCId.toString()))
                .andExpect(jsonPath("$.entries[1].queuePosition").value(2));

        // User B cannot view or cancel User A's reservation (403)
        mockMvc.perform(get("/api/reservations/" + resAId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenB))
                .andExpect(status().isForbidden());

        mockMvc.perform(delete("/api/reservations/" + resAId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenB))
                .andExpect(status().isForbidden());

        // User A cancels READY_FOR_PICKUP -> copy automatically reassigned to User B, User C moves to position 1
        mockMvc.perform(delete("/api/reservations/" + resAId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenA))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CANCELLED"))
                .andExpect(jsonPath("$.cancelledAt").isNotEmpty());

        mockMvc.perform(get("/api/reservations/" + resBId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenB))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("READY_FOR_PICKUP"))
                .andExpect(jsonPath("$.assignedCopyId").value(copy1.getId().toString()))
                .andExpect(jsonPath("$.queuePosition").doesNotExist());

        mockMvc.perform(get("/api/reservations/" + resCId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenC))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("WAITING"))
                .andExpect(jsonPath("$.queuePosition").value(1));

        // ADMIN adds a new physical copy -> immediately allocated to User C (oldest WAITING)
        mockMvc.perform(post("/api/books/" + book.getId() + "/copies")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("inventoryCode", "CC-002"))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("RESERVED"));

        mockMvc.perform(get("/api/reservations/" + resCId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenC))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("READY_FOR_PICKUP"))
                .andExpect(jsonPath("$.assignedInventoryCode").value("CC-002"));
    }

    @Test
    void enforcesDuplicateActiveReservationAndMaxThreeActiveReservationsLimit() throws Exception {
        Book b1 = createBook("978-0134685991", "Effective Java");
        Book b2 = createBook("978-1449373320", "DDIA");
        Book b3 = createBook("978-0321125217", "DDD");
        Book b4 = createBook("978-0321146533", "TDD");

        UUID userId = UUID.randomUUID();
        String userToken = signToken(userId, List.of("USER"));

        UUID res1 = createReservationViaApi(userToken, b1.getId(), "WAITING", 1);

        // Duplicate active reservation on same book -> 409 Conflict
        mockMvc.perform(post("/api/reservations")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + userToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("bookId", b1.getId()))))
                .andExpect(status().isConflict());

        // Books 2 and 3 succeed (total active = 3)
        createReservationViaApi(userToken, b2.getId(), "WAITING", 1);
        createReservationViaApi(userToken, b3.getId(), "WAITING", 1);

        // 4th active reservation rejected -> 422 Unprocessable Entity
        mockMvc.perform(post("/api/reservations")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + userToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("bookId", b4.getId()))))
                .andExpect(status().isUnprocessableEntity());

        // Cancelling 1 active reservation frees a slot so book 4 now succeeds
        mockMvc.perform(delete("/api/reservations/" + res1)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + userToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CANCELLED"));

        createReservationViaApi(userToken, b4.getId(), "WAITING", 1);

        // My reservations endpoint includes history (4 records total: 3 WAITING + 1 CANCELLED)
        mockMvc.perform(get("/api/reservations/my")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + userToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(4));

        // USER blocked from administrative endpoints (403)
        mockMvc.perform(get("/api/admin/reservations")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + userToken))
                .andExpect(status().isForbidden());

        mockMvc.perform(get("/api/admin/reservations/queue/" + b1.getId())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + userToken))
                .andExpect(status().isForbidden());
    }

    @Test
    void expiresReadyReservationAfter48HoursAndAdvancesQueueAutomatically() throws Exception {
        Book book = createBook("978-0596007126", "Head First Design Patterns");
        BookCopy copy = createCopy(book, "HFDP-001");

        UUID user1 = UUID.randomUUID();
        UUID user2 = UUID.randomUUID();
        String token1 = signToken(user1, List.of("USER"));
        String token2 = signToken(user2, List.of("USER"));

        MvcResult r1 = mockMvc.perform(post("/api/reservations")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token1)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("bookId", book.getId()))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("READY_FOR_PICKUP"))
                .andReturn();
        UUID res1Id = extractId(r1);
        UUID res2Id = createReservationViaApi(token2, book.getId(), "WAITING", 1);

        // Simulate 49 hours elapsed past assignment
        Reservation entity1 = reservationRepository.findById(res1Id).orElseThrow();
        entity1.setExpiresAt(LocalDateTime.now(ZoneOffset.UTC).minusHours(1));
        reservationRepository.saveAndFlush(entity1);

        int expiredCount = expirationService.processExpiredReservations();
        assertThat(expiredCount).isEqualTo(1);

        // Original reservation retained as EXPIRED; User 2 promoted to READY_FOR_PICKUP with same copy
        Reservation after1 = reservationRepository.findById(res1Id).orElseThrow();
        Reservation after2 = reservationRepository.findWithDetailsById(res2Id).orElseThrow();

        assertThat(after1.getStatus()).isEqualTo(ReservationStatus.EXPIRED);
        assertThat(after2.getStatus()).isEqualTo(ReservationStatus.READY_FOR_PICKUP);
        assertThat(after2.getAssignedCopy().getId()).isEqualTo(copy.getId());
        assertThat(after2.getExpiresAt()).isAfter(LocalDateTime.now(ZoneOffset.UTC).plusHours(47));

        // Second immediate sweep is idempotent
        assertThat(expirationService.processExpiredReservations()).isZero();
    }

    @Test
    void enforcesPostgresPartialUniqueIndexesAtDatabaseLayer() {
        Book book = createBook("978-0201633610", "Design Patterns");
        BookCopy copy = createCopy(book, "GOF-001");
        LocalDateTime now = LocalDateTime.now(ZoneOffset.UTC);

        UUID user1 = UUID.randomUUID();
        UUID user2 = UUID.randomUUID();

        reservationRepository.saveAndFlush(Reservation.builder()
                .userId(user1)
                .book(book)
                .assignedCopy(copy)
                .status(ReservationStatus.READY_FOR_PICKUP)
                .createdAt(now)
                .assignedAt(now)
                .expiresAt(now.plusHours(48))
                .build());

        // Partial unique index uk_reservations_active_user_book rejects duplicate active reservation for same user & book
        assertThatThrownBy(() -> reservationRepository.saveAndFlush(Reservation.builder()
                .userId(user1)
                .book(book)
                .status(ReservationStatus.WAITING)
                .createdAt(now.plusSeconds(1))
                .build()))
                .isInstanceOf(DataIntegrityViolationException.class);

        // Partial unique index uk_reservations_active_assigned_copy rejects assigning same physical copy to another user
        assertThatThrownBy(() -> reservationRepository.saveAndFlush(Reservation.builder()
                .userId(user2)
                .book(book)
                .assignedCopy(copy)
                .status(ReservationStatus.READY_FOR_PICKUP)
                .createdAt(now.plusSeconds(2))
                .assignedAt(now.plusSeconds(2))
                .expiresAt(now.plusHours(48))
                .build()))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    private Book createBook(String isbn, String title) {
        return bookRepository.saveAndFlush(Book.builder()
                .isbn(isbn)
                .title(title)
                .author(defaultAuthor)
                .category(defaultCategory)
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

    private UUID createReservationViaApi(String token, UUID bookId, String expectedStatus, Integer expectedPos) throws Exception {
        var actions = mockMvc.perform(post("/api/reservations")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("bookId", bookId))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value(expectedStatus));
        if (expectedPos != null) {
            actions.andExpect(jsonPath("$.queuePosition").value(expectedPos));
        }
        return extractId(actions.andReturn());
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
                .claim("email", "queue.test@bookflow.local")
                .claim("roles", roles)
                .build();
        SignedJWT signedJWT = new SignedJWT(new JWSHeader(JWSAlgorithm.RS256), claims);
        signedJWT.sign(new RSASSASigner(signingKey));
        return signedJWT.serialize();
    }
}
