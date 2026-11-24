
package com.getaneh.forexpulse.marketdata;

import java.math.BigDecimal;

public record SiftingIoCandle(
        long t,
        BigDecimal o,
        BigDecimal h,
        BigDecimal l,
        BigDecimal c,
        BigDecimal v
) {
}
