
package com.getaneh.forexpulse.dto;

import com.getaneh.forexpulse.entity.SentimentData;

import java.math.BigDecimal;
import java.time.OffsetDateTime;

public record SentimentDataResponse(
        Long id,
        InstrumentInfo instrument,
        DataSourceInfo dataSource,
        BigDecimal longPercentage,
        BigDecimal shortPercentage,
        BigDecimal longShortRatio,
        String positioningDescription,
        OffsetDateTime sourceTimestamp,
        OffsetDateTime retrievedAt
) {

    public static SentimentDataResponse from(SentimentData data) {
        return new SentimentDataResponse(
                data.getId(),
                new InstrumentInfo(
                        data.getInstrument().getId(),
                        data.getInstrument().getSymbol(),
                        data.getInstrument().getDisplayName(),
                        data.getInstrument().getBaseCurrency(),
                        data.getInstrument().getQuoteCurrency(),
                        data.getInstrument().getAssetClass(),
                        data.getInstrument().getActive()
                ),
                new DataSourceInfo(
                        data.getDataSource().getId(),
                        data.getDataSource().getProviderKey(),
                        data.getDataSource().getDisplayName(),
                        data.getDataSource().getSourceType(),
                        data.getDataSource().getEnabled()
                ),
                data.getLongPercentage(),
                data.getShortPercentage(),
                data.getLongShortRatio(),
                data.getPositioningDescription(),
                data.getSourceTimestamp(),
                data.getRetrievedAt()
        );
    }

    public record InstrumentInfo(
            Long id,
            String symbol,
            String displayName,
            String baseCurrency,
            String quoteCurrency,
            String assetClass,
            Boolean active
    ) {}

    public record DataSourceInfo(
            Long id,
            String providerKey,
            String displayName,
            String sourceType,
            Boolean enabled
    ) {}
}
