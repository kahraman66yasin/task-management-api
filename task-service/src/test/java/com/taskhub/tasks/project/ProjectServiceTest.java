package com.taskhub.tasks.project;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** Business rules of {@link ProjectService} in isolation: no Spring context, no database, milliseconds to run. */
class ProjectServiceTest {

    private final ProjectRepository projects = mock(ProjectRepository.class);
    private final ProjectService service = new ProjectService(projects);

    @Test
    void createSavesProjectAndReturnsDto() {
        given(projects.existsByProjectKey("TH")).willReturn(false);
        given(projects.save(any(Project.class))).willAnswer(invocation -> invocation.getArgument(0));

        ProjectResponse response = service.create(new CreateProjectRequest("TH", "TaskHub", "Team tasks"));

        assertThat(response.key()).isEqualTo("TH");
        assertThat(response.name()).isEqualTo("TaskHub");
        assertThat(response.description()).isEqualTo("Team tasks");
    }

    @Test
    void createRejectsDuplicateKeyWithoutSaving() {
        given(projects.existsByProjectKey("TH")).willReturn(true);

        assertThatThrownBy(() -> service.create(new CreateProjectRequest("TH", "TaskHub", null)))
                .isInstanceOf(ProjectKeyAlreadyExistsException.class)
                .hasMessageContaining("TH");
        verify(projects, never()).save(any());
    }

    @Test
    void getThrowsNotFoundForUnknownId() {
        UUID id = UUID.randomUUID();
        given(projects.findById(id)).willReturn(Optional.empty());

        assertThatThrownBy(() -> service.get(id))
                .isInstanceOf(ProjectNotFoundException.class)
                .hasMessageContaining(id.toString());
    }
}
