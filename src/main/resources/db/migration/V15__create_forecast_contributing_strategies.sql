
CREATE TABLE forecast_contributing_strategies (
    id BIGSERIAL PRIMARY KEY,

    forecast_id BIGINT NOT NULL,

    strategy_id VARCHAR(100) NOT NULL,
    strategy_name VARCHAR(150) NOT NULL,

    direction VARCHAR(10) NOT NULL,

    confidence_score NUMERIC(7, 4) NOT NULL,

    confirmation_time TIMESTAMP WITH TIME ZONE NOT NULL,

    CONSTRAINT fk_forecast_contributing_strategies_forecast
        FOREIGN KEY (forecast_id)
        REFERENCES forecasts(id)
        ON DELETE CASCADE,

    CONSTRAINT chk_contributing_strategy_direction
        CHECK (direction IN ('BULLISH', 'BEARISH')),

    CONSTRAINT chk_contributing_strategy_confidence
        CHECK (confidence_score > 0 AND confidence_score <= 100),

    CONSTRAINT uk_forecast_contributing_strategy
        UNIQUE (forecast_id, strategy_id)
);

CREATE INDEX idx_forecast_contributing_strategies_forecast_id
    ON forecast_contributing_strategies(forecast_id);
