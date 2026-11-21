
package com.getaneh.forexpulse.analysis;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/analysis")
public class AnalysisController {

    private final TechnicalAnalysisService technicalAnalysisService;

    public AnalysisController(
            TechnicalAnalysisService technicalAnalysisService) {
        this.technicalAnalysisService = technicalAnalysisService;
    }

    @GetMapping("/{symbol}")
    public TechnicalAnalysisService.AnalysisResult analyze(
            @PathVariable String symbol,
            @RequestParam(defaultValue = "4H") String timeframe) {

        return technicalAnalysisService.analyze(symbol, timeframe);
    }
}

