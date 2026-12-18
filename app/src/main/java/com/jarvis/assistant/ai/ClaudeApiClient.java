package com.jarvis.assistant.ai;

import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import com.google.gson.Gson;
import com.jarvis.assistant.BuildConfig;
import com.jarvis.assistant.settings.SettingsStore;

import java.io.IOException;
import java.net.ConnectException;
import java.net.SocketTimeoutException;
import java.net.UnknownHostException;
import java.util.concurrent.TimeUnit;

import okhttp3.Interceptor;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.ResponseBody;
import retrofit2.Call;
import retrofit2.Retrofit;
import retrofit2.converter.gson.GsonConverterFactory;

/**
 * Thin Retrofit/OkHttp wrapper that talks to the Anthropic Messages API
 * <em>directly from the device</em>. There is no server, proxy or backend of
 * ours in the middle: the user's own key goes straight to
 * {@code https://api.anthropic.com/v1/messages} and nowhere else.
 *
 * <p>Required headers on every request:
 * <ul>
 *   <li>{@code x-api-key: <key from EncryptedSharedPreferences>}</li>
 *   <li>{@code anthropic-version: 2023-06-01}</li>
 *   <li>{@code content-type: application/json}</li>
 * </ul>
 *
 * <p>Callbacks are always delivered on the main thread.
 */
public class ClaudeApiClient {

    private static final String TAG = "ClaudeApiClient";
    public static final String BASE_URL = "https://api.anthropic.com/";
    public static final String ANTHROPIC_VERSION = "2023-06-01";

    /** Async result. Never exposes the API key to callers. */
    public interface ResponseCallback {
        void onSuccess(ApiModels.MessageResponse response);

        void onFailure(AiFailure failure);
    }

    /** Exactly the two things this class is allowed to send. */
    public interface AnthropicService {
        @retrofit2.http.Headers({"anthropic-version: 2023-06-01"})
        @retrofit2.http.POST("v1/messages")
        Call<ApiModels.MessageResponse> send(@retrofit2.http.Body ApiModels.MessageRequest body);
    }

    private final AnthropicService service;
    private final SettingsStore settings;
    private final Gson gson;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());

    public ClaudeApiClient(SettingsStore settings) {
        this.settings = settings;
        this.gson = new Gson();

        OkHttpClient client = new OkHttpClient.Builder()
                .connectTimeout(20, TimeUnit.SECONDS)
                .readTimeout(60, TimeUnit.SECONDS)   // spec: 60s read timeout
                .writeTimeout(30, TimeUnit.SECONDS)
                .addInterceptor(new AuthInterceptor())
                .addInterceptor(new DebugStatusInterceptor())
                .build();

        Retrofit retrofit = new Retrofit.Builder()
                .baseUrl(BASE_URL)
                .client(client)
                .addConverterFactory(GsonConverterFactory.create(gson))
                .build();

        this.service = retrofit.create(AnthropicService.class);
    }

    /**
     * Sends a single Messages API request.
     *
     * @param request already-built body (system prompt, messages, tools…)
     */
    public void send(ApiModels.MessageRequest request, final ResponseCallback callback) {
        if (!settings.hasApiKey()) {
            deliverFailure(callback, new AiFailure(AiFailure.Code.NO_API_KEY, "no key stored"));
            return;
        }
        service.send(request).enqueue(new retrofit2.Callback<ApiModels.MessageResponse>() {
            @Override
            public void onResponse(Call<ApiModels.MessageResponse> call,
                                   retrofit2.Response<ApiModels.MessageResponse> response) {
                if (response.isSuccessful() && response.body() != null) {
                    callback.onSuccess(response.body());
                } else {
                    callback.onFailure(failureFor(response.code(), response.errorBody()));
                }
            }

            @Override
            public void onFailure(Call<ApiModels.MessageResponse> call, Throwable t) {
                callback.onFailure(transportFailure(t));
            }
        });
    }

    /**
     * "Test API key" — sends the cheapest possible request
     * (1 token, no tools, no history) and reports back.
     */
    public void testApiKey(ResponseCallback callback) {
        ApiModels.MessageRequest req = new ApiModels.MessageRequest();
        req.model = settings.getModel();
        req.maxTokens = 8;
        req.system = "Reply with exactly the single word: ok";
        req.messages = new java.util.ArrayList<>();
        req.messages.add(new ApiModels.RequestMessage("user", "ping"));
        send(req, callback);
    }

    // --------------------------------------------------------------- helpers

    private AiFailure failureFor(int code, ResponseBody errorBody) {
        String apiMessage = null;
        String apiType = null;
        if (errorBody != null) {
            try {
                String raw = errorBody.string();
                ApiModels.ApiError parsed = gson.fromJson(raw, ApiModels.ApiError.class);
                if (parsed != null && parsed.error != null) {
                    apiMessage = parsed.error.message;
                    apiType = parsed.error.type;
                } else if (raw != null && !raw.isEmpty()) {
                    apiMessage = raw.substring(0, Math.min(raw.length(), 300));
                }
            } catch (Exception e) {
                if (BuildConfig.DEBUG) {
                    Log.w(TAG, "could not parse error body: " + e.getMessage());
                }
            }
        }

        String detail = "HTTP " + code + (apiType != null ? " " + apiType : "")
                + (apiMessage != null ? ": " + apiMessage : "");

        AiFailure.Code mapped;
        if (code == 401 || code == 403) {
            mapped = AiFailure.Code.UNAUTHORIZED;
        } else if (code == 429) {
            mapped = AiFailure.Code.RATE_LIMITED;
        } else if (code == 408) {
            mapped = AiFailure.Code.TIMEOUT;
        } else if (code >= 500) {
            mapped = AiFailure.Code.SERVER_ERROR;
        } else {
            mapped = AiFailure.Code.UNKNOWN;
        }
        return new AiFailure(mapped, detail);
    }

    private AiFailure transportFailure(Throwable t) {
        if (t instanceof UnknownHostException || t instanceof ConnectException) {
            return new AiFailure(AiFailure.Code.NO_INTERNET, t.getClass().getSimpleName());
        }
        if (t instanceof SocketTimeoutException) {
            return new AiFailure(AiFailure.Code.TIMEOUT, "read timed out");
        }
        String name = t.getClass().getSimpleName();
        if ("JsonSyntaxException".equals(name) || "JsonParseException".equals(name)) {
            return new AiFailure(AiFailure.Code.MALFORMED, "unexpected JSON");
        }
        return new AiFailure(AiFailure.Code.UNKNOWN, name);
    }

    private void deliverFailure(final ResponseCallback cb, final AiFailure failure) {
        mainHandler.post(new Runnable() {
            @Override
            public void run() {
                cb.onFailure(failure);
            }
        });
    }

    // ------------------------------------------------------------ interceptors

    /** Attaches the three headers every request must carry. */
    private class AuthInterceptor implements Interceptor {
        @Override
        public okhttp3.Response intercept(Chain chain) throws IOException {
            Request original = chain.request();
            Request.Builder b = original.newBuilder()
                    .header("x-api-key", settings.getApiKey())
                    .header("anthropic-version", ANTHROPIC_VERSION)
                    .header("content-type", "application/json");
            return chain.proceed(b.build());
        }
    }

    /**
     * Logs the HTTP status only, and only in debug builds. Request/response
     * bodies (and the key, which is in a header) are never logged — and this
     * whole interceptor is stripped from release builds by R8/BuildConfig.
     */
    private static class DebugStatusInterceptor implements Interceptor {
        @Override
        public okhttp3.Response intercept(Chain chain) throws IOException {
            long start = System.currentTimeMillis();
            okhttp3.Response response = chain.proceed(chain.request());
            if (BuildConfig.DEBUG) {
                Log.d(TAG, "POST /v1/messages -> " + response.code()
                        + " in " + (System.currentTimeMillis() - start) + "ms");
            }
            return response;
        }
    }
}
