
package com.getaneh.forexpulse.entity;

import jakarta.persistence.*;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;

@Entity
@Table(name = "instruments")
@Getter
@Setter
@NoArgsConstructor
public class Instrument {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @NotBlank(message = "Instrument symbol is required.")
    @Size(max = 20, message = "Symbol cannot exceed 20 characters.")
    @Column(nullable = false, unique = true, length = 20)
    private String symbol;

    @NotBlank(message = "Display name is required.")
    @Size(max = 100, message = "Display name cannot exceed 100 characters.")
    @Column(name = "display_name", nullable = false, length = 100)
    private String displayName;

    @NotBlank(message = "Base currency is required.")
    @Pattern(
            regexp = "[A-Z]{3}",
            message = "Invalid currency code."
    )
    @Column(name = "base_currency", nullable = false, length = 3)
    private String baseCurrency;

    @NotBlank(message = "Quote currency is required.")
    @Pattern(
            regexp = "[A-Z]{3}",
            message = "Invalid currency code."
    )
    @Column(name = "quote_currency", nullable = false, length = 3)
    private String quoteCurrency;

    @NotBlank(message = "Asset class is required.")
    @Pattern(
            regexp = "FOREX|METAL",
            message = "Asset class must be FOREX or METAL."
    )
    @Column(name = "asset_class", nullable = false, length = 20)
    private String assetClass;

    @NotNull(message = "Active status is required.")
    @Column(nullable = false)
    private Boolean active = true;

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
