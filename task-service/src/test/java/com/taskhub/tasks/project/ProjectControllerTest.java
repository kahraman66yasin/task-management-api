package com.taskhub.tasks.project;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.verifyNoInteractions;

import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.assertj.MockMvcTester;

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
}
