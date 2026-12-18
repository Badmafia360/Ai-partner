package com.jarvis.assistant.di;

import android.content.Context;

import com.jarvis.assistant.ai.ChatEngine;
import com.jarvis.assistant.ai.ClaudeApiClient;
import com.jarvis.assistant.ai.PromptBuilder;
import com.jarvis.assistant.ai.ToolRegistry;
import com.jarvis.assistant.ai.tools.CallContactTool;
import com.jarvis.assistant.ai.tools.CreateNoteTool;
import com.jarvis.assistant.ai.tools.OpenAppTool;
import com.jarvis.assistant.ai.tools.SaveMemoryTool;
import com.jarvis.assistant.ai.tools.SendSmsTool;
import com.jarvis.assistant.ai.tools.SetReminderTool;
import com.jarvis.assistant.data.db.AppDatabase;
import com.jarvis.assistant.data.repo.ChatRepository;
import com.jarvis.assistant.data.repo.DataWiper;
import com.jarvis.assistant.data.repo.MemoryRepository;
import com.jarvis.assistant.data.repo.NoteRepository;
import com.jarvis.assistant.data.repo.NotificationLogRepository;
import com.jarvis.assistant.data.repo.ProfileRepository;
import com.jarvis.assistant.data.repo.ReminderRepository;
import com.jarvis.assistant.localmodel.LocalLlm;
import com.jarvis.assistant.localmodel.LocalModelManager;
import com.jarvis.assistant.settings.SettingsStore;
import com.jarvis.assistant.voice.TtsManager;
import com.jarvis.assistant.weather.WeatherClient;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Minimal manual dependency injection ("service locator").
 *
 * <p>Hilt/Dagger are deliberately <b>not</b> used: they require KSP or KAPT,
 * and KAPT requires the Kotlin Gradle plugin. This project is pure Java, so
 * we wire everything by hand here. The graph is tiny and has no scopes beyond
 * "one per process", which keeps it easy to reason about.
 */
public final class ServiceLocator {

    private static volatile ServiceLocator instance;

    private final Context appContext;
    private final SettingsStore settings;
    private final ExecutorService ioExecutor;
    private final ExecutorService dbExecutor;
    private final ExecutorService llmExecutor;
    private final ClaudeApiClient claudeClient;
    private final PromptBuilder promptBuilder;
    private final ToolRegistry toolRegistry;
    private final TtsManager ttsManager;
    private final AppDatabase database;
    private final ProfileRepository profileRepository;
    private final ChatRepository chatRepository;
    private final MemoryRepository memoryRepository;
    private final ReminderRepository reminderRepository;
    private final NoteRepository noteRepository;
    private final WeatherClient weatherClient;
    private final NotificationLogRepository notificationLogRepository;
    private final DataWiper dataWiper;
    private final LocalModelManager localModelManager;
    private final LocalLlm localLlm;

    private ServiceLocator(Context appContext) {
        this.appContext = appContext;

        this.settings = SettingsStore.getInstance(appContext);

        // Network / AI work (small, occasional) and database work (frequent,
        // short) get their own pools so a slow API call can't starve Room.
        this.ioExecutor = Executors.newFixedThreadPool(3);
        this.dbExecutor = Executors.newFixedThreadPool(2);
        // The on-device model gets a thread of its own: the native engine is
        // not re-entrant, and loading ~547 MB of weights must never queue
        // behind a database read or a weather lookup.
        this.llmExecutor = Executors.newSingleThreadExecutor();

        this.database = AppDatabase.getInstance(appContext);
        this.profileRepository = new ProfileRepository(database, dbExecutor);
        this.chatRepository = new ChatRepository(database, dbExecutor);
        this.memoryRepository = new MemoryRepository(database, dbExecutor);
        this.reminderRepository = new ReminderRepository(database, dbExecutor, appContext);
        this.noteRepository = new NoteRepository(database, dbExecutor);
        this.notificationLogRepository = new NotificationLogRepository(database, dbExecutor);
        this.dataWiper = new DataWiper(database, settings, dbExecutor, appContext);

        this.claudeClient = new ClaudeApiClient(settings);
        this.promptBuilder = new PromptBuilder(settings, profileRepository, memoryRepository);
        this.toolRegistry = new ToolRegistry();
        this.ttsManager = new TtsManager(appContext, settings, profileRepository);
        this.weatherClient = new WeatherClient(ioExecutor);

        // On-device model: downloader + inference engine. Both are lazy —
        // nothing is loaded until the user actually switches to local mode
        // and sends a message.
        this.localModelManager = new LocalModelManager(appContext, ioExecutor);
        this.localLlm = new LocalLlm(appContext, settings, localModelManager, llmExecutor);

        // Tools the model may call (all executed on this device).
        this.toolRegistry.register(new SetReminderTool(reminderRepository));
        this.toolRegistry.register(new SaveMemoryTool(memoryRepository));
        this.toolRegistry.register(new CreateNoteTool(noteRepository));
        this.toolRegistry.register(new OpenAppTool());
        this.toolRegistry.register(new CallContactTool());
        this.toolRegistry.register(new SendSmsTool());
    }

    public static ServiceLocator init(Context context) {
        if (instance == null) {
            synchronized (ServiceLocator.class) {
                if (instance == null) {
                    instance = new ServiceLocator(context.getApplicationContext());
                }
            }
        }
        return instance;
    }

    public static ServiceLocator get() {
        if (instance == null) {
            throw new IllegalStateException("ServiceLocator.init() must run first");
        }
        return instance;
    }

    public static Context applicationContext() {
        return get().appContext;
    }

    public SettingsStore settings() {
        return settings;
    }

    public ExecutorService io() {
        return ioExecutor;
    }

    public ExecutorService db() {
        return dbExecutor;
    }

    public ClaudeApiClient claude() {
        return claudeClient;
    }

    public PromptBuilder prompts() {
        return promptBuilder;
    }

    public ToolRegistry tools() {
        return toolRegistry;
    }

    public TtsManager tts() {
        return ttsManager;
    }

    public AppDatabase database() {
        return database;
    }

    public ProfileRepository profile() {
        return profileRepository;
    }

    public ChatRepository chats() {
        return chatRepository;
    }

    public MemoryRepository memories() {
        return memoryRepository;
    }

    public ReminderRepository reminders() {
        return reminderRepository;
    }

    public NoteRepository notes() {
        return noteRepository;
    }

    public NotificationLogRepository notificationLog() {
        return notificationLogRepository;
    }

    public WeatherClient weather() {
        return weatherClient;
    }

    public DataWiper dataWiper() {
        return dataWiper;
    }

    /** Downloads / deletes the on-device model file. */
    public LocalModelManager localModels() {
        return localModelManager;
    }

    /** The shared on-device inference engine (loaded on first use). */
    public LocalLlm localLlm() {
        return localLlm;
    }

    /** Builds a fresh engine bound to the shared graph (one per ViewModel). */
    public ChatEngine newChatEngine() {
        return new ChatEngine(claudeClient, settings, promptBuilder, toolRegistry, localLlm);
    }
}
