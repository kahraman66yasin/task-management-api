package com.taskhub.tasks.project;

import static org.assertj.core.api.Assertions.assertThat;

import com.taskhub.tasks.TestcontainersConfiguration;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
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
