
package com.getaneh.forexpulse.sentiment;

import com.getaneh.forexpulse.entity.DataSource;
import com.getaneh.forexpulse.entity.Instrument;
import com.getaneh.forexpulse.entity.SentimentData;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.concurrent.ThreadLocalRandom;

@Component
public class MockSentimentProvider {

    public SentimentData generate(
            Instrument instrument,
            DataSource dataSource) {

        int longValue = ThreadLocalRandom.current()
                .nextInt(350000, 650001);

        int shortValue = 1000000 - longValue;

        BigDecimal longPercentage =
                BigDecimal.valueOf(longValue, 4);

        BigDecimal shortPercentage =
                BigDecimal.valueOf(shortValue, 4);

        BigDecimal ratio = longPercentage.divide(
                shortPercentage,
                4,
                RoundingMode.HALF_UP
        );

        OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);

        SentimentData sentiment = new SentimentData();
        sentiment.setInstrument(instrument);
        sentiment.setDataSource(dataSource);
        sentiment.setLongPercentage(longPercentage);
        sentiment.setShortPercentage(shortPercentage);
        sentiment.setLongShortRatio(ratio);
        sentiment.setPositioningDescription(
                longValue > shortValue
                        ? "Bullish positioning"
                        : "Bearish positioning"
        );
        sentiment.setSourceTimestamp(now);
        sentiment.setRetrievedAt(now);

        return sentiment;
    }
}
