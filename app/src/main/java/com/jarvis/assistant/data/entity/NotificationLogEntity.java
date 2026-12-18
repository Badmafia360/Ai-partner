package com.jarvis.assistant.data.entity;

import androidx.room.ColumnInfo;
import androidx.room.Entity;
import androidx.room.Ignore;
import androidx.room.Index;
import androidx.room.PrimaryKey;

/**
 * The last few lines of each phone notification, captured (only when the
 * user explicitly opts in) by our {@code NotificationListenerService} so
 * Jarvis can read the phone's notifications back on request.
 *
 * <p>Nothing here ever leaves the device except, optionally, inside a request
 * to the Claude API when the user asks "read my notifications".
 */
@Entity(
        tableName = "notification_log",
        indices = {@Index(value = {"post_time"})}
)
public class NotificationLogEntity {

    @PrimaryKey(autoGenerate = true)
    public long id;

    @ColumnInfo(name = "package_name")
    public String packageName;

    @ColumnInfo(name = "app_name")
    public String appName;

    public String title;

    public String text;

    @ColumnInfo(name = "post_time")
    public long postTime;

    public NotificationLogEntity() {
    }

    @Ignore
    public NotificationLogEntity(String packageName, String appName,
                                 String title, String text, long postTime) {
        this.packageName = packageName == null ? "" : packageName;
        this.appName = appName == null ? "" : appName;
        this.title = title == null ? "" : title;
        this.text = text == null ? "" : text;
        this.postTime = postTime;
    }
}
