package me.maiz.prepare.saaagentdemo.tools.weather;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.util.Map;

@Component
public class WeatherForLocationTool {
    private static final Logger log = LoggerFactory.getLogger(WeatherForLocationTool.class);

    private final RestClient restClient ;

    public WeatherForLocationTool(RestClient.Builder builder) {
        this.restClient = builder
                .baseUrl("https://api.open-meteo.com/v1")
                .build();
    }


    @Tool(description = "根据城市名字查询城市天气信息")
    public CurrentWeather apply(@ToolParam(description = "城市的名字,英文形式，例如：Beijing") String cityName) {
        log.info("【tool】查看城市天气：{}", cityName);
        CurrentWeather currentWeather = getCurrentWeather(cityName);
        log.info("{}结果",currentWeather);
        return currentWeather;
    }

    public CurrentWeather getCurrentWeather(String city) {
        // 1. 城市 -> 坐标
        Map geoResp = restClient.get()
                .uri("https://geocoding-api.open-meteo.com/v1/search?name={city}&count=1&language=zh", city)
                .retrieve()
                .body(Map.class);
        var results = (java.util.List<Map<String, Object>>) geoResp.get("results");
        if (results == null || results.isEmpty()) throw new RuntimeException("城市未找到");
        Map location = results.get(0);
        Double lat = (Double) location.get("latitude");
        Double lon = (Double) location.get("longitude");

        // 2. 坐标 -> 天气
        Map weatherResp = restClient.get()
                .uri("/forecast?latitude={lat}&longitude={lon}&current_weather=true&timezone=auto", lat, lon)
                .retrieve()
                .body(Map.class);
        Map current = (Map) weatherResp.get("current_weather");

        return new CurrentWeather(
                (Number) current.get("temperature"),
                (Number) current.get("windspeed"),
                (Number) current.get("winddirection"),
                (Integer) current.get("weathercode")
        );
    }
}
