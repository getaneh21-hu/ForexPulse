
-- Store the market price when the forecast is generated.
ALTER TABLE forecasts
    ADD COLUMN reference_price NUMERIC(20, 8);

-- Store the actual market price at the forecast target time.
ALTER TABLE forecasts
    ADD COLUMN actual_price NUMERIC(20, 8);

-- Store the actual direction of the market movement.
ALTER TABLE forecasts
    ADD COLUMN actual_direction VARCHAR(10);

-- Store whether the forecast was correct.
ALTER TABLE forecasts
    ADD COLUMN evaluation_result VARCHAR(20);

-- Store when the forecast was evaluated.
ALTER TABLE forecasts
    ADD COLUMN evaluated_at TIMESTAMP WITH TIME ZONE;

-- Validate actual direction values.
ALTER TABLE forecasts
    ADD CONSTRAINT chk_forecast_actual_direction
    CHECK (
        actual_direction IS NULL
        OR actual_direction IN ('UP', 'DOWN', 'NEUTRAL')
    );

-- Validate evaluation results.
ALTER TABLE forecasts
    ADD CONSTRAINT chk_forecast_evaluation_result
    CHECK (
        evaluation_result IS NULL
        OR evaluation_result IN ('CORRECT', 'INCORRECT')
    );

-- Index forecasts waiting for evaluation.
CREATE INDEX idx_forecasts_pending_evaluation
    ON forecasts (target_time)
    WHERE evaluated_at IS NULL;
