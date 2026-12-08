package com.taskhub.tasks.project;

import static org.assertj.core.api.Assertions.assertThat;

import com.taskhub.tasks.TestcontainersConfiguration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;

/**
 * Full stack: HTTP layer → service → JPA → Flyway-migrated PostgreSQL 18 in a container. Proves the pieces the
 * slice tests mock out actually fit together.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class ProjectApiIT {

    private static final Instant BACKDATED = Instant.parse("2020-01-01T00:00:00Z");
    private static final UUID UNKNOWN_ID = UUID.fromString("019aed2c-0000-7000-8000-000000000000");

    /** Keys of {@link #seedFiveProjects()} in the required order: {@code createdAt} ascending, then id. */
    private static final List<String> FIXED_ORDER = List.of("BB", "DD", "AA", "EE", "CC");

    @Autowired
    private MockMvcTester mvc;

    @Autowired
    private JdbcClient jdbc;

    @BeforeEach
    void cleanDatabase() {
        jdbc.sql("DELETE FROM projects").update();
    }

    @Test
    void createdProjectCanBeRetrievedViaLocationHeader() {
        MvcTestResult created = createProject("TH", "TaskHub");
        assertThat(created).hasStatus(HttpStatus.CREATED);
        String location = created.getResponse().getHeader(HttpHeaders.LOCATION);

        assertThat(mvc.get().uri(location)).hasStatusOk().bodyJson().satisfies(json -> {
            assertThat(json).extractingPath("$.key").isEqualTo("TH");
            assertThat(json).extractingPath("$.name").isEqualTo("TaskHub");
            assertThat(json).extractingPath("$.version").isEqualTo(0);
            assertThat(json).extractingPath("$.createdAt").isNotNull();
        });
    }

    @Test
    void projectIsPersistedWithUuidV7Id() {
        createProject("TH", "TaskHub");

        String id = jdbc.sql("SELECT id::text FROM projects WHERE project_key = 'TH'")
                .query(String.class)
                .single();
        assertThat(id.charAt(14)).as("UUID version nibble").isEqualTo('7');
    }

    @Test
    void duplicateKeyReturns409() {
        createProject("TH", "TaskHub");

        assertThat(createProject("TH", "Another"))
                .hasStatus(HttpStatus.CONFLICT)
                .bodyJson()
                .extractingPath("$.detail")
                .asString()
                .contains("'TH'");
    }

    @Test
    void unknownProjectReturns404() {
        assertThat(mvc.get().uri("/api/v1/projects/019aed2c-0000-7000-8000-000000000000"))
                .hasStatus(HttpStatus.NOT_FOUND);
    }

    // --- list -----------------------------------------------------------------------------------------------

    @Test
    void listReturnsPagedShapeWithDefaults() {
        createProject("TH", "TaskHub");

        assertThat(mvc.get().uri("/api/v1/projects")).hasStatusOk().bodyJson().satisfies(json -> {
            assertThat(json).extractingPath("$").asMap().containsOnlyKeys("content", "page");
            assertThat(json)
                    .extractingPath("$.content[0]")
                    .asMap()
                    .containsOnlyKeys("id", "key", "name", "description", "createdAt", "updatedAt", "version");
            assertThat(json)
                    .extractingPath("$.page")
                    .asMap()
                    .containsOnlyKeys("size", "number", "totalElements", "totalPages");
            assertThat(json).extractingPath("$.page.number").isEqualTo(0);
            assertThat(json).extractingPath("$.page.size").isEqualTo(20);
            assertThat(json).extractingPath("$.page.totalElements").isEqualTo(1);
            assertThat(json).extractingPath("$.page.totalPages").isEqualTo(1);
        });
    }

    @Test
    void listPagesInCreationOrder() {
        seedFiveProjects();

        assertThat(mvc.get().uri("/api/v1/projects?page=1&size=2"))
                .hasStatusOk()
                .bodyJson()
                .satisfies(json -> {
                    assertThat(json)
                            .extractingPath("$.content[*].key")
                            .asArray()
                            .containsExactly(FIXED_ORDER.get(2), FIXED_ORDER.get(3));
                    assertThat(json).extractingPath("$.page.number").isEqualTo(1);
                    assertThat(json).extractingPath("$.page.size").isEqualTo(2);
                    assertThat(json).extractingPath("$.page.totalElements").isEqualTo(5);
                    assertThat(json).extractingPath("$.page.totalPages").isEqualTo(3);
                });
    }

    @Test
    void listCapsPageSizeAt100() {
        createProject("TH", "TaskHub");

        assertThat(mvc.get().uri("/api/v1/projects?size=500"))
                .hasStatusOk()
                .bodyJson()
                .extractingPath("$.page.size")
                .isEqualTo(100);
    }

    /**
     * Three projects share one {@code created_at}. They are inserted as XA, XB, XC but their fixed ids order them
     * XB, XC, XA, so an implementation without the id tie-break (which would typically return insertion order)
     * fails.
     */
    @Test
    void listBreaksCreatedAtTiesById() {
        insertProject("00000000-0000-7000-8000-000000000003", "XA", BACKDATED);
        insertProject("00000000-0000-7000-8000-000000000001", "XB", BACKDATED);
        insertProject("00000000-0000-7000-8000-000000000002", "XC", BACKDATED);

        assertThat(mvc.get().uri("/api/v1/projects"))
                .hasStatusOk()
                .bodyJson()
                .extractingPath("$.content[*].key")
                .asArray()
                .containsExactly("XB", "XC", "XA");
    }

    /**
     * {@code orderBy} is the SQL equivalent of the client's {@code sort}. The guard assertion proves the fixture
     * really distinguishes that order from the fixed one, so the test cannot pass by coincidence.
     */
    @ParameterizedTest(name = "[{index}] sort={0}")
    @CsvSource(delimiter = '|', textBlock = """
            name,desc      | name DESC
            createdAt,desc | created_at DESC
            id,desc        | id DESC
            key,desc       | project_key DESC
            name,asc       | name ASC
            id,asc         | id ASC
            key,asc        | project_key ASC
            """)
    void clientSortCannotOverrideFixedOrder(String sort, String orderBy) {
        seedFiveProjects();
        List<String> clientRequestedOrder = jdbc.sql("SELECT project_key FROM projects ORDER BY " + orderBy)
                .query(String.class)
                .list();
        assertThat(clientRequestedOrder)
                .as("fixture must make sort=%s differ from the fixed order", sort)
                .isNotEqualTo(FIXED_ORDER);

        assertThat(mvc.get().uri("/api/v1/projects?sort=" + sort))
                .hasStatusOk()
                .bodyJson()
                .extractingPath("$.content[*].key")
                .asArray()
                .containsExactlyElementsOf(FIXED_ORDER);
    }

    // --- update ---------------------------------------------------------------------------------------------

    @Test
    void patchNameChangesOnlyNameAndBumpsVersion() {
        UUID id = createProject("TH", "TaskHub", "Team tasks");
        backdate(id);

        assertThat(patch(id, """
                        {"name": "Renamed", "version": 0}
                        """)).hasStatusOk().bodyJson().satisfies(json -> {
            assertThat(json).extractingPath("$.name").isEqualTo("Renamed");
            assertThat(json).extractingPath("$.description").isEqualTo("Team tasks");
            assertThat(json).extractingPath("$.key").isEqualTo("TH");
            assertThat(json).extractingPath("$.version").isEqualTo(1);
            assertThat(json)
                    .extractingPath("$.updatedAt")
                    .asString()
                    .satisfies(updatedAt -> assertThat(Instant.parse(updatedAt)).isAfter(BACKDATED));
        });
        assertThat(storedVersion(id)).isEqualTo(1);
    }

    @Test
    void patchDescriptionChangesOnlyDescription() {
        UUID id = createProject("TH", "TaskHub", "Team tasks");

        assertThat(patch(id, """
                        {"description": "New description", "version": 0}
                        """)).hasStatusOk().bodyJson().satisfies(json -> {
            assertThat(json).extractingPath("$.description").isEqualTo("New description");
            assertThat(json).extractingPath("$.name").isEqualTo("TaskHub");
            assertThat(json).extractingPath("$.key").isEqualTo("TH");
            assertThat(json).extractingPath("$.version").isEqualTo(1);
        });
    }

    @ParameterizedTest(name = "[{index}] {0}")
    @ValueSource(strings = {"""
                {"version": 0}""", """
                {"name": null, "description": null, "version": 0}"""})
    void noOpPatchKeepsFieldsVersionAndUpdatedAt(String body) {
        UUID id = createProject("TH", "TaskHub", "Team tasks");
        backdate(id);

        assertThat(patch(id, body)).hasStatusOk().bodyJson().satisfies(json -> {
            assertThat(json).extractingPath("$.name").isEqualTo("TaskHub");
            assertThat(json).extractingPath("$.description").isEqualTo("Team tasks");
            assertThat(json).extractingPath("$.key").isEqualTo("TH");
            assertThat(json).extractingPath("$.version").isEqualTo(0);
            assertThat(json).extractingPath("$.updatedAt").isEqualTo(BACKDATED.toString());
        });
        assertThat(storedVersion(id)).isZero();
        assertThat(jdbc.sql("SELECT updated_at FROM projects WHERE id = ?")
                        .param(id)
                        .query(OffsetDateTime.class)
                        .single()
                        .toInstant())
                .isEqualTo(BACKDATED);
    }

    @Test
    void staleVersionWithoutFieldsReturns409() {
        UUID id = createProject("TH", "TaskHub", null);
        assertThat(patch(id, """
                        {"name": "Renamed", "version": 0}
                        """)).hasStatusOk();

        assertThat(patch(id, """
                        {"version": 0}
                        """))
                .hasStatus(HttpStatus.CONFLICT)
                .hasContentType(MediaType.APPLICATION_PROBLEM_JSON)
                .bodyJson()
                .extractingPath("$.type")
                .isEqualTo("/problems/conflict");
        assertThat(storedVersion(id)).isEqualTo(1);
    }

    @Test
    void staleVersionWithFieldsReturns409AndLeavesProjectUnchanged() {
        UUID id = createProject("TH", "TaskHub", "Team tasks");
        assertThat(patch(id, """
                        {"name": "First", "version": 0}
                        """)).hasStatusOk();

        assertThat(patch(id, """
                        {"name": "Second", "description": "", "version": 0}
                        """))
                .hasStatus(HttpStatus.CONFLICT)
                .bodyJson()
                .extractingPath("$.type")
                .isEqualTo("/problems/conflict");
        assertThat(mvc.get().uri("/api/v1/projects/{id}", id))
                .hasStatusOk()
                .bodyJson()
                .satisfies(json -> {
                    assertThat(json).extractingPath("$.name").isEqualTo("First");
                    assertThat(json).extractingPath("$.description").isEqualTo("Team tasks");
                    assertThat(json).extractingPath("$.version").isEqualTo(1);
                });
    }

    @Test
    void emptyDescriptionClearsItToNull() {
        UUID id = createProject("TH", "TaskHub", "Team tasks");

        assertThat(patch(id, """
                        {"description": "", "version": 0}
                        """)).hasStatusOk().bodyJson().satisfies(json -> {
            assertThat(json).extractingPath("$.description").isNull();
            assertThat(json).extractingPath("$.name").isEqualTo("TaskHub");
        });
        assertThat(jdbc.sql("SELECT description IS NULL FROM projects WHERE id = ?")
                        .param(id)
                        .query(Boolean.class)
                        .single())
                .isTrue();
    }

    @Test
    void keyInPatchBodyIsIgnored() {
        UUID id = createProject("TH", "TaskHub", null);

        assertThat(patch(id, """
                        {"key": "XX", "name": "Renamed", "version": 0}
                        """)).hasStatusOk().bodyJson().satisfies(json -> {
            assertThat(json).extractingPath("$.key").isEqualTo("TH");
            assertThat(json).extractingPath("$.name").isEqualTo("Renamed");
        });
        assertThat(jdbc.sql("SELECT project_key FROM projects WHERE id = ?")
                        .param(id)
                        .query(String.class)
                        .single())
                .isEqualTo("TH");
    }

    @Test
    void patchUnknownProjectReturns404() {
        assertThat(patch(UNKNOWN_ID, """
                        {"name": "Renamed", "version": 0}
                        """))
                .hasStatus(HttpStatus.NOT_FOUND)
                .bodyJson()
                .extractingPath("$.type")
                .isEqualTo("/problems/not-found");
    }

    // --- delete ---------------------------------------------------------------------------------------------

    @Test
    void deletedProjectIsGone() {
        UUID id = createProject("TH", "TaskHub", null);

        assertThat(mvc.delete().uri("/api/v1/projects/{id}", id)).hasStatus(HttpStatus.NO_CONTENT);

        assertThat(mvc.get().uri("/api/v1/projects/{id}", id)).hasStatus(HttpStatus.NOT_FOUND);
        assertThat(jdbc.sql("SELECT count(*) FROM projects").query(Long.class).single())
                .isZero();
    }

    @Test
    void deleteUnknownProjectReturns404() {
        assertThat(mvc.delete().uri("/api/v1/projects/{id}", UNKNOWN_ID))
                .hasStatus(HttpStatus.NOT_FOUND)
                .bodyJson()
                .extractingPath("$.type")
                .isEqualTo("/problems/not-found");
    }

    // --- helpers --------------------------------------------------------------------------------------------

    /**
     * Inserts five projects directly, with fixed ids and {@code created_at} values, so that no order depends on
     * generated UUIDv7 ids or on the clock:
     *
     * <pre>
     * created_at   key  name     id (last digit)
     * +0s          BB   Delta    2
     * +1s          DD   Alpha    4
     * +2s          AA   Echo     1
     * +3s          EE   Bravo    5
     * +4s          CC   Charlie  3
     * </pre>
     *
     * The required order ({@code createdAt} ascending, then id) is therefore {@link #FIXED_ORDER} = BB, DD, AA,
     * EE, CC, which differs from ordering by name, key or id in either direction and from {@code createdAt}
     * descending. The table is emptied before each test, and the final assertion checks that the fixture holds
     * exactly these five rows in that order.
     */
    private void seedFiveProjects() {
        insertProject("00000000-0000-7000-8000-000000000002", "BB", "Delta", BACKDATED);
        insertProject("00000000-0000-7000-8000-000000000004", "DD", "Alpha", BACKDATED.plusSeconds(1));
        insertProject("00000000-0000-7000-8000-000000000001", "AA", "Echo", BACKDATED.plusSeconds(2));
        insertProject("00000000-0000-7000-8000-000000000005", "EE", "Bravo", BACKDATED.plusSeconds(3));
        insertProject("00000000-0000-7000-8000-000000000003", "CC", "Charlie", BACKDATED.plusSeconds(4));
        assertThat(jdbc.sql("SELECT project_key FROM projects ORDER BY created_at, id")
                        .query(String.class)
                        .list())
                .as("fixture holds exactly these five projects")
                .containsExactlyElementsOf(FIXED_ORDER);
    }

    private void insertProject(String id, String key, Instant createdAt) {
        insertProject(id, key, "Project " + key, createdAt);
    }

    /** Inserts a row directly, bypassing the API, so id and {@code created_at} are fully under test control. */
    private void insertProject(String id, String key, String name, Instant createdAt) {
        jdbc.sql("""
                        INSERT INTO projects (id, project_key, name, created_at, updated_at)
                        VALUES (?, ?, ?, ?, ?)
                        """)
                .param(UUID.fromString(id))
                .param(key)
                .param(name)
                .param(at(createdAt))
                .param(at(createdAt))
                .update();
    }

    private UUID createProject(String key, String name, String description) {
        MvcTestResult created = mvc.post()
                .uri("/api/v1/projects")
                .contentType(MediaType.APPLICATION_JSON)
                .content(description == null ? """
                        {"key": "%s", "name": "%s"}
                        """.formatted(key, name) : """
                        {"key": "%s", "name": "%s", "description": "%s"}
                        """.formatted(key, name, description))
                .exchange();
        assertThat(created).hasStatus(HttpStatus.CREATED);
        String location = created.getResponse().getHeader(HttpHeaders.LOCATION);
        return UUID.fromString(location.substring(location.lastIndexOf('/') + 1));
    }

    private MvcTestResult patch(UUID id, String body) {
        return mvc.patch()
                .uri("/api/v1/projects/{id}", id)
                .contentType(MediaType.APPLICATION_JSON)
                .content(body)
                .exchange();
    }

    /** Moves both timestamps into the past, so "unchanged" and "later" can be asserted exactly. */
    private void backdate(UUID id) {
        jdbc.sql("UPDATE projects SET created_at = ?, updated_at = ? WHERE id = ?")
                .param(at(BACKDATED))
                .param(at(BACKDATED))
                .param(id)
                .update();
    }

    private long storedVersion(UUID id) {
        return jdbc.sql("SELECT version FROM projects WHERE id = ?")
                .param(id)
                .query(Long.class)
                .single();
    }

    private static OffsetDateTime at(Instant instant) {
        return instant.atOffset(ZoneOffset.UTC);
    }

    private MvcTestResult createProject(String key, String name) {
        return mvc.post()
                .uri("/api/v1/projects")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"key": "%s", "name": "%s"}
                        """.formatted(key, name))
                .exchange();
    }
}
