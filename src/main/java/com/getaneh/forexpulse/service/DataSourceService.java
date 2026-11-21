
package com.getaneh.forexpulse.service;

import com.getaneh.forexpulse.entity.DataSource;
import com.getaneh.forexpulse.repository.DataSourceRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Service
public class DataSourceService {

    private final DataSourceRepository dataSourceRepository;

    public DataSourceService(DataSourceRepository dataSourceRepository) {
        this.dataSourceRepository = dataSourceRepository;
    }

    // Get all data sources
    public List<DataSource> getAllDataSources() {
        return dataSourceRepository.findAll();
    }

    // Get only enabled data sources
    public List<DataSource> getEnabledDataSources() {
        return dataSourceRepository.findByEnabledTrue();
    }

    // Get a data source by ID
    public DataSource getDataSourceById(Long id) {
        return dataSourceRepository.findById(id)
                .orElseThrow(() ->
                        new RuntimeException(
                                "Data source not found with ID: " + id));
    }

    // Register a new data source
    public DataSource createDataSource(DataSource dataSource) {
        if (dataSource.getId() != null) {
            throw new IllegalArgumentException(
                    "A new data source must not contain an ID.");
        }

        return dataSourceRepository.save(dataSource);
    }

    // Update data source configuration
    @Transactional
    public DataSource updateDataSource(
            Long id, DataSource updatedDataSource) {

        DataSource existingDataSource = getDataSourceById(id);

        existingDataSource.setProviderKey(
                updatedDataSource.getProviderKey());

        existingDataSource.setDisplayName(
                updatedDataSource.getDisplayName());

        existingDataSource.setSourceType(
                updatedDataSource.getSourceType());

        existingDataSource.setDescription(
                updatedDataSource.getDescription());

        existingDataSource.setBaseUrl(
                updatedDataSource.getBaseUrl());

        existingDataSource.setPollingIntervalSeconds(
                updatedDataSource.getPollingIntervalSeconds());

        existingDataSource.setStaleAfterSeconds(
                updatedDataSource.getStaleAfterSeconds());

        return dataSourceRepository.save(existingDataSource);
    }

    // Enable or disable a data source
    @Transactional
    public DataSource updateDataSourceStatus(
            Long id, boolean enabled) {

        DataSource dataSource = getDataSourceById(id);
        dataSource.setEnabled(enabled);

        return dataSourceRepository.save(dataSource);
    }

    // Delete a data source
    public void deleteDataSource(Long id) {
        DataSource dataSource = getDataSourceById(id);
        dataSourceRepository.delete(dataSource);
    }
}
