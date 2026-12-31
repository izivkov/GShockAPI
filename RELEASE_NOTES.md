# GShockAPI Release Notes - v2.1.0

## 📡 BLE & Connection Reliability
- **Connection Confirmation**: Introduced `TimeAdjustmentIO.confirmConnection()` and `confirmsConnection` capability flag in `WatchInfo`. After setup completes on supported watch protocols (`StandardProtocol`), the library sends a confirmation packet so the watch LCD screen immediately stops flashing "Connecting" and returns to normal display.
- **BLE Scan Optimization**: Optimized scanner settings and filters in `GShockScanner` for lower latency and reduced battery consumption during scanning windows.
- **Connection Timeout Fault Tolerance**: Wrapped connection setup requests in `GShockAPI.waitForConnection()` to handle connection timeouts and GATT failures gracefully, emitting `ProgressEvents.onNext("ConnectionFailed")` instead of throwing uncaught coroutine crashes.

## 🔒 Cache Safety & Read Timeouts
- **Request Bounded Timeout**: Introduced a 10-second timeout (`READ_TIMEOUT_MS = 10_000L`) for individual cached watch reads in `CachedIO`. Prevents unanswered reads from locking key mutexes indefinitely.
- **Disconnect Cleanup**: `CachedIO.cancelPending()` automatically cancels all pending reads of a dropped link upon disconnection, releasing key mutex locks immediately.

## 🔊 Chirp API & App Testing
- **Watch Chirp Function**: Added `chirp(times: Int)` on `IGShockAPI` / `GShockAPI` to trigger 1–3 chirps on the watch using the `0x01` Find Me command.
- **Sample App Test Routine**: Added `runChirpTest()` into the `:app` sample application's test execution sequence.

---

# GShockAPI Release Notes - v2.0.6

## 🏃 DW-H5600 LifeLog & Sync Reliability (PR #18)
- **Detailed LifeLog Announcement Diagnostics**: LifeLog sync attempts log section metadata announced by the watch (section order, lengths, unconfirmed sections, and end status, e.g. `"LifeLog announced: 00/20 50/64; not confirmed: 50; stalled"`).
- **Official Setup Time Sequence**: Aligned setup sequence for watch kinds 0, 1, 9, and 10 with official Casio companion app behavior: writes leap seconds packet `0x25` (`25 18 18 17 20 01 01`), syncs time (`0x1D`, DST, `0x09`), and reads watch condition `0x28` upon time write completion.
- **Improved Reconnection Stability**: Refactored connection attempt management (`ConnectionEnds`, `WaitForConnectionIO`). `WaitForConnectionIO` listens strictly to `ConnectionAttemptEnded` events to avoid ending reconnect waits prematurely on background connection drops.

## 📡 GATT Status Propagation & Refused Write Handling
- **Detailed GATT Error Reporting**: Refused GATT writes and write-result failures pass their exact numeric GATT status code to `WatchQueue` logs (e.g. `"request 13 failed: The watch refused the write (GATT status 3)"`).
- **Safe Setting Read-Back Validation**: `RawSettingIO.writeWords` logs explicit status outcomes (`"confirmed"`, `"write refused (status 3)"`, or `"no write result"`); `SafeSettingWrite` validates setting updates via read-back verification.

## 🧪 Build & Testing Robustness
- **Unit Test Timeout Rules**: Added a 20-minute task timeout and per-test JUnit rules to terminate hanging tests early and prevent CI daemon stalls.

---

# GShockAPI Release Notes - v1.9.0

## 🏃 DW-H5600 LifeLog & Health Integration
- **Full DW-H5600 LifeLog Sync**: Implemented full LifeLog health data sync protocol for the DW-H5600 series (`H5600HealthDecoder`, `H5600HealthIO`, `H5600LifeLogSync`).
- **Rich Health Metrics**: Decodes daily total step count, daily step goal, 24-hour hourly step buckets, energy expenditure (kcal), heart rate summary (min, max, average BPM), recent heart rate samples, and breakdown of daily activity times (walking, running, cycling, active, sitting, and still seconds).
- **LifeLog Activity Field Semantics (Discussion #16)**: Renamed field 6 of `ActivitySeconds` to `stillSeconds` (representing stationary time with little/no movement, matching `0x10` status records in `0x56` LifeLog). Clarified `sittingSeconds` semantics ("Time Spent Sitting" in Casio schemas, evaluates to 0 on current watches). Retained `unnamedSeconds` as a deprecated alias.
- **Self-Healing Sync & Fault Tolerance**: Added automatic retry mechanism (up to 3 attempts) and watchdog polling for missing or delayed watch responses during packet transfer. Real-time transfer status and diagnostics are exposed via `H5600HealthIO.status` and `lastError`.

## 🏋️ DW-H5600 Workout & Activity Session Tracking
- **Workout Transfer Engine**: Implemented `H5600WorkoutIO`, `H5600WorkoutTransfer`, and `H5600WorkoutDecoder` for reading, reassembling, and decoding full workout activity logs.
- **Session Records & Metrics**: Decodes workout summary statistics, headers, session timestamps, distance, lap/mark records, speed, heart rate zones, and calories burned.

## 😴 DW-H5600 Sleep, ANS & Body Metrics
- **Sleep & Nightly Recharge**: Added `H5600SleepDecoder` for decoding sleep duration, sleep stages (light, deep, REM), sleep scores, and autonomic nervous system (ANS) / Nightly Recharge recovery data.
- **SpO₂ & Body Readings**: Introduced `H5600BodyDecoder` supporting blood oxygen saturation ($SpO_2$), breathing exercise sessions, cardio load status, and stair/floor counts.

## 🌊 Tide Stations & Port Settings
- **Global Tide Predictions**: Introduced `TideTransferIO`, `TideStations`, and `TideRecords` to query and configure tide station locations, tide graphs, and ocean port settings across compatible models.

## ⌚ Watch Faces & Display Widget Control
- **Dual Watch Face Mode Selection**: Supports switching between simple weekday view (`Face 1`) and customizable widget view (`Face 2`) via `getH5600WatchFaceNumber()` and `setH5600WatchFaceNumber()`.
- **Display Widget Selection**: Configure active sub-display widget items via `getWatchFaceItem()` and `setWatchFaceItem()`. Supported widgets (`WatchFaceItem` enum):
  - `STEPS`: Daily step count widget.
  - `HEART_RATE`: Real-time heart rate measurement.
  - `HEART_RATE_MIN_MAX`: Daily min/max heart rate ranges.
  - `SLEEP`: Sleep tracking widget.
  - `SUNRISE_SUNSET`: Sunrise and sunset times.
  - `MOON`: Moon phase indicator.
- **Safe Read-Modify-Write**: All watch face changes use checked byte modification (`H5600SettingsIO.modifyChecked`) to ensure adjacent configuration bits remain intact.

## 🔔 App Notification Delivery System
- **Synchronous Outcome Tracking**: Introduced `sendAppNotificationAndWait(notification)` returning explicit `Outcome` status (`SENT`, `HELD_TOO_LONG`, `WRITE_FAILED`, `EMPTY`), allowing applications to confirm whether notification texts reached the watch.
- **Notification ID Assignment**: Added 4-byte frame ID allocation (`NotificationIds.assign(notification)`), allowing watches to identify, update, and manage individual notifications in its internal list.
- **Intelligent Flow Control & Gating**:
  - `NotificationGate`: Listens for watch control commands (`0x3D`) to pause sending during active health/workout syncs or watch-side pauses.
  - `NotificationSender`: Handles chunking based on MTU size (`chunkSize = mtu - 4`), model-dependent chunk spacing (`2,000ms` gap for DW-H5600, `500ms` for standard models), and automatic queueing for up to 10 minutes.
- **Multilingual UTF-8 Truncation**: Automatic UTF-8 byte boundary truncation and combined length safeguards (`MAX_TEXT_BYTES = 193`, `MAX_SHORT_TEXT_BYTES = 40`, `MAX_COMBINED_BYTES = 206`), supporting special characters, Japanese, and Arabic script rendering.
- **Robust Model-Based Availability**: `supportsAppNotifications()` uses model capabilities via `WatchInfo.showsAppNotificationsNow()`, ensuring accurate reporting even during connection drops or before service discovery completes.

## ⚙️ DW-H5600 Settings & Smart Alarms
- **DW-H5600 Configuration IO**: Added dedicated `H5600SettingsIO` and `RawSettingIO` for reading and writing DW-H5600 watch settings.
- **Sound Mode & Smart Alarm Customization**: Supports configuring Sound Mode (`MUTE`, `CUSTOM`, `VIBE_ONLY`), and Smart Alarm schedules (`hour`, `minute`, `enabled`, `snooze`, `windowMin`).

## ⌚ New Watch Support: Oceanus OCW-S7000
- **Oceanus OCW-S7000 Integration**: Added model configuration for Oceanus OCW-S7000 (module 5701), leveraging the `OCW_S400` protocol mapping without scratchpad writes to preserve pairing parameters.

## ⚡ Command Queueing & Thread-Safe Transactions
- **Watch Queue Architecture**: Introduced `WatchQueue`, `CommandSpec`, `ConnectionSetup`, and `ConnectionKeepAlive` for robust BLE command queueing, connection verification (`InitCheck`), and notification subscriptions.
- **Thread-Safe Setting Writes**: Implemented `WatchExchange` and `SafeSettingWrite` providing atomic, non-blocking read-modify-write transactions across all setting IO modules.

## 📖 Architecture Documentation & CI Infrastructure
- **Data Flow Guide**: Added [GShockAPI Data Flow Architecture Guide](docs/DATA_FLOW.md) detailing app coroutine dispatching, `WatchProtocol` key extraction, rate-limited write queues, and BLE GATT notification routing.
- **GitHub Actions CI Workflow**: Added `.github/workflows/ci.yml` for automated `ktlintCheck` and Dokka HTML API documentation generation on push/PR, configured with `.nojekyll` for GitHub Pages.
- **Dokka V2 Configuration**: Updated Gradle build scripts (`api/build.gradle.kts`) to Dokka V2 (`dokkaGenerateHtml`) while preserving handwritten markdown guides and diagrams across documentation builds.

## 🙏 Acknowledgments & Credits
- **Community Contribution**: Special thanks to [ExcuseMi](https://github.com/ExcuseMi/CasioGShockSmartSync) for contributing code, reverse engineering, and research for DW-H5600 health, workout, sleep, and tide data/settings protocols as well as Oceanus OCW-S7000 support.

---

# GShockAPI Release Notes - v1.8.6

## ⌚ New Watch Support: Oceanus OCW-S400 Series
- **Oceanus Integration**: Added dedicated `OceanusProtocol` and model support for the Oceanus OCW-S400 (module 5728). Features verified against official BLE app captures including pairing sequences, time sync, DST management, battery status, temperature, and Phone Finder support.

## ⚙️ Protocol, Concurrency & Feature Flag Enhancements
- **Ordered Writes & Initialization Hooks**: Introduced `Connection.writeInOrder` / `GShock.writeAndWait` for sequential write execution in strict-order protocols. Added `WatchProtocol.onInitialized()` connection hook.
- **Granular Per-Model Feature Flags**: Added `hasScratchpad`, `hasTimer`, `hasLight`, `hasOperationTone`, `hasWatchSettings`, and `hasTimeAdjustmentMinutes` flags in `ModelInfo`. Setting `hasScratchpad = false` prevents overwriting official companion app pairing info on protected models.
- **BLE Settings Preservation**: Preserved lower bits of BLE settings byte 12 (such as automatic sync hour) when toggling time synchronization, along with improved setting caching.
- **Test Stability**: Fixed JUnit 4 vs 5 test dependencies in `ExampleUnitTest`.

---

# GShockAPI Release Notes - v1.8.1

## ⌚ New Watch Support: BSA-B100 Series
- **BSA-B100 Integration**: Added full capability detection and configuration support for the Casio BSA-B100 watch model.

## 🏃 Exercise Profile & Health Expansion
- **Exercise IO & Data Models**: Introduced `ExerciseProfile` model and `ExerciseIO` module to support retrieving and configuring exercise tracking data on compatible watch models.

## ⚙️ Protocol, API & Developer Experience Enhancements
- **Advanced Alarm Handling**: Added `ONE_TIME_MASK` support and refined alarm synchronization logic across `AlarmsIO` and `StandardProtocol`.
- **Exercise Cache Robustness**: Resolved caching and retrieval edge cases for `ExerciseProfile` and `ExerciseIO`.
- **Strict Linting & Commit Automation**: Integrated Ktlint code formatting and validation with Gradle and automated Git pre-commit hooks.
- **Toolchain & Build Updates**: Upgraded Android Gradle Plugin (AGP) to version `9.3.3` for improved build performance and stability.

---

# GShockAPI Release Notes - v1.8.0

## 🚀 Advanced Step Counter (ABL-100 Series)
- **Robust Reassembly Engine**: Implemented a new GATT fragment reassembly layer that respects length announcements from the watch, ensuring reliable data transfer for large lifelog payloads (~400 bytes).
- **Adaptive Record Parsing**: Added intelligent boundary detection for variable-length activity logs. The parser now reconciles bucket sums against the reported daily total to accurately identify interval boundaries.
- **Activity Intensity Analysis**: Detailed parsing of the 5-bucket activity intensity records per interval, providing insights into movement quality.
- **Peek Mode & Smart Caching**: Enhanced `getStepCount(peek=true)` to allow history retrieval without closing the watch transaction. Added an internal cache to serve concurrent app requests during active BLE transactions.
- **Lightweight Summary API**: Introduced `getStepSummary()` for high-speed, minimal-traffic retrieval of the current day's total steps.

## 📊 Rich Health Data Models
- **Distance Reconciliation**: New logic to reconcile total distance with committed and pending distance components.
- **Model Expansion**: The `StepCounterData` model now includes:
    - **ActivityPeriod**: Friendly interval objects containing steps, intensity buckets, and distance.
    - **Hourly Mapping**: `hourlyByHour` aggregation for easy clock-face synchronization.
    - **Distance Metrics**: Current session, 14-day history, and lifetime totals.
    - **Hardware Precision**: Direct BCD (Binary Coded Decimal) total step counters and record-level `LocalDateTime` timestamps.
    - **Diagnostic Warnings**: Integrated reporting for hardware sentinels and reconciliation failures.

## 🔧 API & IO Enhancements
- **Internal Cleanup**: Removed legacy `hasAppInfo` flag from `WatchInfo` and streamlined `StepCounterIO` to use pure functional decoding for the reassembled payload.
- **Connection & Initialization Robustness**:
    - **Timed Initialization**: Added timeout protection (`3,000ms`) and exception handling for startup `getAppInfo()` and `getPressedButton()` calls during watch initialization.
    - **Thread-Safe BLE Manager Lifecycle**: Re-engineered `Connection` manager handling with `@Synchronized` thread-safe initialization, explicit cleanup via `releaseBleManager()`, and lazy re-creation.
    - **Connection & Wait Timeouts**: Implemented `20,000ms` timeout protection in `WaitForConnectionIO` with automatic cleanup and exception propagation on GATT connection timeout.
    - **Scanner Safety**: Added `try-finally` blocks in `GShockScanner` to guarantee scan sessions are reliably stopped even when interrupted.
- **Improved Error Handling**: Enhanced timeout management and diagnostic logging for intermittent BLE connections.

---

# GShockAPI Release Notes - v1.7.1

## 🏗 Major Refactoring: Domain Model Organization
- **Dedicated Model Package**: Relocated core data structures (`Alarm`, `Event`, `Settings`, `StepCounterData`, etc.) from the root package to `org.avmedia.gshockapi.model`. This improves project structure and simplifies imports for library consumers.
- **Enhanced Type Safety**: Refined internal IO signatures to utilize these models, ensuring consistency across all watch communication modules.

## 🚀 Advanced Step Counter Support
- **Full Life-Log Retrieval**: Introduced comprehensive support for the ABL-100 series step counter. The library now retrieves:
    - **Hourly History**: 144 slots of high-resolution step data (covering six 24-hour periods).
    - **Daily History**: 14-day trailing summary.
    - **Real-Time Tracking**: Current-day total steps with hardware-level sentinel handling for "unavailable" data.
- **Coroutines Integration**: The `getStepCount()` API is now fully asynchronous, providing a clean, non-blocking interface for health-data analysis.

## 🔧 Model-Specific Optimizations
- **GW-BX5600 Battery Scaling**: Corrected the battery percentage limits (14-24 range) to ensure accurate power reporting for this specific hardware module.
- **Protocol Fidelity**: Refined status message handling to avoid invalid initial states on standard digital modules.

## 📚 Developer Experience
- **KDoc Overhaul**: Performed a full documentation pass on `IGShockAPI` and `GShockAPI`, adding detailed descriptions for all public methods and lifecycle events.
- **Improved Scoping**: Streamlined the API facade to expose only relevant communication methods, reducing the noise in IDE autocompletion.

---

# GShockAPI Release Notes - v1.6.5

## 🎯 Authoritative Model Mapping
- **Hardware Module Database**: Overhauled `WatchInfo` to identify watches by their internal Casio module number (e.g., 3459, 3461, 5672). This transition from heuristic string matching to an exhaustive exact-match lookup ensures 100% accurate capability detection for over 100 specific G-Shock, Edifice, and Oceanus models.
- **Protocol Precision**: Corrected model-specific feature flags, including expanded World City support (up to 6 slots) for the GW-BX5600 and refined protocol assignments for the MTG series.

## 📡 Enhanced BLE Management
- **Managed Scan Lifecycle**: Re-engineered `GShockScanner` with a self-healing, repeating scan loop. The scanner now intelligently manages Bluetooth power state, automatically pausing when the radio is disabled and resuming with optimized low-latency settings when connectivity is restored.
- **Universal Notification Subscription**: Upgraded the internal BLE manager to perform comprehensive characteristic discovery. It now automatically identifies and subscribes to every notifiable characteristic on the watch, providing "universal" compatibility with new hardware modules without requiring software updates.
- **Background Reliability**: Refined the `PendingIntent` fallback mechanism to provide more consistent discovery events when the host application is minimized.

## 🔧 Diagnostics & Stability
- **Full-Spectrum Logging**: Added detailed hex logging for all outbound BLE writes and discovered characteristic properties, enabling rapid diagnosis of hardware-level communication issues.
- **Synchronized State Handling**: Further refined internal state management to ensure thread-safety during rapid, multi-step protocol executions.

---

# GShockAPI Release Notes - v1.6.4

## 🎯 Precise Model Identification
- **Authoritative Module Mapping**: Significantly overhauled `WatchInfo` to use a hardware-module-based mapping system. By identifying watches by their internal Casio module (e.g., 3459, 3461, 5672), the library now provides 100% accurate capability detection for over 100 specific G-Shock, Edifice, and Oceanus models.
- **Exact-Match Logic**: Eliminated error-prone partial string matching in favor of an exhaustive lookup table, ensuring that feature flags (like autolight, world cities, and specialized protocols) are always correctly assigned.

## 📡 Robust BLE Scanning
- **Self-Healing Scan Loop**: Re-engineered `GShockScanner` with a managed, repeating scan window. The scanner now automatically handles Bluetooth power toggles, pausing when radio is unavailable and resuming with low-latency settings when connectivity returns.
- **Enhanced Background Discovery**: Refined the `PendingIntent` fallback mechanism to provide more reliable "Device Appeared" notifications when the application is minimized or in the background.

---

# GShockAPI Release Notes - v1.6.3

## 🌍 Advanced MIP Time-Setting Protocol
- **Reverse-Engineered World-City Data**: Significantly overhauled the `GwBx5600TimeIO` module to support the complex multi-step time-setting protocol used by MIP modules (e.g., DW-H5600, GMW-B5000 series variants).
- **Geographic Data Integration**: Implemented `WorldCityCoordinates` to provide the hardware-required latitude and longitude for Home City registration. 
- **Protocol Fidelity**: Refined the construction of 94-byte "Step 2" packets, including accurate sub-record headers and trailing DST booleans confirmed against official Casio communication captures.

## 🛠 Diagnostics & Reliability
- **Hex Write Logging**: Enhanced the BLE `Connection` layer to log the raw hex content of every outbound packet, dramatically improving the ability to diagnose hardware communication issues.
- **Hardened State Machine**: Refined `GwBx5600TimeIO` to use exact expected byte counts for protocol reassembly, ensuring reliable execution even in noisy Bluetooth environments.

---

# GShockAPI Release Notes - v1.6.2

## ✨ Enhanced Event Sanitization
- **Intelligent Title Cleaning**: Implemented a robust sanitization engine for event/reminder titles.
    - **Emoji Removal**: Automatically strips emojis and other special symbols that the watch hardware cannot render.
    - **Accent Normalization**: Converts accented characters (e.g., "é", "ö") to their base ASCII equivalents to maintain legibility.
    - **Unsupported Character Filtering**: Replaces unsupported special symbols with a placeholder (`*`) to prevent display corruption on the watch.

---

# GShockAPI Release Notes - v1.6.1

## 🚀 Precise Time Synchronization
- **System Time Offset**: Added an optional `offsetFormSystemTime` parameter to `setTime()`. This allows applications to provide a fine-tuned offset (in milliseconds) to account for network latency or processing delays, ensuring millisecond-accurate watch synchronization.
- **High-Precision MIP Setting**: Enhanced the time-setting protocol for MIP modules (`GwBx5600TimeIO`) to include sub-second precision data, utilizing the hardware's fractional second register.

## 🛠 Model Support & Fixes
- **GW-BX5600 Enhancements**: Expanded World City support for the GW-BX5600, increasing the available slots from 2 to 6 to match the hardware's full capacity.
- **Durations**: Migrated internal timeouts and durations to idiomatic `kotlin.time` APIs for improved type safety and code clarity.

---

# GShockAPI Release Notes - v1.6.0

## Overview
This major release introduces a new **Protocol-Based Architecture**, enabling seamless support for varied watch generations (Standard, Analogue/MTG, and MIP) while significantly improving thread safety and reliability across the entire IO layer.

## 🏗 Major Architectural Shift: Protocol-Delegated Logic
- **WatchProtocol Abstraction**: The library has been refactored to use a decoupled, table-driven protocol system. Core logic for time synchronization, timers, alarms, and settings is now delegated to specific protocol implementations:
    - `StandardProtocol`: Optimized for digital modules (B5600, etc.).
    - `AnalogueProtocol`: Specialized for premium analogue modules (MTG series).
    - `MipProtocol`: Designed for Memory-in-Pixel display watches.
- **Dynamic Routing**: `MessageDispatcher` now performs intelligent packet unwrapping and routing based on the active watch generation, eliminating hardcoded model checks in the IO layer.
- **Hardware Abstraction**: Implementation details like register IDs (e.g., 0x1F vs 0x24 for Home Time) and payload sizes (7-byte vs 15-byte timers) are now fully encapsulated within their respective protocols.

## 🚀 Enhanced Watch Support
- **Full MTG-B3000 & MTG-B3100 Integration**: 
    - Support for the specialized Home Time register (0x24).
    - Automated synchronization for watches with a "Second Dial" (sub-dial).
    - Support for extended status requests (`280000`) and 15-byte timer payloads.
    - Corrected battery level scaling for modules that report direct percentage values.
- **MIP Module Support**: Explicit protocol support for the latest generation of MIP-based modules.

## 🔒 Concurrency & Reliability Improvements
- **Thread-Safe IO Layer**: A system-wide refactoring of all IO handlers now utilizes synchronized state management and localized `CompletableDeferred` instances. This eliminates race conditions during high-frequency BLE notifications.
- **Robust Status Retrieval**: `WatchConditionIO` now includes intelligent filtering to ignore invalid `0/0` status responses that can occur during hardware initialization.
- **Register Routing Fixes**: Resolved a critical hang in `getHomeTime()` on standard watches by ensuring register `0x1F` and `0x24` responses are routed to their designated listeners.

## 🔧 Bug Fixes
- **Timer Accuracy**: Fixed a logic error in `TimerIO` where seconds were incorrectly calculated.
- **Battery Calibration**: Corrected battery limits for the MTG series to ensure accurate 0-100% reporting.
- **API Cleanup**: Removed redundant public methods and unused imports from the main `GShockAPI` facade.

---

# GShockAPI Release Notes - v1.5.0

## Overview
This major update expands watch model support, introduces a new notification API, and modernizes the build infrastructure to the latest Android and Kotlin standards.

## 🚀 New Features
- **App Notifications**: Added support for sending notifications directly to the watch display. This includes support for Calendar, Email, and SMS notifications with secure XOR encryption.
- **MTG-B1000 Support**: Full support for the MTG-B1000 series, including Second Dial configuration.
- **GW-BX5600 Support**: Added support for the GW-BX5600 model, including its new time format and multiple font support.
- **Enhanced Timekeeping**: Implementation of the new time format used by the latest Casio modules.
- **Step Counter Support**: Added step counter functionality for ABL-100 series watches.

## 🛠 Architectural & Build Improvements
- **JDK 21 Migration**: The library and app now target JDK 21, leveraging modern JVM features and better compatibility with the latest Android tools.
- **Gradle 9 & AGP 9**: Updated the project to use Gradle 9.4.1 and Android Gradle Plugin 9.2.1.
- **JitPack Build Fix**: Resolved toolchain compatibility issues on JitPack by streamlining JDK resolution and providing a dedicated `jitpack.yml` configuration.
- **BLE Manager Overhaul**: `IGShockManager` has been refactored to use a more robust "subscribe-all" approach for notifications, improving compatibility with various watch models without requiring per-model whitelists.
- **IO Layer Refinement**: Continued migration of the IO layer to functional programming principles, enhancing reliability and reducing boilerplate.

## 🔧 Reliability & Bug Fixes
- **Connection Stability**: Refined the BLE connection process to handle service discovery and characteristic mapping more reliably.
- **Android 16 Compatibility**: Preliminary support and testing for Android 16 (Baklava).
- **Service Discovery**: Improved detection of optional characteristics for varied watch models (SP_REQUEST, SP_DATA, NOTIFICATIONS).

---

# GShockAPI Release Notes - v1.4.74

## Overview
This update introduces significant functional programming improvements to the event handling and IO layers, along with enhanced watch model support and refined BLE connectivity. We continue to improve reliability across Android versions.

## ✨ Functional Programming Refactoring
- **Event System Redesign**: Refactored `ProgressEvent` and `MessageDispatcher` for cleaner, more composable event handling patterns using Kotlin coroutines and flows.
- **IO Layer Optimization**: Modernized IO classes (`EventsIO`, `SettingsIO`, `TimeIO`, `TimerIO`, etc.) with improved functional composition and reduced code complexity while maintaining backward compatibility.
- **Streamlined API**: Simplified event subscription API for more intuitive application integration, reducing boilerplate in host applications.
- **Code Quality**: Significant reduction in code duplication and improved maintainability across the IO module (2500+ lines refactored for better clarity and functional patterns).

## 🚀 New Features
- **DW-B5600 Support**: Added support for setting and retrieving reminders for the DW-B5600 watch model, and corrected its configuration (e.g., removing unsupported autolight).
- **Alarm Names Support**: Added the ability to set and retrieve custom names for watch alarms.
- **MIP Watch Enhancements**: Introduced support for classic fonts on MIP (Memory In Pixel) display watches.
- **Watch Scratchpad**: Implemented a new "Scratchpad" memory feature, allowing apps to store persistent state directly on the watch.
- **Companion Device Pairing**: Full integration with Android's Companion Device Manager for more reliable background connectivity and simplified pairing workflows.
- **Step Counter Support**: Added step counter functionality for ABL-100 watch models, enabling apps to read daily step counts via the life-log activity record characteristic.

## 🛠 Architectural Improvements
- **BLE Layer Refactoring**: Decoupled BLE scanning logic from the application layer, encapsulating it within the new `GShockScanner` class for better library modularity.
- **Optimized Fallback Scanning**: Improved the background scanning mechanism to use dynamic filters, reducing scan restarts and preserving battery life.
- **Code Quality**: Performed a comprehensive linting pass to resolve `MissingPermission`, `NewApi`, and `SwitchIntDef` warnings across the API.
- **Library Cleanup**: Removed redundant Nordic scanner dependencies to reduce library size and complexity.

## 🔧 Reliability & Bug Fixes
- **Legacy Android Support**: Resolved connection instability and duplicate discovery events on older Android versions (API 26-30).
- **Android 16 Compatibility**: Addressed callback and connectivity issues specifically for Android 16 (BAKLAVA).
- **Association Sync**: Fixed logic errors in watch association synchronization to ensure reliable presence observation cleanup when devices are removed.
- **Initial Connection**: Resolved a race condition that could prevent successful pairing during the very first connection attempt.

## 📚 Documentation
- **API Documentation**: Completed a full documentation pass for `IGShockAPI` and `GShockAPI` using KDoc.
- **Dokka Integration**: Refined the Dokka configuration to produce cleaner, more accurate technical documentation for developers.

---
*For more details on integrating these changes, please refer to the updated [README.md](file:///home/izivkov/projects/GShockAPI/README.md) and the generated Dokka documentation.*
