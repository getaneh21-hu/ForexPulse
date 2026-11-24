
-- V6: Register SiftingIO market data provider

INSERT INTO data_sources (
    provider_key,
    display_name,
    source_type,
    description,
    base_url,
    enabled,
    polling_interval_seconds,
    stale_after_seconds
)
VALUES (
    'siftingio',
    'SiftingIO Market Data',
    'MARKET_DATA',
    'Provides historical Forex and Gold OHLC market candles.',
    'https://api.sifting.io',
    TRUE,
    300,
    1800
)
ON CONFLICT (provider_key) DO NOTHING;
