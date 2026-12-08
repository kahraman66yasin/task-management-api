package com.taskhub.tasks.project;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;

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

    // --- list -----------------------------------------------------------------------------------------------

    @Test
    void listAppliesFixedOrderAndIgnoresClientSort() {
        given(projects.findAll(any(Pageable.class))).willReturn(Page.empty());

        service.list(PageRequest.of(1, 2, Sort.by(Sort.Direction.DESC, "name")));

        ArgumentCaptor<Pageable> used = ArgumentCaptor.forClass(Pageable.class);
        verify(projects).findAll(used.capture());
        assertThat(used.getValue().getPageNumber()).isEqualTo(1);
        assertThat(used.getValue().getPageSize()).isEqualTo(2);
        assertThat(used.getValue().getSort()).isEqualTo(Sort.by(Sort.Order.asc("createdAt"), Sort.Order.asc("id")));
    }

    @Test
    void listMapsEntitiesToDtos() {
        given(projects.findAll(any(Pageable.class)))
                .willReturn(new PageImpl<>(List.of(project("Team tasks")), PageRequest.of(0, 20), 1));

        Page<ProjectResponse> page = service.list(PageRequest.of(0, 20));

        assertThat(page.getContent()).singleElement().satisfies(response -> {
            assertThat(response.key()).isEqualTo("TH");
            assertThat(response.name()).isEqualTo("TaskHub");
        });
        assertThat(page.getTotalElements()).isEqualTo(1);
    }

    // --- update ---------------------------------------------------------------------------------------------

    @Test
    void updateWithOnlyNameChangesNameAndKeepsDescriptionAndKey() {
        UUID id = existingProject("Team tasks");

        ProjectResponse response = service.update(id, new UpdateProjectRequest("Renamed", null, 0L));

        assertThat(response.name()).isEqualTo("Renamed");
        assertThat(response.description()).isEqualTo("Team tasks");
        assertThat(response.key()).isEqualTo("TH");
    }

    @Test
    void updateWithOnlyDescriptionChangesDescriptionAndKeepsName() {
        UUID id = existingProject("Team tasks");

        ProjectResponse response = service.update(id, new UpdateProjectRequest(null, "New description", 0L));

        assertThat(response.name()).isEqualTo("TaskHub");
        assertThat(response.description()).isEqualTo("New description");
        assertThat(response.key()).isEqualTo("TH");
    }

    @Test
    void updateWithEmptyDescriptionClearsItToNull() {
        UUID id = existingProject("Team tasks");

        ProjectResponse response = service.update(id, new UpdateProjectRequest(null, "", 0L));

        assertThat(response.description()).isNull();
        assertThat(response.name()).isEqualTo("TaskHub");
    }

    @Test
    void updateWithoutFieldsChangesNothing() {
        UUID id = existingProject("Team tasks");

        ProjectResponse response = service.update(id, new UpdateProjectRequest(null, null, 0L));

        assertThat(response.name()).isEqualTo("TaskHub");
        assertThat(response.description()).isEqualTo("Team tasks");
        assertThat(response.key()).isEqualTo("TH");
        assertThat(response.version()).isZero();
    }

    @Test
    void updateWithStaleVersionAndNoFieldsIsRejected() {
        UUID id = existingProject("Team tasks");

        assertThatThrownBy(() -> service.update(id, new UpdateProjectRequest(null, null, 5L)))
                .isInstanceOf(StaleProjectVersionException.class)
                .hasMessageContaining(id.toString());
    }

    @Test
    void updateWithStaleVersionDoesNotApplyFields() {
        Project project = project("Team tasks");
        UUID id = UUID.randomUUID();
        given(projects.findById(id)).willReturn(Optional.of(project));

        assertThatThrownBy(() -> service.update(id, new UpdateProjectRequest("Renamed", "", 5L)))
                .isInstanceOf(StaleProjectVersionException.class);
        assertThat(project.getName()).isEqualTo("TaskHub");
        assertThat(project.getDescription()).isEqualTo("Team tasks");
    }

    @Test
    void updateThrowsNotFoundForUnknownId() {
        UUID id = UUID.randomUUID();
        given(projects.findById(id)).willReturn(Optional.empty());

        assertThatThrownBy(() -> service.update(id, new UpdateProjectRequest("Renamed", null, 0L)))
                .isInstanceOf(ProjectNotFoundException.class)
                .hasMessageContaining(id.toString());
    }

    // --- delete ---------------------------------------------------------------------------------------------

    @Test
    void deleteRemovesExistingProject() {
        Project project = project(null);
        UUID id = UUID.randomUUID();
        given(projects.findById(id)).willReturn(Optional.of(project));

        service.delete(id);

        verify(projects).delete(project);
    }

    @Test
    void deleteThrowsNotFoundForUnknownIdWithoutDeleting() {
        UUID id = UUID.randomUUID();
        given(projects.findById(id)).willReturn(Optional.empty());

        assertThatThrownBy(() -> service.delete(id))
                .isInstanceOf(ProjectNotFoundException.class)
                .hasMessageContaining(id.toString());
        verify(projects, never()).delete(any());
    }

    // --- helpers --------------------------------------------------------------------------------------------

    /** A project as loaded from the database: key TH, name TaskHub, version 0. */
    private static Project project(String description) {
        return new Project("TH", "TaskHub", description);
    }

    private UUID existingProject(String description) {
        UUID id = UUID.randomUUID();
        given(projects.findById(id)).willReturn(Optional.of(project(description)));
        return id;
    }
}
