package com.github.meeting_platform.infrastructure.dto;

import java.time.Duration;
import java.util.UUID;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import lombok.Data;
import tools.jackson.databind.annotation.JsonDeserialize;

@Data
public class MeetingTranscriptWebhookRequest {
    private String event;
    @NotNull(message = "Meeting information cannot be null")
    @Valid
    private Meeting meeting;
    @NotNull(message = "Transcript data cannot be null")
    @Valid
    private TranscriptData data;

    @Data
    public static class Meeting {
        @NotNull(message = "Meeting ID cannot be null")
        private UUID id;
        @NotNull(message = "Session ID cannot be null")
        private UUID sessionId;
    }

    @Data
    public static class TranscriptData {
        @NotNull(message = "Transcript ID cannot be null")
        private UUID transcriptId;
        @NotNull(message = "Sequence number cannot be null")
        private Integer sequenceNumber;
        @NotNull(message = "Speaker cannot be null")
        @Valid
        private Speaker speaker;
        @NotEmpty(message = "Transcript content cannot be empty")
        private String content;
        @NotNull(message = "Start offset cannot be null")
        @JsonDeserialize(using = OffsetDeserializer.class)
        private Duration startOffset;
        @NotNull(message = "End offset cannot be null")
        @JsonDeserialize(using = OffsetDeserializer.class)
        private Duration endOffset;
        @NotBlank(message = "Language cannot be blank")
        private String language;
    }

    @Data
    public static class Speaker {
        @NotNull(message = "Speaker ID cannot be null")
        private UUID id;
        @NotBlank(message = "Speaker name cannot be blank")
        private String name;
    }
}
