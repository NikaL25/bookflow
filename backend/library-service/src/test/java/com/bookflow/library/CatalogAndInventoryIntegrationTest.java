package com.bookflow.library;

import com.bookflow.library.author.repository.AuthorRepository;
import com.bookflow.library.book.repository.BookRepository;
import com.bookflow.library.category.repository.CategoryRepository;
import com.bookflow.library.inventory.entity.BookCopy;
import com.bookflow.library.inventory.entity.BookCopyStatus;
import com.bookflow.library.inventory.repository.BookCopyRepository;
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
import java.util.Base64;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Testcontainers
class CatalogAndInventoryIntegrationTest {

    private static final String TEST_REDIS_PASSWORD = "catalog-test-redis-pwd";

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
    private static String userToken;

    @BeforeAll
    static void initTokens() throws Exception {
        Path keysDir = Path.of("").toAbsolutePath().resolve("../../infrastructure/keys").normalize();
        String pem = Files.readString(keysDir.resolve("private.pem"), StandardCharsets.UTF_8)
                .replace("-----BEGIN PRIVATE KEY-----", "")
                .replace("-----END PRIVATE KEY-----", "")
                .replaceAll("\\s+", "");
        signingKey = (RSAPrivateKey) KeyFactory.getInstance("RSA")
                .generatePrivate(new PKCS8EncodedKeySpec(Base64.getDecoder().decode(pem)));

        adminToken = signToken(UUID.randomUUID(), List.of("USER", "ADMIN"));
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
    private ObjectMapper objectMapper;

    @Autowired
    private BookCopyRepository bookCopyRepository;

    @Autowired
    private BookRepository bookRepository;

    @Autowired
    private AuthorRepository authorRepository;

    @Autowired
    private CategoryRepository categoryRepository;

    @Autowired
    private CacheManager cacheManager;

    @BeforeEach
    void cleanDatabase() {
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
    }

    @Test
    void authorCrudDuplicateRestrictionPaginationAndAuthorization() throws Exception {
        // USER cannot create author
        mockMvc.perform(post("/api/authors")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + userToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "firstName", "Joshua",
                                "lastName", "Bloch"
                        ))))
                .andExpect(status().isForbidden());

        // ADMIN creates author
        UUID authorId = createAuthor("Joshua", "Bloch", "Java architect", "1961-08-28");

        // Duplicate author rejected (409)
        mockMvc.perform(post("/api/authors")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "firstName", "joshua",
                                "lastName", "BLOCH",
                                "birthDate", "1961-08-28"
                        ))))
                .andExpect(status().isConflict());

        // Search and pagination
        createAuthor("Martin", "Fowler", "Software author", "1963-12-18");
        mockMvc.perform(get("/api/authors?search=bloch&page=0&size=5&sort=lastName,asc")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + userToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.content[0].lastName").value("Bloch"));

        // PUT and PATCH
        mockMvc.perform(put("/api/authors/" + authorId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "firstName", "Joshua",
                                "lastName", "Bloch",
                                "biography", "Author of Effective Java",
                                "birthDate", "1961-08-28"
                        ))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.biography").value("Author of Effective Java"));

        mockMvc.perform(patch("/api/authors/" + authorId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("biography", "Updated Bio"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.biography").value("Updated Bio"))
                .andExpect(jsonPath("$.firstName").value("Joshua"));

        // Reference by a book blocks deletion (422)
        UUID categoryId = createCategory("Software Engineering", "CS books");
        UUID bookId = createBook("978-0134685991", "Effective Java", authorId, categoryId, 2018);

        mockMvc.perform(delete("/api/authors/" + authorId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
                .andExpect(status().isUnprocessableEntity());

        // Removing book unblocks author deletion
        mockMvc.perform(delete("/api/books/" + bookId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
                .andExpect(status().isNoContent());

        mockMvc.perform(delete("/api/authors/" + authorId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
                .andExpect(status().isNoContent());
    }

    @Test
    void categoryCrudDuplicateAndDeleteRestrictionsAndAuthorization() throws Exception {
        // USER cannot create category
        mockMvc.perform(post("/api/categories")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + userToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("name", "Databases"))))
                .andExpect(status().isForbidden());

        UUID catId = createCategory("Databases", "Storage and transactions");

        // Case-insensitive duplicate rejected (409)
        mockMvc.perform(post("/api/categories")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("name", "databases"))))
                .andExpect(status().isConflict());

        // Update & Patch
        mockMvc.perform(put("/api/categories/" + catId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "name", "Data Systems",
                                "description", "Distributed data"
                        ))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("Data Systems"));

        mockMvc.perform(patch("/api/categories/" + catId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("description", "Updated description"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.description").value("Updated description"));

        // Referenced by book -> delete rejected (422)
        UUID authorId = createAuthor("Martin", "Kleppmann", "Distributed systems", null);
        createBook("978-1449373320", "Designing Data-Intensive Applications", authorId, catId, 2017);

        mockMvc.perform(delete("/api/categories/" + catId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
                .andExpect(status().isUnprocessableEntity());

        // Unreferenced category deletes cleanly
        UUID unusedCatId = createCategory("Poetry", "Verses");
        mockMvc.perform(delete("/api/categories/" + unusedCatId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
                .andExpect(status().isNoContent());
    }

    @Test
    void bookCrudSearchFilteringPaginationAndDerivedAvailability() throws Exception {
        UUID author1 = createAuthor("Robert", "Martin", "Clean Code author", null);
        UUID author2 = createAuthor("Eric", "Evans", "DDD author", null);
        UUID catArch = createCategory("Architecture", "System architecture");
        UUID catDesign = createCategory("Design", "Software design");

        // Invalid author -> 404
        mockMvc.perform(post("/api/books")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "isbn", "978-0132350884",
                                "title", "Clean Code",
                                "authorId", UUID.randomUUID(),
                                "categoryId", catArch,
                                "publicationYear", 2008
                        ))))
                .andExpect(status().isNotFound());

        // Invalid category -> 404
        mockMvc.perform(post("/api/books")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "isbn", "978-0132350884",
                                "title", "Clean Code",
                                "authorId", author1,
                                "categoryId", UUID.randomUUID(),
                                "publicationYear", 2008
                        ))))
                .andExpect(status().isNotFound());

        // USER cannot create book
        mockMvc.perform(post("/api/books")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + userToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "isbn", "978-0132350884",
                                "title", "Clean Code",
                                "authorId", author1,
                                "categoryId", catArch,
                                "publicationYear", 2008
                        ))))
                .andExpect(status().isForbidden());

        UUID book1 = createBook("978-0132350884", "Clean Code", author1, catArch, 2008);
        UUID book2 = createBook("978-0321125217", "Domain-Driven Design", author2, catDesign, 2003);

        // Duplicate ISBN rejected (409)
        mockMvc.perform(post("/api/books")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "isbn", "978-0132350884",
                                "title", "Duplicate ISBN Book",
                                "authorId", author1,
                                "categoryId", catArch,
                                "publicationYear", 2020
                        ))))
                .andExpect(status().isConflict());

        // Add copies across all statuses to verify derived availability counts on BookResponse
        UUID c1 = addCopy(book1, "CC-001");
        UUID c2 = addCopy(book1, "CC-002");
        UUID c3 = addCopy(book1, "CC-003");
        UUID c4 = addCopy(book1, "CC-004");
        UUID c5 = addCopy(book1, "CC-005");

        // Transition via API for admin-managed states
        updateCopyStatus(c2, BookCopyStatus.MAINTENANCE);
        updateCopyStatus(c3, BookCopyStatus.LOST);

        // Simulate RESERVED and LOANED states directly in DB (as future Phases 7-8 will set) to verify derived counts
        BookCopy reservedCopy = bookCopyRepository.findById(c4).orElseThrow();
        reservedCopy.setStatus(BookCopyStatus.RESERVED);
        bookCopyRepository.saveAndFlush(reservedCopy);

        BookCopy loanedCopy = bookCopyRepository.findById(c5).orElseThrow();
        loanedCopy.setStatus(BookCopyStatus.LOANED);
        bookCopyRepository.saveAndFlush(loanedCopy);

        // Verify GET /api/books/{id} derives all 6 copy counts accurately
        mockMvc.perform(get("/api/books/" + book1))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalCopies").value(5))
                .andExpect(jsonPath("$.availableCopies").value(1))
                .andExpect(jsonPath("$.reservedCopies").value(1))
                .andExpect(jsonPath("$.loanedCopies").value(1))
                .andExpect(jsonPath("$.maintenanceCopies").value(1))
                .andExpect(jsonPath("$.lostCopies").value(1));

        // Filter by availableOnly=true returns only book1 (book2 has 0 copies)
        mockMvc.perform(get("/api/books?availableOnly=true&page=0&size=20&sort=title,asc"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.content[0].title").value("Clean Code"))
                .andExpect(jsonPath("$.content[0].availableCopies").value(1));

        // Filter by categoryId & publicationYear & ISBN
        mockMvc.perform(get("/api/books?categoryId=" + catDesign + "&publicationYear=2003&isbn=0321125217"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.content[0].id").value(book2.toString()));

        // Partial update (PATCH)
        mockMvc.perform(patch("/api/books/" + book2)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("publisher", "Addison-Wesley"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.publisher").value("Addison-Wesley"))
                .andExpect(jsonPath("$.title").value("Domain-Driven Design"));

        // Book1 cannot be deleted/archived while it has RESERVED or LOANED copies (409)
        mockMvc.perform(delete("/api/books/" + book1)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
                .andExpect(status().isConflict());

        // Add available copy to book2 then DELETE -> soft-archived instead of destroyed
        addCopy(book2, "DDD-001");
        mockMvc.perform(delete("/api/books/" + book2)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
                .andExpect(status().isNoContent());

        assertThat(bookRepository.findById(book2)).isPresent();
        assertThat(bookRepository.findById(book2).orElseThrow().getArchived()).isTrue();

        // Archived book excluded from default search, visible to ADMIN with includeArchived=true
        mockMvc.perform(get("/api/books?query=Domain-Driven"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(0));

        mockMvc.perform(get("/api/books?query=Domain-Driven&includeArchived=true")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(1));
    }

    @Test
    void physicalInventoryTransitionsDuplicateCodeDeleteRestrictionsAndSwaggerDocs() throws Exception {
        UUID authorId = createAuthor("Kent", "Beck", null, null);
        UUID categoryId = createCategory("Testing", "Software testing");
        UUID bookId = createBook("978-0321146533", "Test Driven Development", authorId, categoryId, 2002);

        // Unauthenticated cannot read copies (401)
        mockMvc.perform(get("/api/books/" + bookId + "/copies"))
                .andExpect(status().isUnauthorized());

        // USER cannot add copy (403)
        mockMvc.perform(post("/api/books/" + bookId + "/copies")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + userToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("inventoryCode", "TDD-001"))))
                .andExpect(status().isForbidden());

        UUID copyId = addCopy(bookId, "TDD-001");

        // Duplicate inventory code rejected (409)
        mockMvc.perform(post("/api/books/" + bookId + "/copies")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("inventoryCode", "tdd-001"))))
                .andExpect(status().isConflict());

        // USER can read copies
        mockMvc.perform(get("/api/books/" + bookId + "/copies")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + userToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].inventoryCode").value("TDD-001"));

        mockMvc.perform(get("/api/copies/" + copyId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + userToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("AVAILABLE"));

        // Manual transitions to RESERVED or LOANED rejected (422)
        mockMvc.perform(patch("/api/copies/" + copyId + "/status")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("status", "RESERVED"))))
                .andExpect(status().isUnprocessableEntity());

        mockMvc.perform(patch("/api/copies/" + copyId + "/status")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("status", "LOANED"))))
                .andExpect(status().isUnprocessableEntity());

        // Valid status transition AVAILABLE -> MAINTENANCE -> AVAILABLE
        updateCopyStatus(copyId, BookCopyStatus.MAINTENANCE);
        updateCopyStatus(copyId, BookCopyStatus.AVAILABLE);

        // Deleting a copy currently in LOANED state rejected (409)
        BookCopy entity = bookCopyRepository.findById(copyId).orElseThrow();
        entity.setStatus(BookCopyStatus.LOANED);
        bookCopyRepository.saveAndFlush(entity);

        mockMvc.perform(patch("/api/copies/" + copyId + "/status")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("status", "AVAILABLE"))))
                .andExpect(status().isConflict());

        mockMvc.perform(delete("/api/copies/" + copyId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
                .andExpect(status().isConflict());

        // Restore copy to AVAILABLE and delete cleanly (204)
        entity.setStatus(BookCopyStatus.AVAILABLE);
        bookCopyRepository.saveAndFlush(entity);

        mockMvc.perform(delete("/api/copies/" + copyId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
                .andExpect(status().isNoContent());

        // Verify OpenAPI docs expose all Phase 6 endpoints
        mockMvc.perform(get("/v3/api-docs"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.paths['/api/books']").exists())
                .andExpect(jsonPath("$.paths['/api/authors']").exists())
                .andExpect(jsonPath("$.paths['/api/categories']").exists())
                .andExpect(jsonPath("$.paths['/api/books/{bookId}/copies']").exists())
                .andExpect(jsonPath("$.paths['/api/copies/{id}']").exists());
    }

    private UUID createAuthor(String firstName, String lastName, String bio, String birthDate) throws Exception {
        var payload = new java.util.HashMap<String, Object>();
        payload.put("firstName", firstName);
        payload.put("lastName", lastName);
        if (bio != null) payload.put("biography", bio);
        if (birthDate != null) payload.put("birthDate", birthDate);

        MvcResult res = mockMvc.perform(post("/api/authors")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(payload)))
                .andExpect(status().isCreated())
                .andReturn();
        return UUID.fromString(objectMapper.readTree(res.getResponse().getContentAsString()).get("id").asText());
    }

    private UUID createCategory(String name, String description) throws Exception {
        MvcResult res = mockMvc.perform(post("/api/categories")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "name", name,
                                "description", description
                        ))))
                .andExpect(status().isCreated())
                .andReturn();
        return UUID.fromString(objectMapper.readTree(res.getResponse().getContentAsString()).get("id").asText());
    }

    private UUID createBook(String isbn, String title, UUID authorId, UUID categoryId, int year) throws Exception {
        MvcResult res = mockMvc.perform(post("/api/books")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "isbn", isbn,
                                "title", title,
                                "authorId", authorId,
                                "categoryId", categoryId,
                                "publicationYear", year
                        ))))
                .andExpect(status().isCreated())
                .andReturn();
        return UUID.fromString(objectMapper.readTree(res.getResponse().getContentAsString()).get("id").asText());
    }

    private UUID addCopy(UUID bookId, String inventoryCode) throws Exception {
        MvcResult res = mockMvc.perform(post("/api/books/" + bookId + "/copies")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("inventoryCode", inventoryCode))))
                .andExpect(status().isCreated())
                .andReturn();
        return UUID.fromString(objectMapper.readTree(res.getResponse().getContentAsString()).get("id").asText());
    }

    private void updateCopyStatus(UUID copyId, BookCopyStatus status) throws Exception {
        mockMvc.perform(patch("/api/copies/" + copyId + "/status")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("status", status.name()))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value(status.name()));
    }

    private static String signToken(UUID userId, List<String> roles) throws Exception {
        Instant now = Instant.now();
        JWTClaimsSet claims = new JWTClaimsSet.Builder()
                .subject(userId.toString())
                .issuer("bookflow-auth-service")
                .issueTime(Date.from(now))
                .expirationTime(Date.from(now.plusSeconds(900)))
                .jwtID(UUID.randomUUID().toString())
                .claim("email", "catalog.test@bookflow.local")
                .claim("roles", roles)
                .build();
        SignedJWT signedJWT = new SignedJWT(new JWSHeader(JWSAlgorithm.RS256), claims);
        signedJWT.sign(new RSASSASigner(signingKey));
        return signedJWT.serialize();
    }
}
