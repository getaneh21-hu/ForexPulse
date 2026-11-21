
package com.getaneh.forexpulse.mapper;

import com.getaneh.forexpulse.dto.InstrumentResponse;
import com.getaneh.forexpulse.entity.Instrument;

public final class InstrumentMapper {

        private InstrumentMapper() {
    }

    public static InstrumentResponse toResponse(Instrument instrument) {
        if (instrument == null) {
            return null;
        }

        return new InstrumentResponse(
                instrument.getId(),
                instrument.getSymbol(),
                instrument.getDisplayName(),
                instrument.getBaseCurrency(),
                instrument.getQuoteCurrency(),
                instrument.getAssetClass(),
                instrument.getActive()
        );
    }
}