package org.example.fanfan.controller;

import java.util.Map;

import org.example.fanfan.service.AmapLocationService;
import org.example.fanfan.service.CityLandmarkService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/location")
public class LocationController {

    private final AmapLocationService locationService;
    private final CityLandmarkService landmarkService;

    public LocationController(
            AmapLocationService locationService,
            CityLandmarkService landmarkService
    ) {
        this.locationService = locationService;
        this.landmarkService = landmarkService;
    }

    @GetMapping("/suggestions")
    public Map<String, Object> suggestions(
            @RequestParam(defaultValue = "") String query,
            @RequestParam(defaultValue = "baoding") String city
    ) {
        return locationService.suggest(query, city);
    }

    @GetMapping("/landmarks")
    public Map<String, Object> landmarks(
            @RequestParam(defaultValue = "baoding") String city
    ) {
        return landmarkService.list(city);
    }
}
