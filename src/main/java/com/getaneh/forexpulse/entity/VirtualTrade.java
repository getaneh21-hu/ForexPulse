
package com.getaneh.forexpulse.entity;

import jakarta.persistence.*;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.OffsetDateTime;

@Entity
@Table(name = "virtual_trades")
@Getter
@Setter
@NoArgsConstructor
public class VirtualTrade {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @NotNull
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "instrument_id", nullable = false)
    private Instrument instrument;

    @NotBlank
    @Column(nullable = false, length = 10)
    private String direction;

    @NotNull
    @DecimalMin("0.00000001")
    @Column(name = "entry_price", nullable = false, precision = 20, scale = 8)
    private BigDecimal entryPrice;

    @DecimalMin("0.00000001")
    @Column(name = "stop_loss", precision = 20, scale = 8)
    private BigDecimal stopLoss;

    @DecimalMin("0.00000001")
    @Column(name = "take_profit", precision = 20, scale = 8)
    private BigDecimal takeProfit;

    @DecimalMin("0.00000001")
    @Column(name = "exit_price", precision = 20, scale = 8)
    private BigDecimal exitPrice;

    @NotNull
    @DecimalMin("0.00000001")
    @Column(name = "position_size", nullable = false, precision = 20, scale = 8)
    private BigDecimal positionSize;

    @Column(name = "profit_loss", precision = 20, scale = 8)
    private BigDecimal profitLoss;

    @NotBlank
    @Column(nullable = false, length = 20)
    private String status;

    @NotNull
    @Column(name = "opened_at", nullable = false)
    private OffsetDateTime openedAt;

    @Column(name = "closed_at")
    private OffsetDateTime closedAt;
}
