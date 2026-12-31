# Cornhole Tournament App: Go-Forward Architecture

**Status:** Recommended implementation baseline  
**Updated:** December 30, 2026  
**Repository:** `TDurk8/cornholebuddy`  
**Java package:** `com.digglerenterprises.cornholebuddy`

## 1. Goal

Build a cornhole tournament system that:

- Registers players and teams and manages tournaments, brackets, matches, and court assignments.
- Runs a live court scoreboard with no internet dependency.
- Accepts turn and undo actions from physical ESP32 button boxes.
- Reconnects TV displays reliably and resumes with the latest court state.
- Can later sync field event and match data to AWS without changing the local-first operating model.

## 2. Architecture Decision

Use a small, deployable Java application as the single system core:

- **Runtime:** Java 25 and Spring Boot, packaged as one executable JAR.
- **Local database:** SQLite for one-site or offline operation.
- **Live TV updates:** Server-Sent Events (SSE) with `SseEmitter`.
- **Frontend:** Static HTML, Tailwind CSS, and vanilla JavaScript served by Spring Boot.
- **Edge hardware:** ESP32 button boxes with Wi-Fi for HTTP events.
- **Offline network:** Travel router plus a laptop running the scoring application. A Raspberry Pi can run the same JAR later as an alternative host.
- **Cloud option:** AWS IoT Core, Java service, PostgreSQL, DynamoDB, and real-time push when internet is available.

Kafka, DynamoDB, GraphQL, and React build tooling are not required for the initial implementation. Use them only if AWS scale or streaming/replay requirements justify the additional cost and operational complexity.

## 3. Deployment Modes

### 3.1 Offline Local Mode

```mermaid
flowchart LR
    subgraph Courts["Cornhole Courts"]
        B1["ESP32 Board 1<br/>Team A / Team B / Undo"]
        B2["ESP32 Board 2<br/>Team A / Team B / Undo"]
        TV1["Court 1 Monitor<br/>tv.html"]
        TV2["Court 2 Monitor<br/>tv.html"]
    end

    subgraph LAN["Local Event LAN"]
        ROUTER["Travel Router<br/>CornholeLAN"]
    end

    subgraph Host["Scoring Host (Laptop; optional Raspberry Pi)"]
        API["Spring Boot JAR<br/>Port 8080"]
        DB[("SQLite<br/>cornhole.db")]
        STATIC["Static Frontend<br/>HTML / CSS / JS"]
    end

    B1 -->|"HTTP POST /api/turns"| ROUTER
    B2 -->|"HTTP POST /api/turns"| ROUTER
    ROUTER --> API
    API <-->|"Read / write / replay"| DB
    API --> STATIC
    API -->|"SSE court state"| ROUTER
    ROUTER --> TV1
    ROUTER --> TV2
```

The host runs the application, database, static TV pages, and SSE endpoints. The travel router provides a private network and does not require internet access. Connect the host, ESP32 boxes, and displays to the same LAN; the host can join over Wi-Fi or Ethernet. A Raspberry Pi can replace the laptop without changing the application or device event contract. The `desktop` profile stores its SQLite database in `cornhole-dev.db`; the local production `camp` profile uses `cornhole.db`. Set `DB_DEV_FILE` or `DB_FILE` to change either path.

Give the scoring host a reserved DHCP lease or static LAN address and configure the ESP32 boxes with its base URL. Use a stable hostname only if name resolution is reliable on the event network. The court URL remains `/tv.html?court={courtId}` regardless of which host runs the JAR.

### 3.2 AWS Cloud Mode

```mermaid
flowchart LR
    BOARDS["ESP32 Button Boxes<br/>X.509 certificates"] -->|"MQTT over TLS"| IOT["AWS IoT Core"]
    IOT -->|"IoT Rule / event"| JAVA["Spring Boot<br/>ECS Fargate or Lambda"]
    JAVA -->|"Tournaments / brackets"| RDS[("RDS PostgreSQL")]
    JAVA -->|"Live state / turn log"| DDB[("DynamoDB")]
    JAVA -->|"Push updates"| PUSH["IoT WebSockets / AppSync<br/>or API Gateway WebSockets"]
    PUSH --> TV["Court TV Displays"]
```

Cloud mode should preserve the same domain concepts and event contract used locally. AWS is a deployment and synchronization target, not a separate rules implementation.

## 4. Turn Processing

### 4.1 Event Contract

A button press is sent as:

```json
{
  "deviceId": "board-01",
  "eventId": "board-01-000123",
  "seqNo": 123,
  "action": "TEAM_A_TURN",
  "pressedAt": 1735600000
}
```

Supported actions:

- `TEAM_A_TURN`
- `TEAM_B_TURN`
- `UNDO_TURN`

The action schema is intentionally small. The server resolves `deviceId` to `courtId` and `activeGameId`; firmware must not control match or scoring state.

### 4.2 Processing Sequence

```mermaid
sequenceDiagram
    participant ESP as ESP32 Button Box
    participant API as TurnController
    participant SVC as ScoringService
    participant DB as SQLite / DynamoDB
    participant TV as Court TV

    ESP->>API: POST /api/turns
    API->>SVC: handleTurn(request)
    SVC->>DB: Resolve device to court and active game
    SVC->>DB: Check eventId for idempotency
    alt Duplicate eventId
        SVC-->>API: Return current CourtState
    else Undo
        SVC->>DB: Insert undo event
        SVC->>DB: Mark latest scoring turn undone
    else Team turn
        SVC->>DB: Insert append-only turn event
    end
    SVC->>DB: Replay active turn events
    SVC->>TV: Broadcast updated CourtState
    API-->>ESP: 200 OK with CourtState
```

### 4.3 Scoring Rules

Before firmware or UI behavior is finalized, configure the tournament's rules rather than hard-code assumptions:

- Points per turn:
  - Count bags on the board and in the hole, or
  - Count points only after cancellation scoring.
- Current bust rule: a turn that takes a player's score above 21 resets that score to 15; exactly 21 stands.
- Victory requirement: win by two or standard first-to-21 behavior.
- Whether an undo affects only the last turn or the most recent active turn.
- Whether score changes are entered as one team point at a time or one round at a time.

The scoring service applies the bust rule after each awarded turn. The server should store rule configuration with the tournament or game before supporting alternate rule sets, and calculate scores from immutable events. This keeps historical matches auditable and makes rule changes explicit.

### 4.4 State and Consistency

- Use `eventId` for idempotency.
- Use a monotonically increasing `seqNo` per board for ordering and queue diagnostics.
- Debounce button presses in firmware, with a cooldown such as 350 ms.
- Store all accepted turns as append-only events.
- Mark undone turns rather than deleting them.
- Recompute or replay the active turn events to produce `CourtState`.
- Deduplicate repeated HTTP submissions and crash/restart replay.
- Store `deviceId -> courtId -> activeGameId` in configuration or database mappings; do not hard-code court numbers in firmware.

## 5. Data Model

### 5.1 Relational Data

For SQLite and the future PostgreSQL deployment, maintain relational tables for:

- `players`
- `teams`
- `tournament_registrations`
- `tournaments`
- `divisions`
- `games` or `matches`
- `courts`
- `court_assignments`
- `devices`
- `device_assignments`
- `teams`

### 5.2 Local Append-Only Turn Store

```sql
CREATE TABLE turn_events (
    event_id TEXT PRIMARY KEY,
    device_id TEXT NOT NULL,
    court_id TEXT NOT NULL,
    game_id TEXT NOT NULL,
    seq_no INTEGER NOT NULL,
    action TEXT NOT NULL,
    pressed_at TEXT,
    is_undone INTEGER NOT NULL DEFAULT 0,
    received_at TEXT NOT NULL
);

CREATE UNIQUE INDEX idx_turn_event_sequence
ON turn_events (device_id, seq_no);
```

Cloud mode can retain the same event shape. In DynamoDB, use `PK = GAME#<gameId>` and `SK = TURN#<seqNo>`; use `eventId` or a separate idempotency key for deduplication.

## 6. APIs

### 6.1 Turn and State APIs

| Method | Endpoint | Purpose |
| --- | --- | --- |
| `POST` | `/api/turns` | Submit a button event and return current court state |
| `POST` | `/api/devices/heartbeat` | Report a device as online and return current court state |
| `GET` | `/api/courts/{courtId}/state` | Fetch latest court state on reconnect |
| `GET` | `/api/courts/{courtId}/stream` | Open an SSE court update stream |
| `GET` | `/tv.html?court={courtId}` | Render a court scoreboard |

### 6.2 Court State

The scoreboard should consume a stable response shape:

```json
{
  "courtId": "court-1",
  "gameId": "game-101",
  "teamAName": "Team A",
  "teamBName": "Team B",
  "teamAScore": 7,
  "teamBScore": 9,
  "winner": null,
  "lastAction": "TEAM_A_TURN",
  "updatedAt": "2026-12-30T18:30:00Z",
  "controllingDeviceId": "board-01",
  "deviceConnected": true,
  "deviceLastSeenAt": "2026-12-30T18:30:00Z"
}

```

TV clients should call the state endpoint after an SSE reconnect, keep a reconnecting indicator only when needed, and apply bounded exponential backoff.

The initial local implementation uses one court (`court-1`): each `TEAM_A_TURN` or `TEAM_B_TURN` press awards one point, and `UNDO_TURN` restores the previous score pair. SQLite stores the current score, accepted event IDs and sequence numbers, undo history, and last device contact so scoring state survives application restarts. Desktop development and local production use separate database files.

The ESP32 reports a heartbeat every five seconds. The scoreboard treats the most recently active device as the controller and considers it connected for 15 seconds after its last turn or heartbeat. Production device-to-court assignment should be persisted with device records.

## 7. Repository Layout

Use one monorepo for the Java application and ESP32 firmware. This repository is expected to own the API contract, firmware event schema, database migrations, and deployment configuration together. Keeping them in separate repositories would require extra version synchronization for a system that is designed and released as one product.

```text
cornholebuddy/
  pom.xml
  src/main/java/com/digglerenterprises/cornholebuddy/
    CornholebuddyApplication.java
    TurnController.java
    CourtState.java
    CourtStreamController.java
    ScoringService.java
  src/main/resources/
    application.yml
    application-camp.yml
    application-cloud.yml
    schema.sql
    static/
      tv.html
  firmware/
    esp32_button_box/
      esp32_button_box.ino
  docs/
    architecture.md
  .github/
    workflows/
```

Use only `application.yml` for Spring configuration. Base configuration belongs in `application.yml`, with deployment-specific overrides split into `application-camp.yml` and `application-cloud.yml`. The `camp` profile is host-agnostic: use the same executable JAR and local configuration on a laptop or, later, a Raspberry Pi. Keep host addresses and device URLs out of application code.

- `camp`: SQLite, reserved LAN address, SSE, and local static files.
- `desktop`: laptop development profile group that activates `camp`, uses its SQLite configuration, and binds the web server to all interfaces for ESP32/TV access on the LAN.
- `cloud`: PostgreSQL or AWS-backed data, IoT ingestion, and cloud real-time push.

Activate profiles with the `SPRING_PROFILES_ACTIVE` environment variable or the Spring Boot `--spring.profiles.active=<name>` command-line option. Do not add `application.properties` as a second configuration format or duplicate values across formats.

## 8. ESP32 Button Box

### 8.1 GPIO Wiring

Use active-low switches with internal pull-up resistors:

| Function | ESP32 Pin | Switch Terminal 1 | Switch Terminal 2 |
| --- | --- | --- | --- |
| Team A Turn | GPIO 13 | Normally open | GND |
| Team B Turn | GPIO 14 | Normally open | GND |
| Undo Last Turn | GPIO 27 | Normally open | GND |
| Status LED | GPIO 2 | Anode through 220 Ω | GND |

### 8.2 Firmware Behavior

- Use `INPUT_PULLUP` and 50 ms debounce.
- Use a 350 ms minimum cooldown between accepted actions.
- Maintain an in-memory ring buffer of up to 50 events.
- Persist pending events across reboot where practical.
- Generate a stable `eventId` and monotonically increase `seqNo`.
- Retry failed posts with backoff.
- Reconcile duplicates against server idempotency.
- Show Wi-Fi and submit success/failure on the status LED.
- Prefer local range options such as ESP-NOW or LoRa when Wi-Fi coverage is unreliable across the full field.

## 9. Field Hardware and Operations

- **Scoring host:** Existing laptop for the initial setup; keep it powered, awake, and on the event LAN. A Raspberry Pi 4 or 5 is an optional later host for a smaller dedicated installation.
- **Network:** Travel router or outdoor-rated access point, with a reserved address for the scoring host.
- **Displays:** Portable monitors or TVs joined to the local network.
- **Buttons:** ESP32 boards in weather-resistant enclosures with sealed cable entries and industrial arcade switches.
- **Power:** USB-C power banks for button boxes; reliable power for the laptop, router, and displays.
- **Durability:** Keep electronics off wet ground, use strain relief, and label spare boards and court mappings.
- **Resilience:** Test rebooting the scoring host, router, and boards; retain local events and replay them after outages.
- **Sync:** After connectivity returns, queue completed games and events for AWS synchronization. Sync must be idempotent and must not overwrite newer cloud state.

## 10. 2-Court Starter Budget

Actuals reflect pre-tax item prices from Amazon orders placed December 27, 2026, with sales tax broken out separately. Items not yet in order history remain planning estimates:

| Item | Quantity | Estimated Cost | Actual Cost | Notes |
| --- | --- | --- | --- | --- |
| Existing laptop | 1 | $0 incremental | $0 | |
| Travel router | 1 | $39.99 | — | |
| ESP32 board pack | 1 (3-pack) | $14.99 | [$17.79](https://www.amazon.com/dp/B0CR5Y2JVD?ref_=ppx_printOD_title_dt_b_fed_asin_title_1_1) | AITRIP 3PCS ESP-WROOM-32 |
| Weatherproof enclosures | 2 (1x 2-pack) | $39.90 | [$14.59](https://www.amazon.com/dp/B081LZSX9J?ref_=ppx_printOD_title_dt_b_fed_asin_title_1_0) | Zulkit IP65 Junction Box (Pack of 2) |
| Arcade pushbutton packs | 1 (6-pack) | $16.28 | [$12.99](https://www.amazon.com/dp/B07GBRD4HJ?ref_=ppx_printOD_title_dt_b_fed_asin_title_2_0) | EG STARTS 6X 30mm Arcade Buttons |
| Step drill bit set | 1 (3-pack) | — | [$7.59](https://www.amazon.com/dp/B0FHHMZN16?ref_=ppx_printOD_title_dt_b_fed_asin_title_2_1) | Eilumduo 4–32mm (added) |
| Waterproof cable glands (PG7) | 1 (25-pack) | — | [$6.99](https://www.amazon.com/dp/B0H2TZM5FZ?ref_=ppx_printOD_title_dt_b_fed_asin_title_2_2) | Strain relief / sealed entries (added) |
| PCB sticky spacer standoffs | 1 (100-pack) | — | [$6.99](https://www.amazon.com/dp/B0H35SZNJC?ref_=ppx_printOD_title_dt_b_fed_asin_title_0_0) | Nylon adhesive mounts (added) |
| Jumper wire kit | 1 | $12.95 | — | |
| USB-C power banks | 2 (1x 2-pack) | $29.98 | [$25.99](https://www.amazon.com/dp/B0DRJKKL54?ref_=ppx_hzod_title_dt_b_fed_asin_title_0_0) | VINTELEIN 2-Pack 10000mAh |
| 15.6-inch portable monitors | 2 | $139.98 | — | |
| **Total with displays** | | **$294.07** | **$290.95** *(projected)* | $98.03 actuals + $192.92 remaining estimates (−$3.12) |
| **Total using existing displays** | | **$154.09** | **$150.97** *(projected)* | $98.03 actuals + $52.94 remaining estimates (−$3.12) |

A laptop is assumed to be available. A portable power station is not included; it is optional for the starter setup but useful for longer events or uncertain outdoor power.

## 11. AWS Cost Guardrails

AWS costs vary with event volume, uptime, and region. Treat these as planning ranges, not quotes:

- A lightly used event-driven deployment can often stay near $5-$20 per month, with RDS typically the largest always-on cost.
- A stopped or short-lived RDS instance may reduce database cost between events.
- ECS and one or more always-on Kafka/MSK components can raise monthly cost substantially.
- DynamoDB on-demand, Lambda, IoT Core, S3, and CloudFront are more likely to follow event volume than stay fixed.

Start serverless or short-lived for the pilot. Use ECS Fargate or Kafka only after load testing demonstrates the need. Avoid running Kafka or a 24/7 container for a small tournament as an early-cost optimization.

## 12. Implementation Plan

1. Create the Spring Boot JAR, SQLite schema, and a single-court TV page.
2. Implement `POST /api/turns`, idempotency, undo, replay, and court state retrieval.
3. Add SSE updates and reconnect recovery to the TV page.
4. Seed one test tournament, court, game, device, and two teams.
5. Simulate board presses with `curl` before adding firmware.
6. Build and test the ESP32 box locally with debounce and an offline queue.
7. Run end-to-end laptop, router, monitor, and ESP32 testing; verify the same JAR and `camp` profile on a Raspberry Pi if that deployment is needed later.
8. Add tournament bracket and registration workflows after the turn loop is stable.
9. Add cloud synchronization and AWS deployment as an optional second milestone.

## 13. Quick Local Test

```bash
mvn spring-boot:run
```

Open `http://localhost:8080/tv.html?court=1`, then submit a turn:

```bash
curl -X POST http://localhost:8080/api/turns \
  -H "Content-Type: application/json" \
  -d '{"deviceId":"board-01","eventId":"test-1","seqNo":1,"action":"TEAM_A_TURN","pressedAt":1000}'
```

Repeat with a different `eventId` to verify that duplicate requests do not double-count a turn.
