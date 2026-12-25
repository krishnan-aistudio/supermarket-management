package com.supermarket.platform.notification.application;

import java.util.Map;

/** Shows a message on one phone. */
public interface PushSender {

    /** GONE: the app is no longer on that phone. */
    enum Result { SENT, GONE, FAILED }

    /** @param channel the notification channel that the app made for this kind of message */
    Result send(String installationId, String channel, String title, String body, Map<String, String> data);
}
