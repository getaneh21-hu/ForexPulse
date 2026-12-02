-- Allow ForexPulse forecasts on all four supported timeframes.

ALTER TABLE forecasts
DROP CONSTRAINT chk_forecast_timeframe;

ALTER TABLE forecasts
ADD CONSTRAINT chk_forecast_timeframe
CHECK (timeframe IN ('15M', '1H', '4H', '1D'));