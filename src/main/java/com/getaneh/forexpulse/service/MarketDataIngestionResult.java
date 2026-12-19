
package com.getaneh.forexpulse.service;

import java.time.OffsetDateTime;

public record MarketDataIngestionResult(
        String symbol,
        String timeframe,
        int providerReturned,
        int inserted,
        int updated,
        int unchanged,
        int skippedOutOfRange,
        int skippedFuture,
        OffsetDateTime latestCandleTime,
        OffsetDateTime latestChangedCandleTime
) {
    public int changedCount() {
        return inserted + updated;
    }

    public boolean hasChanges() {
        return changedCount() > 0;
    }
}
