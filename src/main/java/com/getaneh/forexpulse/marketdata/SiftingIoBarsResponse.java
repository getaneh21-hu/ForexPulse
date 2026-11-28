
package com.getaneh.forexpulse.marketdata;

import java.util.List;

public record SiftingIoBarsResponse(
        List<SiftingIoCandle> data,
        Meta meta
) {
    public record Meta(
            String as_of,
            String symbol,
            String interval,
            String next_cursor
    ) {
    }
}
