
-- Store the market price when the forecast is generated.
ALTER TABLE forecasts
    ADD COLUMN IF NOT EXISTS reference_price NUMERIC(20, 8);

-- Store the actual market price at the forecast target time.
ALTER TABLE forecasts
    ADD COLUMN IF NOT EXISTS actual_price NUMERIC(20, 8);

-- Store the actual market direction.
ALTER TABLE forecasts
    ADD COLUMN IF NOT EXISTS actual_direction VARCHAR(10);

-- Store whether the forecast was correct.
ALTER TABLE forecasts
    ADD COLUMN IF NOT EXISTS evaluation_result VARCHAR(20);

-- Store when the forecast was evaluated.
ALTER TABLE forecasts
    ADD COLUMN IF NOT EXISTS evaluated_at TIMESTAMP WITH TIME ZONE;

-- Add direction constraint only if it does not already exist.
DO $$
BEGIN
    IF NOT EXISTS (
        SELECT 1
        FROM pg_constraint
        WHERE conname = 'chk_forecast_actual_direction'
          AND conrelid = 'forecasts'::regclass
    ) THEN
        ALTER TABLE forecasts
            ADD CONSTRAINT chk_forecast_actual_direction
            CHECK (
                actual_direction IS NULL
                OR actual_direction IN ('UP', 'DOWN', 'NEUTRAL')
            );
    END IF;
END $$;

-- Add evaluation constraint only if it does not already exist.
DO $$
BEGIN
    IF NOT EXISTS (
        SELECT 1
        FROM pg_constraint
        WHERE conname = 'chk_forecast_evaluation_result'
          AND conrelid = 'forecasts'::regclass
    ) THEN
        ALTER TABLE forecasts
            ADD CONSTRAINT chk_forecast_evaluation_result
            CHECK (
                evaluation_result IS NULL
                OR evaluation_result IN ('CORRECT', 'INCORRECT')
            );
    END IF;
END $$;

-- Index forecasts waiting for evaluation.
CREATE INDEX IF NOT EXISTS idx_forecasts_pending_evaluation
    ON forecasts (target_time)
    WHERE evaluated_at IS NULL;
