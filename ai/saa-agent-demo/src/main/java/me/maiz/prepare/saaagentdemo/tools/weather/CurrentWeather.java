package me.maiz.prepare.saaagentdemo.tools.weather;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;

@JsonIgnoreProperties(ignoreUnknown = true)
public record CurrentWeather(
        Number temperature,
        Number windspeed,
        Number winddirection,
        @JsonProperty("weathercode") Integer weatherCode
) {}