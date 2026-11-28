-- V8: Allow 1H market-price candles

ALTER TABLE market_prices
DROP CONSTRAINT chk_market_price_timeframe;

ALTER TABLE market_prices
ADD CONSTRAINT chk_market_price_timeframe
CHECK (timeframe IN ('15M', '1H', '4H', '1D', '1W'));
