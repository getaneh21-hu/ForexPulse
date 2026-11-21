
package com.getaneh.forexpulse.controller;

import com.getaneh.forexpulse.entity.DataSource;
import com.getaneh.forexpulse.service.DataSourceService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/data-sources")
public class DataSourceController {

    private final DataSourceService dataSourceService;

    public DataSourceController(DataSourceService dataSourceService) {
        this.dataSourceService = dataSourceService;
    }

    // Get all data sources
    @GetMapping
    public List<DataSource> getAllDataSources() {
        return dataSourceService.getAllDataSources();
    }

    // Get enabled data sources
    @GetMapping("/enabled")
    public List<DataSource> getEnabledDataSources() {
        return dataSourceService.getEnabledDataSources();
    }

    // Get a data source by ID
    @GetMapping("/{id}")
    public DataSource getDataSourceById(@PathVariable Long id) {
        return dataSourceService.getDataSourceById(id);
    }

    // Register a new data source
    @PostMapping
    public ResponseEntity<DataSource> createDataSource(
            @Valid @RequestBody DataSource dataSource) {

        DataSource createdDataSource =
                dataSourceService.createDataSource(dataSource);

        return ResponseEntity.status(HttpStatus.CREATED)
                .body(createdDataSource);
    }

    // Update data source configuration
    @PutMapping("/{id}")
    public DataSource updateDataSource(
            @PathVariable Long id,
            @Valid @RequestBody DataSource dataSource) {

        return dataSourceService.updateDataSource(id, dataSource);
    }

    // Enable or disable a data source
    @PatchMapping("/{id}/status")
    public DataSource updateDataSourceStatus(
            @PathVariable Long id,
            @RequestParam boolean enabled) {

        return dataSourceService.updateDataSourceStatus(id, enabled);
    }

    // Delete a data source if it has no dependent records
    @DeleteMapping("/{id}")
    public ResponseEntity<Void> deleteDataSource(@PathVariable Long id) {

        dataSourceService.deleteDataSource(id);

        return ResponseEntity.noContent().build();
    }
}
