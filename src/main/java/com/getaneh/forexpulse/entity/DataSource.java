
package com.getaneh.forexpulse.entity;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;

@Entity
@Table(name = "data_sources")
@Getter
@Setter
@NoArgsConstructor
public class DataSource {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "provider_key", nullable = false, unique = true, length = 100)
    private String providerKey;

    @Column(name = "display_name", nullable = false, length = 150)
    private String displayName;

    @Column(name = "source_type", nullable = false, length = 40)
    private String sourceType;

    @Column(columnDefinition = "TEXT")
    private String description;

    @Column(name = "base_url", length = 500)
    private String baseUrl;

    @Column(nullable = false)
    private Boolean enabled = true;

    @Column(name = "polling_interval_seconds", nullable = false)
    private Integer pollingIntervalSeconds = 300;

    @Column(name = "stale_after_seconds", nullable = false)
    private Integer staleAfterSeconds = 1800;

    @Column(name = "created_at", nullable = false, updatable = false)
    private OffsetDateTime createdAt;

    @Column(name = "updated_at", nullable = false)
    private OffsetDateTime updatedAt;

    @PrePersist
    protected void onCreate() {
        OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);
        createdAt = now;
        updatedAt = now;
    }

    @PreUpdate
    protected void onUpdate() {
        updatedAt = OffsetDateTime.now(ZoneOffset.UTC);
    }
}
