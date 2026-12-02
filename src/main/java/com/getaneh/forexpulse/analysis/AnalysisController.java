
package com.getaneh.forexpulse.analysis;

import org.springframework.web.bind.annotation.GetMapping;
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

    @GetMapping
    public TechnicalAnalysisService.AnalysisResult analyze(
            @RequestParam String symbol,
            @RequestParam(defaultValue = "4H") String timeframe) {

        String normalizedTimeframe =
                timeframe.trim().toUpperCase();

        if (!normalizedTimeframe.equals("15M")
                && !normalizedTimeframe.equals("1H")
                && !normalizedTimeframe.equals("4H")
                && !normalizedTimeframe.equals("1D")) {

            throw new IllegalArgumentException(
                    "Supported analysis timeframes are 15M, 1H, 4H, and 1D.");
        }

        return technicalAnalysisService.analyze(
                symbol, normalizedTimeframe);
    }
}
