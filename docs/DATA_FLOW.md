# GShockAPI Data Flow Architecture

This document provides a detailed overview of the data flow through **GShockAPI**, tracing data from host application method calls down to the Bluetooth Low Energy (BLE) watch hardware, and back up to application coroutines and reactive event streams.

---

## Architectural Overview

```mermaid
flowchart TD
    subgraph AppLayer["Host Application"]
        App["App UI / ViewModel"]
    end

    subgraph APILayer["API Facade & Events"]
        API["GShockAPI / IGShockAPI"]
        Info["WatchInfo (Model Capabilities)"]
        Bus["ProgressEvents (Event Bus)"]
    end

    subgraph IOLayer["IO & Protocol Processing"]
        Proto["WatchProtocol (Standard, H5600, Analogue, Mip, Oceanus)"]
        Dispatch["MessageDispatcher"]
        IOModules["IO Layer (SettingsIO, TimeIO, AlarmsIO, etc.)"]
        SafeWrite["SafeSettingWrite / RawSettingIO (Read-Modify-Write)"]
        HealthIO["H5600HealthIO & H5600WorkoutIO (Bulk Sync)"]
        NotifSender["NotificationSender & AppNotificationIO"]
    end

    subgraph BLELayer["BLE & Link Layer"]
        Queue["WatchQueue / WatchLink (Sequential Write Queue)"]
        Manager["IGShockManager / Connection (Nordic BLE Client)"]
        Scanner["GShockScanner"]
    end

    subgraph Hardware["Casio Watch Hardware"]
        Watch["Casio G-Shock / Edifice / Oceanus Watch"]
    end

    %% Outbound Flow
    App -->|1. Call suspend method| API
    API -->|2. Check capabilities| Info
    API -->|3. Route command| IOModules
    IOModules -->|4a. Atomic RMW| SafeWrite
    IOModules -->|4b. Bulk Sync| HealthIO
    IOModules -->|4c. Notifications| NotifSender
    SafeWrite -->|5. Formatted Command| Queue
    HealthIO -->|5. Bulk Writes/Polls| Queue
    NotifSender -->|5. Encrypted Chunks| Queue
    Queue -->|6. GATT Write No-Response| Manager
    Manager -->|7. Outbound BLE Packet| Watch

    %% Inbound Flow
    Watch -->|8. GATT Notification| Manager
    Manager -->|9. Raw Hex String| Dispatch
    Dispatch -->|10. Extract Key via Protocol| Proto
    Proto -->|11a. Resolve Deferred Result| IOModules
    Proto -->|11b. Stream Fragments| HealthIO
    IOModules -->|12. Return Data Model| API
    HealthIO -->|12. Return Decoded Health/Workout Data| API
    API -->|13. Return Result / Emit Event| App
    Dispatch -->|Emit Lifecycle Events| Bus
    Bus -->|Observe Events| App
```

---

## 1. Outbound Data Flow (Application → Watch)

When the host application invokes an API method (e.g., `api.setSettings(settings)`, `api.getStepCount()`, or `api.sendAppNotificationAndWait(notification)`):

1. **Facade & Capability Inspection (`GShockAPI` & `WatchInfo`)**:
   - `GShockAPI` validates method parameters and queries `WatchInfo` to verify model-specific feature flags (e.g., `hasReminders`, `hasWorldCities`, `hasHealthFunctions`).
   - If a feature is unsupported on the connected watch model, `GShockAPI` safely returns default/unavailable values or logs a warning.

2. **IO Layer Processing (`IO` Modules)**:
   - Command encoding is delegated to specific IO handlers (`SettingsIO`, `TimeIO`, `AlarmsIO`, `H5600SettingsIO`, `EventsIO`, etc.).
   - **Atomic Read-Modify-Write (`SafeSettingWrite` & `RawSettingIO`)**:
     For complex configuration registers (e.g., sound mode, watch face settings, light duration), `RawSettingIO.modifySafe` performs an atomic read-modify-write operation: it reads the current packet from the watch, modifies only the target bits/bytes, and writes it back to avoid overwriting adjacent flags.

3. **Queueing & Rate Limiting (`WatchQueue` & `WatchLink`)**:
   - Outbound commands pass through `WatchQueue`, which executes writes sequentially to prevent GATT congestion and dropped packets.
   - `WatchLink.writeChecked` waits for write confirmations before releasing the queue for the next packet.

4. **BLE Transport Layer (`Connection` & `IGShockManager`)**:
   - Outbound bytes are transmitted via Nordic BLE `Client` characteristics (`CASIO_GET_SET`, `CASIO_CONVOY`, `CASIO_NOTIFY`, `CASIO_SP_DATA`, etc.).

---

## 2. Inbound Data Flow (Watch → Application)

When the watch sends data back via GATT notifications:

1. **Raw Characteristic Reception (`Connection`)**:
   - `Connection` receives the raw byte notification from the BLE stack and converts it to a clean hex payload string.

2. **Message Dispatching & Key Extraction (`MessageDispatcher` & `WatchProtocol`)**:
   - `MessageDispatcher` passes the payload to the active `WatchProtocol` implementation (`StandardProtocol`, `H5600Protocol`, `AnalogueProtocol`, `MipProtocol`, or `OceanusProtocol`).
   - The active protocol extracts the payload key (e.g., packet code `0x11` for alarms, `0x22` for scratchpad, `0x13` for basic settings, or `CONVOY` channel keys for DW-H5600 bulk transfers).

3. **Data Handling & Completable Deferred Resolution**:
   - The handler matching the extracted key processes the payload.
   - **Deferred Completers**: Suspended coroutine requests (such as `getAlarms()`) waiting on a `CompletableDeferred` receive the parsed result and resume execution.
   - **Functional Decoders**: Specialized functional decoders (e.g., `H5600HealthDecoder`, `H5600WorkoutDecoder`, `H5600SleepDecoder`, `H5600BodyDecoder`) parse complex binary frames into immutable domain data models (`StepCounterData`, `WorkoutSession`, `H5600SleepData`, `ActivitySeconds`).

4. **Event Emission (`ProgressEvents`)**:
   - Asynchronous status updates (e.g., `DeviceAppeared`, `ConnectionSetupComplete`, `WatchInitializationCompleted`, `ConnectionFailed`, `Disconnect`, `Error`) are posted to the `ProgressEvents` bus for UI/ViewModel subscribers.

---

## 3. Specialized Data Flows

### A. DW-H5600 Health & Workout Bulk Transfer Flow (`H5600HealthIO` / `H5600WorkoutIO`)
1. **Sync Handshake & Polling**: `H5600LifeLogSync` sends setup commands on `0x06`/`DRSP` and polls `CONVOY` until the watch signals ready.
2. **Chunk Reassembly**: Bulk fragments stream in over the `CONVOY` channel in 512-byte blocks with trailing checksums.
3. **Checksum Verification & Retry**: `H5600HealthIO` verifies 16-bit block checksums. If a block fails or times out, the watchdog polling logic automatically retries the attempt (up to 3 tries).
4. **Functional Decoding**: Validated streams are passed to `H5600HealthDecoder` / `H5600WorkoutDecoder` to produce structured health data models.

### B. App Notifications Flow (`NotificationSender` & `AppNotificationIO`)
1. **Encoding & ID Assignment**: `AppNotificationIO` assigns a 4-byte frame ID (`NotificationIds`), formats header bytes and UTF-8 strings (truncated to max length safeguards), and applies XOR obfuscation.
2. **Gating Check**: `NotificationGate` inspects watch control commands (`0x3D`) to pause delivery during active health/workout syncs.
3. **Chunking & Spaced Delivery**: `NotificationSender` chunks the payload according to negotiated MTU (`mtu - 4`) and sends chunks spaced by model-specific intervals (`2,000ms` for DW-H5600, `500ms` for standard models).
4. **Outcome Status**: `sendAppNotificationAndWait()` suspends until every chunk receives write acknowledgement, returning an explicit `Outcome` (`SENT`, `HELD_TOO_LONG`, `WRITE_FAILED`, or `EMPTY`).

---

## 4. Key Architectural Components

| Module | Primary Responsibility |
| :--- | :--- |
| **`GShockAPI`** | Main entry point facade providing suspended functions and event subscription interfaces. |
| **`WatchInfo`** | Central registry mapping Casio module numbers to specific feature flags and protocols. |
| **`WatchProtocol`** | Family of protocol abstractions (`StandardProtocol`, `H5600Protocol`, `AnalogueProtocol`, `OceanusProtocol`, `MipProtocol`) for packet unwrapping and key routing. |
| **`MessageDispatcher`** | Routes raw GATT notifications to registered handlers or deferred coroutines. |
| **`RawSettingIO` / `SafeSettingWrite`** | Thread-safe, non-blocking atomic read-modify-write engine for watch configuration packets. |
| **`WatchQueue` / `WatchLink`** | Sequential GATT write queue ensuring rate-limited, ordered BLE transmission. |
| **`ProgressEvents`** | Reactive coroutine-based event bus emitting lifecycle and status events across the application. |
