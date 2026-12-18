package com.jarvis.assistant.ui.briefing;

import android.Manifest;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.CalendarContract;
import android.view.View;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;

import com.jarvis.assistant.R;
import com.jarvis.assistant.data.entity.NoteEntity;
import com.jarvis.assistant.data.entity.ReminderEntity;
import com.jarvis.assistant.databinding.ActivityBriefingBinding;
import com.jarvis.assistant.di.ServiceLocator;
import com.jarvis.assistant.util.TimeParser;
import com.jarvis.assistant.weather.WeatherClient;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * The daily briefing: greeting + weather (Open-Meteo, by city) + upcoming
 * reminders + open to-dos + today's calendar events.
 *
 * <p>Everything is fetched locally — the only network call is the keyless
 * weather lookup. The summary can be read aloud with the on-device TTS.
 */
public class BriefingActivity extends AppCompatActivity {

    private ActivityBriefingBinding binding;
    private WeatherClient weather;

    private final List<String> reminderLines = new ArrayList<>();
    private final List<String> todoLines = new ArrayList<>();
    private final List<String> calendarLines = new ArrayList<>();

    private WeatherClient.WeatherData lastWeather;

    private final ActivityResultLauncher<String> calendarPermission =
            registerForActivityResult(new ActivityResultContracts.RequestPermission(),
                    granted -> {
                        if (granted) {
                            loadCalendar();
                        } else {
                            binding.btnAllowCalendar.setVisibility(View.VISIBLE);
                        }
                    });

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        binding = ActivityBriefingBinding.inflate(getLayoutInflater());
        setContentView(binding.getRoot());

        binding.toolbar.setNavigationOnClickListener(v -> finish());
        binding.txtGreeting.setText(greeting());

        weather = new WeatherClient(ServiceLocator.get().io());

        binding.btnRefreshWeather.setOnClickListener(v -> loadWeather());
        binding.btnSpeak.setOnClickListener(v -> speak());
        binding.btnAllowCalendar.setOnClickListener(v ->
                calendarPermission.launch(Manifest.permission.READ_CALENDAR));

        binding.txtWeatherMain.setText(R.string.briefing_weather_loading);

        loadWeather();
        loadReminders();
        loadTodos();
        loadCalendar();
    }

    // -------------------------------------------------------------- weather

    private void loadWeather() {
        binding.txtWeatherMain.setText(R.string.briefing_weather_loading);
        binding.txtWeatherDetail.setText("");
        weather.fetch(ServiceLocator.get().settings().getCity(),
                new WeatherClient.Listener() {
                    @Override
                    public void onWeather(WeatherClient.WeatherData data) {
                        lastWeather = data;
                        binding.txtWeatherIcon.setText(data.icon);
                        binding.txtWeatherMain.setText(Math.round(data.temperatureC)
                                + "°C · " + data.description);
                        StringBuilder detail = new StringBuilder(data.city);
                        if (data.maxC > -100) {
                            detail.append(" · high ").append(Math.round(data.maxC))
                                    .append("°, low ").append(Math.round(data.minC))
                                    .append('°');
                        }
                        if (data.precipitationChance > 0) {
                            detail.append(" · rain ").append(data.precipitationChance)
                                    .append('%');
                        }
                        binding.txtWeatherDetail.setText(detail.toString());
                    }

                    @Override
                    public void onError(String message) {
                        binding.txtWeatherIcon.setText("—");
                        binding.txtWeatherMain.setText(message);
                        binding.txtWeatherDetail.setText("");
                    }
                });
    }

    // ----------------------------------------------------------- reminders

    private void loadReminders() {
        ServiceLocator.get().reminders().upcoming(6, list -> {
            reminderLines.clear();
            if (list != null) {
                for (ReminderEntity r : list) {
                    reminderLines.add("• " + TimeParser.describe(r.triggerAt)
                            + " — " + r.title);
                }
            }
            binding.txtReminders.setText(reminderLines.isEmpty()
                    ? getString(R.string.briefing_no_reminders)
                    : join(reminderLines));
        });
    }

    // --------------------------------------------------------------- todos

    private void loadTodos() {
        // Room is main-thread-averse; the query goes through the shared
        // DB executor and the result is posted back.
        ServiceLocator.get().db().execute(() -> {
            final List<NoteEntity> open = ServiceLocator.get().notes().openTodosNow();
            runOnUiThread(() -> {
                todoLines.clear();
                if (open != null) {
                    for (NoteEntity note : open) {
                        todoLines.add("☐ " + note.title);
                    }
                }
                binding.txtTodos.setText(todoLines.isEmpty()
                        ? getString(R.string.briefing_no_todos)
                        : join(todoLines));
            });
        });
    }

    // ------------------------------------------------------------- calendar

    private void loadCalendar() {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.READ_CALENDAR)
                != PackageManager.PERMISSION_GRANTED) {
            binding.txtCalendar.setText(R.string.briefing_calendar_allow);
            binding.btnAllowCalendar.setVisibility(View.VISIBLE);
            return;
        }
        binding.btnAllowCalendar.setVisibility(View.GONE);

        ServiceLocator.get().db().execute(() -> {
            final List<String> lines = queryTodayEvents();
            runOnUiThread(() -> {
                calendarLines.clear();
                calendarLines.addAll(lines);
                binding.txtCalendar.setText(calendarLines.isEmpty()
                        ? getString(R.string.briefing_calendar_empty)
                        : join(calendarLines));
            });
        });
    }

    /** Today's events between 00:00 and 23:59 in the device timezone. */
    private List<String> queryTodayEvents() {
        List<String> lines = new ArrayList<>();
        Cursor cursor = null;
        try {
            Calendar start = Calendar.getInstance();
            start.set(Calendar.HOUR_OF_DAY, 0);
            start.set(Calendar.MINUTE, 0);
            start.set(Calendar.SECOND, 0);
            start.set(Calendar.MILLISECOND, 0);
            Calendar end = (Calendar) start.clone();
            end.add(Calendar.DAY_OF_YEAR, 1);

            String[] projection = {
                    CalendarContract.Instances.BEGIN,
                    CalendarContract.Instances.TITLE,
                    CalendarContract.Instances.EVENT_LOCATION
            };

            Uri uri = CalendarContract.Instances.CONTENT_URI.buildUpon()
                    .appendPath(String.valueOf(start.getTimeInMillis()))
                    .appendPath(String.valueOf(end.getTimeInMillis()))
                    .build();

            cursor = getContentResolver().query(uri, projection, null, null,
                    CalendarContract.Instances.BEGIN + " ASC");

            if (cursor == null) {
                return lines;
            }
            int beginIndex = cursor.getColumnIndex(CalendarContract.Instances.BEGIN);
            int titleIndex = cursor.getColumnIndex(CalendarContract.Instances.TITLE);
            int locationIndex =
                    cursor.getColumnIndex(CalendarContract.Instances.EVENT_LOCATION);

            SimpleDateFormat time = new SimpleDateFormat("h:mm a", Locale.US);
            while (cursor.moveToNext() && lines.size() < 8) {
                String title = titleIndex >= 0 ? cursor.getString(titleIndex) : null;
                if (title == null || title.trim().isEmpty()) {
                    continue;
                }
                long begin = beginIndex >= 0 ? cursor.getLong(beginIndex) : 0L;
                String line = "• " + time.format(new Date(begin)) + " — " + title;
                if (locationIndex >= 0) {
                    String location = cursor.getString(locationIndex);
                    if (location != null && !location.trim().isEmpty()) {
                        line += " (" + location.trim() + ")";
                    }
                }
                lines.add(line);
            }
        } catch (RuntimeException ignored) {
            // Calendar access revoked mid-query — show the empty state.
        } finally {
            if (cursor != null) {
                cursor.close();
            }
        }
        return lines;
    }

    // --------------------------------------------------------------- speak

    private void speak() {
        StringBuilder sb = new StringBuilder();
        sb.append(getString(R.string.briefing_spoken_header,
                ServiceLocator.get().profile().getUserName()));
        if (lastWeather != null) {
            sb.append(' ').append(lastWeather.spoken());
        }
        if (!reminderLines.isEmpty()) {
            sb.append(" You have ").append(reminderLines.size())
              .append(reminderLines.size() == 1 ? " reminder" : " reminders").append(": ");
            for (int i = 0; i < reminderLines.size(); i++) {
                sb.append(stripBullet(reminderLines.get(i)));
                if (i < reminderLines.size() - 1) {
                    sb.append("; ");
                }
            }
            sb.append('.');
        }
        if (!todoLines.isEmpty()) {
            sb.append(" You still have ").append(todoLines.size())
              .append(" open to-do").append(todoLines.size() == 1 ? "" : "s")
              .append('.');
        }
        if (!calendarLines.isEmpty()) {
            sb.append(" Today: ").append(join(calendarLines))
              .append('.');
        }
        ServiceLocator.get().tts().speak(sb.toString());
    }

    // ------------------------------------------------------------- helpers

    private String greeting() {
        String name = ServiceLocator.get().profile().getUserName();
        if (name.isEmpty()) {
            name = getString(R.string.app_name);
        }
        int hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY);
        if (hour < 12) {
            return getString(R.string.briefing_greeting_morning, name);
        }
        if (hour >= 18) {
            return getString(R.string.briefing_greeting_evening, name);
        }
        return getString(R.string.briefing_greeting_day, name);
    }

    private static String join(List<String> lines) {
        StringBuilder sb = new StringBuilder();
        for (String line : lines) {
            if (sb.length() > 0) {
                sb.append('\n');
            }
            sb.append(line);
        }
        return sb.toString();
    }

    private static String stripBullet(String line) {
        return line.replaceFirst("^\\s*[•☐]\\s*", "");
    }

    @Override
    public void onRequestPermissionsResult(int requestCode,
                                           @NonNull String[] permissions,
                                           @NonNull int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
    }
}
