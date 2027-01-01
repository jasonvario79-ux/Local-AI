package com.example.ggufchat

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.Locale

object WeatherLive {
    suspend fun current(location: String): String = withContext(Dispatchers.IO) {
        val place = location.trim().ifBlank { "Jhenidah" }
        val encoded = URLEncoder.encode(place, "UTF-8")
        val geo = getJson("https://geocoding-api.open-meteo.com/v1/search?name=$encoded&count=1&language=en&format=json")
        val results = geo.optJSONArray("results")
            ?: throw IllegalStateException("No location match was found for $place.")
        if (results.length() == 0) throw IllegalStateException("No location match was found for $place.")
        val item = results.getJSONObject(0)
        val latitude = item.getDouble("latitude")
        val longitude = item.getDouble("longitude")
        val name = item.optString("name", place)
        val admin = item.optString("admin1", "")
        val country = item.optString("country", "")
        val displayPlace = listOf(name, admin, country).filter { it.isNotBlank() }.distinct().joinToString(", ")
        val forecast = getJson(
            "https://api.open-meteo.com/v1/forecast?latitude=$latitude&longitude=$longitude" +
                "&current=temperature_2m,relative_humidity_2m,apparent_temperature,precipitation,wind_speed_10m,weather_code" +
                "&timezone=auto"
        )
        val current = forecast.optJSONObject("current")
            ?: throw IllegalStateException("The live weather service returned no current conditions.")
        val units = forecast.optJSONObject("current_units")
        val temperature = current.optDouble("temperature_2m", Double.NaN)
        if (temperature.isNaN()) throw IllegalStateException("The live weather service returned no temperature.")
        val feels = current.optDouble("apparent_temperature", Double.NaN)
        val humidity = current.optInt("relative_humidity_2m", -1)
        val wind = current.optDouble("wind_speed_10m", Double.NaN)
        val rain = current.optDouble("precipitation", Double.NaN)
        val time = current.optString("time", "")
        val timezone = forecast.optString("timezone", "")
        val code = current.optInt("weather_code", -1)
        buildString {
            append("Current weather in ").append(displayPlace).append("\n")
            append("Temperature: ").append(String.format(Locale.US, "%.1f", temperature))
                .append(" ").append(units?.optString("temperature_2m", "°C") ?: "°C").append("\n")
            if (!feels.isNaN()) append("Feels like: ").append(String.format(Locale.US, "%.1f", feels))
                .append(" ").append(units?.optString("apparent_temperature", "°C") ?: "°C").append("\n")
            if (humidity >= 0) append("Relative humidity: ").append(humidity).append("%\n")
            if (!wind.isNaN()) append("Wind speed: ").append(String.format(Locale.US, "%.1f", wind))
                .append(" ").append(units?.optString("wind_speed_10m", "km/h") ?: "km/h").append("\n")
            if (!rain.isNaN()) append("Precipitation: ").append(String.format(Locale.US, "%.1f", rain))
                .append(" ").append(units?.optString("precipitation", "mm") ?: "mm").append("\n")
            append("Conditions: ").append(weatherDescription(code)).append("\n")
            if (time.isNotBlank()) append("Observation time: ").append(time).append(" (").append(timezone).append(")\n")
            append("Source: Open-Meteo")
        }
    }

    private fun getJson(address: String): JSONObject {
        val connection = URL(address).openConnection() as HttpURLConnection
        try {
            connection.requestMethod = "GET"
            connection.connectTimeout = 6000
            connection.readTimeout = 8000
            connection.setRequestProperty("Accept", "application/json")
            connection.setRequestProperty("User-Agent", "PocketGenie/1.0 Android")
            val status = connection.responseCode
            if (status !in 200..299) throw IllegalStateException("Live weather service returned HTTP $status.")
            return connection.inputStream.bufferedReader(Charsets.UTF_8).use { JSONObject(it.readText()) }
        } finally {
            connection.disconnect()
        }
    }

    private fun weatherDescription(code: Int): String = when (code) {
        0 -> "Clear sky"
        1 -> "Mainly clear"
        2 -> "Partly cloudy"
        3 -> "Overcast"
        45, 48 -> "Fog"
        51, 53, 55 -> "Drizzle"
        56, 57 -> "Freezing drizzle"
        61, 63, 65 -> "Rain"
        66, 67 -> "Freezing rain"
        71, 73, 75, 77 -> "Snow"
        80, 81, 82 -> "Rain showers"
        85, 86 -> "Snow showers"
        95 -> "Thunderstorm"
        96, 99 -> "Thunderstorm with hail"
        else -> "Not reported"
    }
}
