
CREATE TABLE market_session_state (
    id BIGSERIAL PRIMARY KEY,
    instrument_id BIGINT NOT NULL UNIQUE,
    session_status VARCHAR(20) NOT NULL,
    session_opened_at TIMESTAMPTZ,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,

    CONSTRAINT fk_market_session_instrument
        FOREIGN KEY (instrument_id)
        REFERENCES instruments(id),

    CONSTRAINT chk_market_session_status
        CHECK (session_status IN (
            'OPEN',
            'CLOSED',
            'DAILY_BREAK',
            'HOLIDAY'
        ))
);

CREATE TABLE market_data_readiness (
    id BIGSERIAL PRIMARY KEY,
    instrument_id BIGINT NOT NULL,
    timeframe VARCHAR(10) NOT NULL,
    readiness_status VARCHAR(20) NOT NULL DEFAULT 'WAITING',
    session_opened_at TIMESTAMPTZ,
    last_qualifying_candle_time TIMESTAMPTZ,
    last_validated_at TIMESTAMPTZ,
    status_reason VARCHAR(255),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,

    CONSTRAINT fk_market_readiness_instrument
        FOREIGN KEY (instrument_id)
        REFERENCES instruments(id),

    CONSTRAINT uk_market_readiness_instrument_timeframe
        UNIQUE (instrument_id, timeframe),

    CONSTRAINT chk_market_readiness_timeframe
        CHECK (timeframe IN ('15M', '1H', '4H', '1D')),

    CONSTRAINT chk_market_readiness_status
        CHECK (readiness_status IN (
            'WAITING',
            'COLLECTING',
            'READY',
            'INVALID'
        ))
);

CREATE INDEX idx_market_readiness_status
    ON market_data_readiness (readiness_status);
