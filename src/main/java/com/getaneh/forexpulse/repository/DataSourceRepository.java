
package com.getaneh.forexpulse.repository;

import com.getaneh.forexpulse.entity.DataSource;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import java.util.List;

public interface DataSourceRepository
        extends JpaRepository<DataSource, Long> {

    // Find all enabled data sources
    List<DataSource> findByEnabledTrue();

    // Find a data source by its unique provider key
    Optional<DataSource> findByProviderKey(String providerKey);
}
