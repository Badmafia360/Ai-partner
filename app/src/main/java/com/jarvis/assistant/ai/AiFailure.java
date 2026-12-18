package com.jarvis.assistant.ai;

/**
 * A failure from the Claude API, already translated into something a human
 * can be told about — both on screen and (optionally) spoken aloud.
 */
public final class AiFailure {

    public enum Code {
        /** No usable network connection at all. */
        NO_INTERNET,
        /** No API key stored yet. */
        NO_API_KEY,
        /** 401 / 403 — the key is wrong or revoked. */
        UNAUTHORIZED,
        /** 429 — rate limited (after retries were exhausted). */
        RATE_LIMITED,
        /** 500 / 502 / 503 / 529. */
        SERVER_ERROR,
        /** Read/write timeout after 60s. */
        TIMEOUT,
        /** The body was not the JSON we expected. */
        MALFORMED,
        /** The on-device model has not been downloaded yet. */
        LOCAL_MODEL_MISSING,
        /** The on-device model failed to load or generate. */
        LOCAL_MODEL_FAILED,
        /** Anything else (including an unknown transport error). */
        UNKNOWN
    }

    public final Code code;
    /** Developer-facing detail; never contains the API key. */
    public final String detail;

    public AiFailure(Code code, String detail) {
        this.code = code;
        this.detail = detail;
    }

    public static AiFailure of(Code code, String detail) {
        return new AiFailure(code, detail);
    }
}
