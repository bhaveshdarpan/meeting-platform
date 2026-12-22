# Meeting platform webhook service

An event-driven service that receives webhooks from a video meeting platform and turns them into complete, ordered meeting transcripts. It handles duplicate, late and out-of-order deliveries.

**Stack:** Java 17 · Spring Boot 4 · Spring Data JPA · H2 · Gradle · JUnit

## Use case

Video meeting platforms send out events while a meeting is running: it started, someone said something, it ended. Products such as meeting notes, searchable transcripts, summaries and compliance records are built on those events.

Receiving them reliably is harder than it looks. Webhook senders expect a fast reply and resend when they don't get one, and network delays change the order of events. This service answers quickly, does the work in the background, and still produces one correct transcript per session.

## Architecture

```mermaid
flowchart LR
    P[Meeting platform] -->|webhook| C["Webhook controller<br/>validates"]
    C -.->|202 Accepted| P
    C -->|publishes event| L["Event listener<br/>thread pool"]
    L --> H["Event handler<br/>retries with backoff"]
    H --> S["Meeting service<br/>business rules"]
    S --> D[(Database)]
    U[API client] -->|get transcript| M[Meeting controller]
    M --> S
```

1. **The webhook controller** validates the payload and rejects bad requests with a clear error.
2. **The event listener** picks up the event on a background thread, so the sender gets its reply without waiting for the database.
3. **The event handler** retries when the database fails, or when an event arrives before the session it belongs to.
4. **The meeting service** applies the business rules and ignores duplicates.

| Package | Responsibility |
|---|---|
| `infrastructure` | REST controllers, request validation, event listeners, Spring configuration |
| `application` | Event handling and retries |
| `domain` | Entities, events, repositories and business rules |
| `common` | Exceptions and error responses |

### Domain model

A meeting can be held many times. Each occurrence is a session, and each session has its own transcript.

```mermaid
erDiagram
    MEETING ||--o{ SESSION : "is held as"
    SESSION ||--o{ TRANSCRIPT : "collects"
    MEETING {
        uuid id
        string title
        string roomName
        embedded organizer
    }
    SESSION {
        uuid id
        enum status "LIVE or ENDED"
        instant startedAt
        instant endedAt
    }
    TRANSCRIPT {
        uuid id "deduplication key"
        int sequenceNumber "reading order"
        embedded speaker
        string content
        duration startOffset
    }
```

### When events arrive in the wrong order

A transcript can overtake the event that starts its session. Retrying gives the session time to appear.

```mermaid
sequenceDiagram
    participant P as Meeting platform
    participant S as Webhook service
    participant D as Database
    P->>S: meeting.transcript
    S-->>P: 202 Accepted
    S->>D: Find session
    D-->>S: Not found, retry in 200 ms
    P->>S: meeting.started
    S-->>P: 202 Accepted
    S->>D: Create session
    S->>D: Find session (retry)
    D-->>S: Found
    S->>D: Save transcript
```

## Reliability

| Situation | What happens |
|---|---|
| Duplicate transcript | Saved once, using `transcriptId` as the key |
| Transcripts out of order | Returned in `sequenceNumber` order |
| Transcript after the meeting ended | Saved, so late deliveries are kept |
| Event arrives before its session | Retried after 200, 400 and 800 ms |
| Database failure | Retried in the same way |
| Duplicate `meeting.started` | Ignored for a live session, rejected for an ended one |
| Traffic burst | The queue holds 100 events. When it is full, the request thread does the work, which slows the sender down |
| Invalid payload | `400` with the name of the field |

## Design decisions

| Decision | Why | Trade-off |
|---|---|---|
| In-process Spring events | Simple to run, with no broker to operate | Events in memory are lost if the app stops. Kafka or RabbitMQ would fix this |
| Process every event asynchronously | Fast replies to the sender | Data appears shortly after the `202`, not immediately |
| Retry only failures that can recover | Bad data fails at once instead of using up threads | A retrying event holds a thread for up to 1.4 seconds |
| Check for duplicates, backed by a database constraint | Safe when two copies arrive together | One extra query per transcript |
| H2 in-memory database | Runs with no setup | Data is lost on restart. Production would use PostgreSQL or MySQL |

The [design document](DESIGN.md) covers the components, data flow, database schema and scaling in more detail.

## API

| Endpoint | Purpose |
|---|---|
| `POST /api/webhooks` | Receives `meeting.started`, `meeting.transcript` and `meeting.ended` |
| `GET /api/meetings/{meetingId}/sessions/{sessionId}/transcript` | Returns the ordered transcript of a session |
| `GET /api/webhooks/health` | Health check |

Transcript offsets are accepted as `"HH:MM:SS.mmm"` or as whole seconds, such as `"34"`.

## Run it

You need JDK 17. Start the service on port 8080:

```bash
sh gradlew bootRun
```

Then send it a sample meeting from a second terminal:

```bash
bash scripts/simulate_meeting.sh
```

On Windows, use `gradlew.bat bootRun`, and run the script from Git Bash. Settings are in `src/main/resources/application.properties`.

## Limits and next steps

- An event that still fails after the last retry is logged and dropped. A dead letter queue would keep it for replay.
- A second transcript with an already used `sequenceNumber` is logged and dropped.
- Webhook signatures are not verified yet.
