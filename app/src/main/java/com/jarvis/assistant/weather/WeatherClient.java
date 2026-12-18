package com.jarvis.assistant.weather;

import android.os.Handler;
import android.os.Looper;

import androidx.annotation.Nullable;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.util.concurrent.Executor;

import okhttp3.Call;
import okhttp3.Callback;
import okhttp3.HttpUrl;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;

/**
 * Free, keyless weather via <a href="https://open-meteo.com">Open-Meteo</a>:
 * <ol>
 *   <li>geocode the city name → latitude/longitude</li>
 *   <li>ask the forecast API for the current conditions</li>
 * </ol>
 *
 * <p>No API key, no account, no GPS — the owner types a city once in
 * Settings. Both requests run on the IO pool; results arrive on the main
 * thread.
 */
public final class WeatherClient {

    /** Delivered on the main thread. */
    public interface Listener {
        void onWeather(WeatherData data);

        /** Friendly, already-human text (no internet, city not found, …). */
        void onError(String message);
    }

    /** One current-conditions snapshot. */
    public static final class WeatherData {
        public final String city;
        public final double temperatureC;
        public final double feelsLikeC;
        public final double windKmh;
        public final int weatherCode;
        public final String description;
        public final String icon;
        public final double maxC;
        public final double minC;
        public final int precipitationChance;

        WeatherData(String city, double temperatureC, double feelsLikeC,
                    double windKmh, int weatherCode, String description,
                    String icon, double maxC, double minC, int precipitationChance) {
            this.city = city;
            this.temperatureC = temperatureC;
            this.feelsLikeC = feelsLikeC;
            this.windKmh = windKmh;
            this.weatherCode = weatherCode;
            this.description = description;
            this.icon = icon;
            this.maxC = maxC;
            this.minC = minC;
            this.precipitationChance = precipitationChance;
        }

        /** One speakable sentence, e.g. "28°C, partly cloudy, high 31°." */
        public String spoken() {
            StringBuilder sb = new StringBuilder();
            sb.append("It's ").append(Math.round(temperatureC))
              .append(" degrees in ").append(city).append(", ")
              .append(description).append('.');
            if (maxC > -100) {
                sb.append(" High ").append(Math.round(maxC))
                  .append(", low ").append(Math.round(minC)).append('.');
            }
            return sb.toString();
        }
    }

    private static final int TIMEOUT_SECONDS = 20;

    private final OkHttpClient client;
    private final Executor executor;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());

    public WeatherClient(Executor executor) {
        this.client = new OkHttpClient.Builder()
                .connectTimeout(TIMEOUT_SECONDS, java.util.concurrent.TimeUnit.SECONDS)
                .readTimeout(TIMEOUT_SECONDS, java.util.concurrent.TimeUnit.SECONDS)
                .build();
        // The executor is injected rather than pulled from ServiceLocator:
        // this client is built *inside* ServiceLocator's constructor, where
        // ServiceLocator.get() is not available yet (it used to throw
        // "init() must run first" and crash the app on every launch).
        this.executor = executor;
    }

    /** Fetches current weather for {@code city}; never throws. */
    public void fetch(final String city, final Listener listener) {
        final String query = city == null ? "" : city.trim();
        if (query.isEmpty()) {
            post(listener, null, "Set your city in Settings and I'll check the weather.");
            return;
        }
        executor.execute(new Runnable() {
            @Override
            public void run() {
                try {
                    JsonObject place = geocode(query);
                    if (place == null) {
                        post(listener, null,
                                "I couldn't find a place called \"" + query + "\".");
                        return;
                    }
                    String label = place.has("name") && !place.get("name").isJsonNull()
                            ? place.get("name").getAsString() : query;

                    JsonObject forecast = forecast(
                            place.get("latitude").getAsDouble(),
                            place.get("longitude").getAsDouble());
                    if (forecast == null) {
                        post(listener, null,
                                "The weather service didn't answer — check your internet.");
                        return;
                    }
                    post(listener, parse(label, forecast), null);
                } catch (Exception e) {
                    post(listener, null,
                            "I couldn't fetch the weather right now.");
                }
            }
        });
    }

    // ------------------------------------------------------------- requests

    @Nullable
    private JsonObject geocode(String city) throws IOException {
        HttpUrl url = HttpUrl.parse("https://geocoding-api.open-meteo.com/v1/search")
                .newBuilder()
                .addQueryParameter("name", city)
                .addQueryParameter("count", "1")
                .addQueryParameter("language", "en")
                .addQueryParameter("format", "json")
                .build();
        JsonObject root = get(url);
        if (root == null) {
            return null;
        }
        JsonArray results = root.getAsJsonArray("results");
        if (results == null || results.size() == 0) {
            return null;
        }
        return results.get(0).getAsJsonObject();
    }

    @Nullable
    private JsonObject forecast(double lat, double lon) throws IOException {
        HttpUrl url = HttpUrl.parse("https://api.open-meteo.com/v1/forecast")
                .newBuilder()
                .addQueryParameter("latitude", String.valueOf(lat))
                .addQueryParameter("longitude", String.valueOf(lon))
                .addQueryParameter("current",
                        "temperature_2m,apparent_temperature,weather_code,wind_speed_10m")
                .addQueryParameter("daily",
                        "temperature_2m_max,temperature_2m_min,weather_code,"
                                + "precipitation_probability_max")
                .addQueryParameter("timezone", "auto")
                .addQueryParameter("forecast_days", "1")
                .build();
        return get(url);
    }

    @Nullable
    private JsonObject get(HttpUrl url) throws IOException {
        Request request = new Request.Builder().url(url).build();
        Response response = client.newCall(request).execute();
        try {
            if (!response.isSuccessful() || response.body() == null) {
                return null;
            }
            String body = response.body().string();
            return JsonParser.parseString(body).getAsJsonObject();
        } finally {
            response.close();
        }
    }

    // -------------------------------------------------------------- parsing

    private static WeatherData parse(String city, JsonObject root) {
        JsonObject current = root.getAsJsonObject("current");
        JsonObject daily = root.getAsJsonObject("daily");
        if (current == null) {
            return null;
        }

        double temp = readDouble(current, "temperature_2m", 0);
        double feels = readDouble(current, "apparent_temperature", temp);
        double wind = readDouble(current, "wind_speed_10m", 0);
        int code = (int) readDouble(current, "weather_code", 0);

        double max = -200;
        double min = -200;
        int pop = 0;
        if (daily != null) {
            max = firstOf(daily, "temperature_2m_max", -200);
            min = firstOf(daily, "temperature_2m_min", -200);
            pop = (int) firstOf(daily, "precipitation_probability_max", 0);
        }

        return new WeatherData(city, temp, feels, wind, code,
                describe(code), iconFor(code), max, min, pop);
    }

    private static double firstOf(JsonObject daily, String key, double fallback) {
        JsonElement element = daily.get(key);
        if (element == null || element.isJsonNull() || !element.isJsonArray()) {
            return fallback;
        }
        JsonArray array = element.getAsJsonArray();
        if (array.size() == 0 || array.get(0).isJsonNull()) {
            return fallback;
        }
        return array.get(0).getAsDouble();
    }

    private static double readDouble(JsonObject object, String key, double fallback) {
        JsonElement element = object.get(key);
        if (element == null || element.isJsonNull()) {
            return fallback;
        }
        try {
            return element.getAsDouble();
        } catch (Exception e) {
            return fallback;
        }
    }

    /** WMO weather interpretation codes → plain English. */
    static String describe(int code) {
        if (code == 0) {
            return "clear sky";
        }
        if (code <= 2) {
            return "partly cloudy";
        }
        if (code == 3) {
            return "overcast";
        }
        if (code <= 48) {
            return "foggy";
        }
        if (code <= 57) {
            return "drizzling";
        }
        if (code <= 67) {
            return "rainy";
        }
        if (code <= 77) {
            return "snowy";
        }
        if (code <= 82) {
            return "showers";
        }
        if (code <= 86) {
            return "snow showers";
        }
        return "thunderstorms";
    }

    static String iconFor(int code) {
        if (code == 0) {
            return "☀️";
        }
        if (code <= 2) {
            return "⛅";
        }
        if (code == 3) {
            return "☁️";
        }
        if (code <= 48) {
            return "🌫️";
        }
        if (code <= 67) {
            return "🌧️";
        }
        if (code <= 77) {
            return "🌨️";
        }
        if (code <= 82) {
            return "🌦️";
        }
        return "⛈️";
    }

    private void post(final Listener listener,
                      final WeatherData data,
                      final String error) {
        mainHandler.post(new Runnable() {
            @Override
            public void run() {
                if (listener == null) {
                    return;
                }
                if (error != null) {
                    listener.onError(error);
                } else if (data != null) {
                    listener.onWeather(data);
                }
            }
        });
    }
}
