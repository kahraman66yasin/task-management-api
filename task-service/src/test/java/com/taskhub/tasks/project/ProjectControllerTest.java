package com.taskhub.tasks.project;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.params.provider.Arguments.arguments;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.willThrow;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;

/**
 * Web slice: only the MVC layer (controller, validation, exception handler) is started. The service is
 * mocked, so these tests pin down the HTTP contract without a database.
 */
@WebMvcTest(ProjectController.class)
class ProjectControllerTest {

    private static final Instant NOW = Instant.parse("2026-12-06T10:00:00Z");

    @Autowired
    private MockMvcTester mvc;

    @MockitoBean
    private ProjectService projectService;

    @Test
    void createReturns201WithLocationAndBody() {
        UUID id = UUID.randomUUID();
        given(projectService.create(any()))
                .willReturn(new ProjectResponse(id, "TH", "TaskHub", "Team tasks", NOW, NOW, 0L));

        assertThat(mvc.post()
                        .uri("/api/v1/projects")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"key": "TH", "name": "TaskHub", "description": "Team tasks"}
                                """))
                .hasStatus(HttpStatus.CREATED)
                .hasHeader(HttpHeaders.LOCATION, "http://localhost/api/v1/projects/" + id)
                .bodyJson()
                .extractingPath("$.key")
                .isEqualTo("TH");
    }

    @ParameterizedTest(name = "[{index}] {2}")
    @CsvSource(delimiter = '|', textBlock = """
            {"key": "th",  "name": "TaskHub"}                | key  | lowercase key
            {"key": "T",   "name": "TaskHub"}                | key  | key too short
            {"key": "TOOLONGKEYX", "name": "TaskHub"}        | key  | key too long
            {"key": "T1",  "name": "TaskHub"}                | key  | key with digit
            {"name": "TaskHub"}                              | key  | missing key
            {"key": "TH",  "name": "  "}                     | name | blank name
            """)
    void createRejectsInvalidInputWith400ProblemDetail(String body, String invalidField, String scenario) {
        assertThat(mvc.post()
                        .uri("/api/v1/projects")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .hasStatus(HttpStatus.BAD_REQUEST)
                .hasContentType(MediaType.APPLICATION_PROBLEM_JSON)
                .bodyJson()
                .satisfies(json -> {
                    assertThat(json).extractingPath("$.type").isEqualTo("/problems/validation");
                    assertThat(json).extractingPath("$.errors[0].field").isEqualTo(invalidField);
                });

        verifyNoInteractions(projectService);
    }

    @Test
    void createWithMalformedJsonReturns400() {
        assertThat(mvc.post()
                        .uri("/api/v1/projects")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{not json"))
                .hasStatus(HttpStatus.BAD_REQUEST)
                .hasContentType(MediaType.APPLICATION_PROBLEM_JSON);
    }

    @Test
    void createWithDuplicateKeyReturns409() {
        given(projectService.create(any())).willThrow(new ProjectKeyAlreadyExistsException("TH"));

        assertThat(mvc.post()
                        .uri("/api/v1/projects")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"key": "TH", "name": "TaskHub"}
                                """))
                .hasStatus(HttpStatus.CONFLICT)
                .bodyJson()
                .extractingPath("$.type")
                .isEqualTo("/problems/conflict");
    }

    @Test
    void getReturns200WithProject() {
        UUID id = UUID.randomUUID();
        given(projectService.get(id)).willReturn(new ProjectResponse(id, "TH", "TaskHub", null, NOW, NOW, 3L));

        assertThat(mvc.get().uri("/api/v1/projects/{id}", id))
                .hasStatusOk()
                .bodyJson()
                .satisfies(json -> {
                    assertThat(json).extractingPath("$.id").isEqualTo(id.toString());
                    assertThat(json).extractingPath("$.version").isEqualTo(3);
                    assertThat(json).extractingPath("$.createdAt").isEqualTo("2026-12-06T10:00:00Z");
                });
    }

    @Test
    void getUnknownProjectReturns404ProblemDetail() {
        UUID id = UUID.randomUUID();
        given(projectService.get(id)).willThrow(new ProjectNotFoundException(id));

        assertThat(mvc.get().uri("/api/v1/projects/{id}", id))
                .hasStatus(HttpStatus.NOT_FOUND)
                .hasContentType(MediaType.APPLICATION_PROBLEM_JSON)
                .bodyJson()
                .satisfies(json -> {
                    assertThat(json).extractingPath("$.type").isEqualTo("/problems/not-found");
                    assertThat(json).extractingPath("$.detail").asString().contains(id.toString());
                });
    }

    @Test
    void getWithNonUuidIdReturns400() {
        assertThat(mvc.get().uri("/api/v1/projects/not-a-uuid")).hasStatus(HttpStatus.BAD_REQUEST);
    }

    // --- list -----------------------------------------------------------------------------------------------

    @Test
    void listReturnsContentAndPageMetadata() {
        UUID id = UUID.randomUUID();
        given(projectService.list(any()))
                .willReturn(new PageImpl<>(
                        List.of(new ProjectResponse(id, "TH", "TaskHub", null, NOW, NOW, 0L)),
                        PageRequest.of(0, 20),
                        1));

        assertThat(mvc.get().uri("/api/v1/projects")).hasStatusOk().bodyJson().satisfies(json -> {
            assertThat(json).extractingPath("$").asMap().containsOnlyKeys("content", "page");
            assertThat(json).extractingPath("$.content[0].id").isEqualTo(id.toString());
            assertThat(json).extractingPath("$.content[0].key").isEqualTo("TH");
            assertThat(json)
                    .extractingPath("$.page")
                    .asMap()
                    .containsOnlyKeys("size", "number", "totalElements", "totalPages");
            assertThat(json).extractingPath("$.page.totalElements").isEqualTo(1);
        });
    }

    @Test
    void listDefaultsToFirstPageOf20() {
        given(projectService.list(any())).willReturn(Page.empty());

        assertThat(mvc.get().uri("/api/v1/projects")).hasStatusOk();

        assertThat(requestedPage().getPageNumber()).isZero();
        assertThat(requestedPage().getPageSize()).isEqualTo(20);
    }

    @Test
    void listPassesPageAndSizeToService() {
        given(projectService.list(any())).willReturn(Page.empty());

        assertThat(mvc.get().uri("/api/v1/projects?page=3&size=7")).hasStatusOk();

        assertThat(requestedPage().getPageNumber()).isEqualTo(3);
        assertThat(requestedPage().getPageSize()).isEqualTo(7);
    }

    @Test
    void listCapsPageSizeAt100() {
        given(projectService.list(any())).willReturn(Page.empty());

        assertThat(mvc.get().uri("/api/v1/projects?size=500")).hasStatusOk();

        assertThat(requestedPage().getPageSize()).isEqualTo(100);
    }

    // --- update ---------------------------------------------------------------------------------------------

    @Test
    void patchReturns200WithUpdatedProject() {
        UUID id = UUID.randomUUID();
        given(projectService.update(id, new UpdateProjectRequest("Renamed", null, 0L)))
                .willReturn(new ProjectResponse(id, "TH", "Renamed", null, NOW, NOW, 1L));

        assertThat(patch(id, """
                        {"name": "Renamed", "version": 0}
                        """)).hasStatusOk().bodyJson().satisfies(json -> {
            assertThat(json).extractingPath("$.name").isEqualTo("Renamed");
            assertThat(json).extractingPath("$.version").isEqualTo(1);
        });
    }

    @Test
    void patchIgnoresKeyInBody() {
        UUID id = UUID.randomUUID();
        given(projectService.update(id, new UpdateProjectRequest("Renamed", null, 0L)))
                .willReturn(new ProjectResponse(id, "TH", "Renamed", null, NOW, NOW, 1L));

        assertThat(patch(id, """
                        {"key": "XX", "name": "Renamed", "version": 0}
                        """))
                .hasStatusOk()
                .bodyJson()
                .extractingPath("$.key")
                .isEqualTo("TH");
    }

    @ParameterizedTest(name = "[{index}] {0}")
    @MethodSource("validPatchBodies")
    void patchAcceptsOmittedOrNullOptionalFields(String scenario, String body, UpdateProjectRequest expected) {
        UUID id = UUID.randomUUID();
        given(projectService.update(id, expected))
                .willReturn(new ProjectResponse(id, "TH", "TaskHub", null, NOW, NOW, 0L));

        assertThat(patch(id, body)).hasStatusOk();

        verify(projectService).update(id, expected);
    }

    static Stream<Arguments> validPatchBodies() {
        return Stream.of(
                arguments("only version", "{\"version\": 0}", new UpdateProjectRequest(null, null, 0L)),
                arguments(
                        "null name and description",
                        "{\"name\": null, \"description\": null, \"version\": 0}",
                        new UpdateProjectRequest(null, null, 0L)),
                arguments(
                        "empty description",
                        "{\"description\": \"\", \"version\": 0}",
                        new UpdateProjectRequest(null, "", 0L)),
                arguments(
                        "name of 100 characters",
                        "{\"name\": \"" + "n".repeat(100) + "\", \"version\": 0}",
                        new UpdateProjectRequest("n".repeat(100), null, 0L)),
                arguments(
                        "description of 10000 characters",
                        "{\"description\": \"" + "d".repeat(10_000) + "\", \"version\": 0}",
                        new UpdateProjectRequest(null, "d".repeat(10_000), 0L)));
    }

    @ParameterizedTest(name = "[{index}] {0}")
    @MethodSource("invalidPatchBodies")
    void patchRejectsInvalidInputWith400ProblemDetail(String scenario, String body, String invalidField) {
        assertThat(patch(UUID.randomUUID(), body))
                .hasStatus(HttpStatus.BAD_REQUEST)
                .hasContentType(MediaType.APPLICATION_PROBLEM_JSON)
                .bodyJson()
                .satisfies(json -> {
                    assertThat(json).extractingPath("$.type").isEqualTo("/problems/validation");
                    assertThat(json).extractingPath("$.errors[0].field").isEqualTo(invalidField);
                });

        verifyNoInteractions(projectService);
    }

    static Stream<Arguments> invalidPatchBodies() {
        return Stream.of(
                arguments("empty name", "{\"name\": \"\", \"version\": 0}", "name"),
                arguments("whitespace-only name", "{\"name\": \"   \", \"version\": 0}", "name"),
                arguments(
                        "name over 100 characters", "{\"name\": \"" + "n".repeat(101) + "\", \"version\": 0}", "name"),
                arguments(
                        "description over 10000 characters",
                        "{\"description\": \"" + "d".repeat(10_001) + "\", \"version\": 0}",
                        "description"),
                arguments("missing version", "{\"name\": \"Renamed\"}", "version"),
                arguments("null version", "{\"name\": \"Renamed\", \"version\": null}", "version"));
    }

    @Test
    void patchWithStaleVersionReturns409ProblemDetail() {
        UUID id = UUID.randomUUID();
        given(projectService.update(any(), any())).willThrow(new StaleProjectVersionException(id, 0L, 1L));

        assertThat(patch(id, """
                        {"name": "Renamed", "version": 0}
                        """))
                .hasStatus(HttpStatus.CONFLICT)
                .hasContentType(MediaType.APPLICATION_PROBLEM_JSON)
                .bodyJson()
                .extractingPath("$.type")
                .isEqualTo("/problems/conflict");
    }

    @ParameterizedTest(name = "[{index}] {0}")
    @MethodSource("optimisticLockingFailures")
    void optimisticLockingFailureReturns409ProblemDetail(String scenario, RuntimeException failure) {
        given(projectService.update(any(), any())).willThrow(failure);

        assertThat(patch(UUID.randomUUID(), """
                        {"name": "Renamed", "version": 0}
                        """))
                .hasStatus(HttpStatus.CONFLICT)
                .hasContentType(MediaType.APPLICATION_PROBLEM_JSON)
                .bodyJson()
                .extractingPath("$.type")
                .isEqualTo("/problems/conflict");
    }

    static Stream<Arguments> optimisticLockingFailures() {
        return Stream.of(
                arguments(
                        "OptimisticLockingFailureException",
                        new OptimisticLockingFailureException("Row was updated by another transaction")),
                arguments(
                        "ObjectOptimisticLockingFailureException",
                        new ObjectOptimisticLockingFailureException(Project.class, UUID.randomUUID())));
    }

    @Test
    void patchUnknownProjectReturns404ProblemDetail() {
        UUID id = UUID.randomUUID();
        given(projectService.update(any(), any())).willThrow(new ProjectNotFoundException(id));

        assertThat(patch(id, """
                        {"name": "Renamed", "version": 0}
                        """))
                .hasStatus(HttpStatus.NOT_FOUND)
                .bodyJson()
                .extractingPath("$.type")
                .isEqualTo("/problems/not-found");
    }

    @Test
    void patchWithNonUuidIdReturns400() {
        assertThat(mvc.patch()
                        .uri("/api/v1/projects/not-a-uuid")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"version\": 0}"))
                .hasStatus(HttpStatus.BAD_REQUEST);
    }

    // --- delete ---------------------------------------------------------------------------------------------

    @Test
    void deleteReturns204() {
        UUID id = UUID.randomUUID();

        assertThat(mvc.delete().uri("/api/v1/projects/{id}", id)).hasStatus(HttpStatus.NO_CONTENT);

        verify(projectService).delete(id);
    }

    @Test
    void deleteUnknownProjectReturns404ProblemDetail() {
        UUID id = UUID.randomUUID();
        willThrow(new ProjectNotFoundException(id)).given(projectService).delete(id);

        assertThat(mvc.delete().uri("/api/v1/projects/{id}", id))
                .hasStatus(HttpStatus.NOT_FOUND)
                .bodyJson()
                .extractingPath("$.type")
                .isEqualTo("/problems/not-found");
    }

    @Test
    void deleteWithNonUuidIdReturns400() {
        assertThat(mvc.delete().uri("/api/v1/projects/not-a-uuid")).hasStatus(HttpStatus.BAD_REQUEST);
    }

    // --- helpers --------------------------------------------------------------------------------------------

    private MvcTestResult patch(UUID id, String body) {
        return mvc.patch()
                .uri("/api/v1/projects/{id}", id)
                .contentType(MediaType.APPLICATION_JSON)
                .content(body)
                .exchange();
    }

    /** The {@link Pageable} the controller handed to the service. */
    private Pageable requestedPage() {
        ArgumentCaptor<Pageable> captor = ArgumentCaptor.forClass(Pageable.class);
        verify(projectService).list(captor.capture());
        return captor.getValue();
    }
}
