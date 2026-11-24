
-- Separate market direction from trading signal.

ALTER TABLE forecasts
ADD COLUMN signal VARCHAR(10) NOT NULL DEFAULT 'WAIT';

-- Preserve the meaning of existing forecasts.
UPDATE forecasts
SET signal = CASE
    WHEN predicted_direction = 'BUY' THEN 'BUY'
    WHEN predicted_direction = 'SELL' THEN 'SELL'
    ELSE 'WAIT'
END;

UPDATE forecasts
SET predicted_direction = CASE
    WHEN predicted_direction = 'BUY' THEN 'UP'
    WHEN predicted_direction = 'SELL' THEN 'DOWN'
    ELSE 'NEUTRAL'
END;

-- Update allowed market directions.
ALTER TABLE forecasts
DROP CONSTRAINT chk_forecast_direction;

ALTER TABLE forecasts
ADD CONSTRAINT chk_forecast_direction
CHECK (predicted_direction IN ('UP', 'DOWN', 'NEUTRAL'));

-- Validate trading signals.
ALTER TABLE forecasts
ADD CONSTRAINT chk_forecast_signal
CHECK (signal IN ('BUY', 'SELL', 'WAIT'));

