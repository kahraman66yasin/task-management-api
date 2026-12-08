package com.taskhub.tasks.project;

import static org.assertj.core.api.Assertions.assertThat;

import com.taskhub.tasks.TestcontainersConfiguration;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.web.client.RestClient;

/**
 * Two real HTTP requests race to update the same project with the same {@code version}. Whichever wins, exactly
 * one must succeed and the other must get a 409 Problem Detail, never a 500. The exact interleaving is not
 * controlled: the assertion holds for every possible ordering, so the test cannot flake.
 */
@Import(TestcontainersConfiguration.class)
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class ProjectConcurrencyIT {

    @Value("${local.server.port}")
    private int port;

    @Autowired
    private JdbcClient jdbc;

    private RestClient http;

    @BeforeEach
    void setUp() {
        jdbc.sql("DELETE FROM projects").update();
        http = RestClient.builder()
                .baseUrl("http://localhost:" + port + "/api/v1/projects")
                // Return every response as-is instead of throwing on 4xx/5xx: the statuses are what we assert.
                .defaultStatusHandler(status -> true, (request, response) -> {})
                .build();
    }

    @Test
    void concurrentPatchesWithSameVersionYieldOneSuccessAndOneConflict() throws Exception {
        String location = http.post()
                .contentType(MediaType.APPLICATION_JSON)
                .body("""
                        {"key": "TH", "name": "TaskHub"}
                        """)
                .retrieve()
                .toBodilessEntity()
                .getHeaders()
                .getFirst(HttpHeaders.LOCATION);
        UUID id = UUID.fromString(location.substring(location.lastIndexOf('/') + 1));

        CountDownLatch start = new CountDownLatch(1);
        List<ResponseEntity<String>> responses;
        try (ExecutorService executor = Executors.newFixedThreadPool(2)) {
            Future<ResponseEntity<String>> first = executor.submit(() -> patchAfter(start, id, "Writer one"));
            Future<ResponseEntity<String>> second = executor.submit(() -> patchAfter(start, id, "Writer two"));
            start.countDown();
            responses = List.of(first.get(30, TimeUnit.SECONDS), second.get(30, TimeUnit.SECONDS));
        }

        assertThat(responses)
                .extracting(response -> response.getStatusCode().value())
                .containsExactlyInAnyOrder(200, 409);
        ResponseEntity<String> loser = responses.stream()
                .filter(response -> response.getStatusCode().value() == 409)
                .findFirst()
                .orElseThrow();
        assertThat(loser.getHeaders().getContentType()).isEqualTo(MediaType.APPLICATION_PROBLEM_JSON);
        assertThat(loser.getBody()).contains("\"type\":\"/problems/conflict\"");
        assertThat(jdbc.sql("SELECT version FROM projects WHERE id = ?")
                        .param(id)
                        .query(Long.class)
                        .single())
                .isEqualTo(1);
    }

    private ResponseEntity<String> patchAfter(CountDownLatch start, UUID id, String name) throws InterruptedException {
        if (!start.await(10, TimeUnit.SECONDS)) {
            throw new IllegalStateException("start signal not received");
        }
        return http.patch()
                .uri("/{id}", id)
                .contentType(MediaType.APPLICATION_JSON)
                .body("""
                        {"name": "%s", "version": 0}
                        """.formatted(name))
                .retrieve()
                .toEntity(String.class);
    }
}
