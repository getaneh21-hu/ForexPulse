-- V4: Register mock sentiment provider

INSERT INTO data_sources (
    provider_key,
    display_name,
    source_type,
    description,
    enabled,
    polling_interval_seconds,
    stale_after_seconds
)
VALUES (
    'mock',
    'Mock Sentiment Provider',
    'BROKER_SENTIMENT',
    'Generates simulated market sentiment data for development.',
    TRUE,
    60,
    1800
)
ON CONFLICT (provider_key) DO NOTHING;
