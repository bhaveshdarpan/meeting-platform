package com.github.meeting_platform.infrastructure.dto;

import java.time.DateTimeException;
import java.time.Duration;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;

import tools.jackson.core.JsonParser;
import tools.jackson.databind.DeserializationContext;
import tools.jackson.databind.ValueDeserializer;

public class OffsetDeserializer extends ValueDeserializer<Duration> {

    private static final DateTimeFormatter CLOCK = DateTimeFormatter.ofPattern("HH:mm:ss[.SSS]");

    @Override
    public Duration deserialize(JsonParser parser, DeserializationContext context) {
        String text = parser.getValueAsString("");
        if (text.matches("\\d{1,9}")) {
            return Duration.ofSeconds(Long.parseLong(text));
        }
        try {
            return Duration.ofNanos(LocalTime.parse(text, CLOCK).toNanoOfDay());
        } catch (DateTimeException e) {
            return (Duration) context.handleWeirdStringValue(Duration.class, text,
                    "expected seconds or HH:MM:SS.mmm");
        }
    }
}
