package com.taskhub.tasks.project;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.time.Instant;
import java.util.UUID;
import org.hibernate.annotations.UuidGenerator;

/**
 * A project groups tasks and (from Session 2) members. Persistence model only: it never leaves the service
 * layer, the API speaks {@link ProjectResponse}.
 */
@Entity
@Table(name = "projects")
public class Project {

    /** UUIDv7: generated without a DB round trip, unguessable, and time-ordered so B-tree inserts stay cheap. */
    @Id
    @UuidGenerator(style = UuidGenerator.Style.VERSION_7)
    private UUID id;

    /** Named projectKey because KEY is a reserved word in JPQL. Exposed as "key" in the API. */
    @Column(name = "project_key", nullable = false, updatable = false, length = 10)
    private String projectKey;

    @Column(nullable = false, length = 100)
    private String name;

    private String description;

    @Column(nullable = false)
    private int nextTaskNumber = 1;

    @Column(nullable = false, updatable = false)
    private Instant createdAt;

    @Column(nullable = false)
    private Instant updatedAt;

    @Version
    private long version;

    /** Required by JPA; not for application code. */
    protected Project() {}

    Project(String projectKey, String name, String description) {
        this.projectKey = projectKey;
        this.name = name;
        this.description = description;
    }

    /**
     * Applies a partial update: {@code null} leaves a field unchanged and an empty description clears it. The key
     * is immutable. Assigning an equal value does not make the entity dirty, so a no-op update keeps
     * {@code version} and {@code updatedAt}.
     */
    void update(String newName, String newDescription) {
        if (newName != null) {
            name = newName;
        }
        if (newDescription != null) {
            description = newDescription.isEmpty() ? null : newDescription;
        }
    }

    @PrePersist
    void onCreate() {
        createdAt = Instant.now();
        updatedAt = createdAt;
    }

    @PreUpdate
    void onUpdate() {
        updatedAt = Instant.now();
    }

    public UUID getId() {
        return id;
    }

    public String getProjectKey() {
        return projectKey;
    }

    public String getName() {
        return name;
    }

    public String getDescription() {
        return description;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }

    public long getVersion() {
        return version;
    }
}
