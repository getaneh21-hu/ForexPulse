ALTER TABLE forecasts
ADD COLUMN IF NOT EXISTS source_candle_time
TIMESTAMP WITH TIME ZONE;

CREATE UNIQUE INDEX IF NOT EXISTS
uk_forecast_instrument_timeframe_candle
ON forecasts (
    instrument_id,
    timeframe,
    source_candle_time
);