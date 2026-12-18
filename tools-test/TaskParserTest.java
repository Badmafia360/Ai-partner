package com.jarvis.assistant.automation;

import com.jarvis.assistant.automation.TaskParser.Parsed;
import com.jarvis.assistant.automation.TaskParser.Payload;
import com.jarvis.assistant.automation.TaskParser.Style;
import com.jarvis.assistant.util.TextMatcher;

/**
 * Standalone assertions for TaskParser (pure Java, no Android).
 * Run: javac + java, exit code != 0 on any failure.
 */
public final class TaskParserTest {

    static int passed = 0;
    static int failed = 0;

    public static void main(String[] args) {
        parseCases();
        payloadCases();
        System.out.println();
        System.out.println("passed=" + passed + " failed=" + failed);
        if (failed > 0) {
            System.exit(1);
        }
    }

    // ------------------------------------------------------------- parse

    static void parseCases() {
        // --- must claim ---
        Parsed p;

        p = claim("open messenger and type Hello World");
        check("messenger app", "messenger", p.app);
        check("messenger style", Style.TYPE, p.style);

        p = claim("open whatsapp and send hi to mom");
        check("wa app", "whatsapp", p.app);
        check("wa style", Style.SEND, p.style);

        p = claim("open youtube and search for cats");
        check("yt app", "youtube", p.app);
        check("yt style", Style.SEARCH, p.style);

        p = claim("type the report on messenger");
        check("suffix app", "messenger", p.app);
        check("suffix style", Style.TYPE, p.style);
        check("suffix flag", true, p.suffixApp);

        p = claim("open whatsapp and tell mom i'm late");
        check("tell style", Style.TELL, p.style);

        p = claim("open messenger and say hi to mom");
        check("say style", Style.TELL, p.style);

        p = claim("please open telegram and type Hello World");
        check("polite app", "telegram", p.app);

        p = claim("open whatsapp and send");
        check("send-decline style", Style.SEND, p.style);
        check("send-decline non-null", p.decline != null, true);

        p = claim("সার্চ করো বিড়াল ইউটিউব এ");
        check("bangla style", Style.SEARCH, p.style);

        // The way people actually phrase it: an offered choice plus a
        // trailing "and send".
        p = claim("open messenger or whatsapp and type Hello World");
        check("or app", "messenger or whatsapp", p.app);
        check("or style", Style.TYPE, p.style);

        p = claim("open messenger and type Hello World and send");
        check("tail style SEND", Style.SEND, p.style);
        check("tail drop", " and send", p.dropTail);

        p = claim("open messenger and type hello");
        check("no tail", null, p.dropTail);

        // --- must decline (null = not our sentence at all) ---
        checkNull("send it to mom", "send it to mom");
        checkNull("open youtube", "open youtube");
        checkNull("tell me a joke", "tell me a joke");
        checkNull("type your password", "type your password");
        checkNull("search the web", "search the web");
        checkNull("run a search", "run a search");
        checkNull(null, null);
        checkNull("hi", "hi");
    }

    static Parsed claim(String raw) {
        Parsed p = TaskParser.parse(TextMatcher.normalize(raw));
        if (p == null) {
            fail("expected claim for [" + raw + "] but got null");
            return new Parsed("?", Style.TYPE, "?", false, null);
        }
        pass("claim [" + raw + "]");
        return p;
    }

    static void checkNull(String label, String raw) {
        Parsed p = TaskParser.parse(raw == null ? null : TextMatcher.normalize(raw));
        if (p == null) {
            pass("null [" + label + "]");
        } else {
            fail("expected null for [" + label + "] but got app=" + p.app
                    + " style=" + p.style);
        }
    }

    // ---------------------------------------------------------- payload

    static void payloadCases() {
        // Case preservation is the whole point of extracting from rawText.
        Payload pl = payload("open messenger and type Hello World",
                "messenger and type Hello World");
        check("type text case", "Hello World", pl.text);
        check("type no name", null, pl.name);

        pl = payload("open whatsapp and send Hi There to Mom",
                "whatsapp and send Hi There to Mom");
        check("send text case", "Hi There", pl.text);
        check("send name case", "Mom", pl.name);

        pl = payload("open whatsapp and tell Mom I'm Late",
                "whatsapp and tell Mom I'm Late");
        check("tell name", "Mom", pl.name);
        check("tell text", "I'm Late", pl.text);

        pl = payload("open messenger and say Hi to Mom",
                "messenger and say Hi to Mom");
        check("say name", "Mom", pl.altName);
        check("say altText", "Hi", pl.altText);

        pl = payload("type the Report on messenger", "the Report on messenger");
        check("suffix text", "the Report", pl.text);

        // "…and send" must be dropped from the text, not typed into it.
        pl = payload("open messenger and type Hello World and send",
                "messenger and type Hello World and send");
        check("tail dropped from text", "Hello World", pl.text);
        check("tail is a send", null, pl.name);
    }

    static Payload payload(String rawForParse, String rawForExtract) {
        Parsed p = TaskParser.parse(TextMatcher.normalize(rawForParse));
        if (p == null) {
            fail("parse null while testing payload [" + rawForParse + "]");
            return new Payload(null, "", null, null);
        }
        return TaskParser.extractPayload(rawForExtract, p);
    }

    // -------------------------------------------------------- assertion

    static void check(String what, Object expected, Object actual) {
        boolean ok = expected == null ? actual == null : expected.equals(actual);
        if (ok) {
            pass(what);
        } else {
            fail(what + ": expected <" + expected + "> got <" + actual + ">");
        }
    }

    static void pass(String what) {
        passed++;
        System.out.println("  ok   " + what);
    }

    static void fail(String what) {
        failed++;
        System.out.println("  FAIL " + what);
    }
}
