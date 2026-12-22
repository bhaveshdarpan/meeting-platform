package com.github.meeting_platform.infrastructure.controllers;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.hamcrest.Matchers.containsString;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Duration;
import java.util.List;
import java.util.UUID;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.dao.TransientDataAccessResourceException;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import com.github.meeting_platform.domain.model.Transcript;
import com.github.meeting_platform.domain.service.MeetingService;

@SpringBootTest
@AutoConfigureMockMvc
class WebhookReliabilityTest {

    @Autowired
    MockMvc mockMvc;

    @MockitoSpyBean
    MeetingService meetingService;

    final UUID meetingId = UUID.randomUUID();
    final UUID sessionId = UUID.randomUUID();

    @ParameterizedTest
    @CsvSource({ "34, PT34S", "00:00:02.100, PT2.1S", "01:02:03, PT1H2M3S" })
    void acceptsBothOffsetFormats(String offset, Duration expected) throws Exception {
        send(started(sessionId)).andExpect(status().isAccepted());
        send(transcript(sessionId, 1, offset)).andExpect(status().isAccepted());

        await().ignoreExceptions().untilAsserted(() -> assertThat(saved(sessionId))
                .extracting(Transcript::getStartOffset).containsExactly(expected));
    }

    @ParameterizedTest
    @ValueSource(strings = { "-5", "abc", "00:99:00", "" })
    void rejectsInvalidOffsets(String offset) throws Exception {
        send(transcript(sessionId, 1, offset))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value(containsString("data.startOffset")));
    }

    @ParameterizedTest
    @ValueSource(strings = { "transcriptId", "sequenceNumber", "speaker", "content", "startOffset", "language" })
    void rejectsTranscriptWithMissingField(String field) throws Exception {
        send(transcript(sessionId, 1, "1").replace("\"" + field + "\"", "\"ignored\""))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value(containsString("data." + field)));
    }

    @ParameterizedTest
    @ValueSource(strings = { "{bad", "", "[]", "{\"event\": {}}" })
    void rejectsMalformedBody(String body) throws Exception {
        send(body).andExpect(status().isBadRequest());
    }

    @Test
    void returnsProperStatusForUnknownPathAndMethod() throws Exception {
        mockMvc.perform(get("/api/unknown")).andExpect(status().isNotFound());
        mockMvc.perform(get("/api/webhooks")).andExpect(status().isMethodNotAllowed());
    }

    @Test
    void keepsTranscriptsSentImmediatelyAfterStart() throws Exception {
        List<UUID> sessionIds = Stream.generate(UUID::randomUUID).limit(30).toList();
        for (UUID id : sessionIds) {
            send(started(id));
            for (int sequence = 3; sequence >= 1; sequence--) {
                send(transcript(id, sequence, "1"));
            }
        }

        await().ignoreExceptions().untilAsserted(() -> assertThat(sessionIds).allSatisfy(id -> assertThat(saved(id))
                .extracting(Transcript::getSequenceNumber).containsExactly(1, 2, 3)));
    }

    @Test
    void retriesTransientDatabaseFailure() throws Exception {
        var failure = new TransientDataAccessResourceException("database unavailable");
        doThrow(failure, failure).doCallRealMethod().when(meetingService).startMeeting(any());

        send(started(sessionId));

        await().ignoreExceptions().untilAsserted(() -> assertThat(saved(sessionId)).isEmpty());
    }

    private List<Transcript> saved(UUID session) {
        return meetingService.getSessionTranscripts(meetingId, session);
    }

    private ResultActions send(String body) throws Exception {
        return mockMvc.perform(post("/api/webhooks").contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private String started(UUID session) {
        return """
                {"event": "meeting.started", "meeting": {"id": "%s", "sessionId": "%s", "title": "Sync",
                 "roomName": "room", "status": "LIVE", "createdAt": "2024-12-13T06:57:09.736Z",
                 "startedAt": "2024-12-13T06:57:09.736Z", "organizedBy": {"id": "%s", "name": "Alice"}}}
                """.formatted(meetingId, session, UUID.randomUUID());
    }

    private String transcript(UUID session, int sequence, String startOffset) {
        return """
                {"event": "meeting.transcript", "meeting": {"id": "%s", "sessionId": "%s"}, "data": {
                 "transcriptId": "%s", "sequenceNumber": %d, "speaker": {"id": "%s", "name": "Alice"},
                 "content": "Hello", "startOffset": "%s", "endOffset": "41", "language": "en"}}
                """.formatted(meetingId, session, UUID.randomUUID(), sequence, UUID.randomUUID(), startOffset);
    }
}
