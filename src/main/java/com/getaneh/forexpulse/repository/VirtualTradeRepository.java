
package com.getaneh.forexpulse.repository;

import com.getaneh.forexpulse.entity.Instrument;
import com.getaneh.forexpulse.entity.VirtualTrade;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface VirtualTradeRepository
        extends JpaRepository<VirtualTrade, Long> {

    // Find trades by status, newest first
    List<VirtualTrade> findByStatusOrderByOpenedAtDesc(
            String status);

    // Find all trades for an instrument, newest first
    List<VirtualTrade> findByInstrumentOrderByOpenedAtDesc(
            Instrument instrument);
}
