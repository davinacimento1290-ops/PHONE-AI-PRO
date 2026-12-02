# OpenPhoneUse → PHONE AI PRO: parity implementation map

This document tracks a native adaptation of selected OpenPhoneUse capabilities into PHONE AI PRO.
It is not a copy of the OpenPhoneUse application or UI. Adapted source must retain MIT attribution in
`THIRD_PARTY_NOTICES.md` and the upstream license in `third_party/openphoneuse/LICENSE`.

## Core agent runtime

- [x] Platform-independent action loop with a hard 15-action limit.
- [x] One action per planner response; fresh screen read and re-plan after each action.
- [x] Per-action user approval and stop checks.
- [x] Safe failure recovery: do not replay a failed physical action; read the screen again.
- [ ] Tool-call streaming and event stream (thinking, acting, progress, completion, cancellation).
- [ ] Mid-task steering queue.
- [ ] Context compaction and screen journal / revisited-screen detection.
- [ ] Delegation to a helper model with the same execution and safety gates.
- [ ] Long-task plan/checklist tool.

## Screen understanding

- [x] Accessibility window/tree reader with time and node budgets.
- [x] Occlusion-aware visible bounds and live node re-resolution.
- [x] Numbered actionable elements and exact live-label validation.
- [x] Local screenshot capture on Android 11+ through the official AccessibilityService API.
- [x] Set-of-Mark screenshot labels.
- [x] Loading/blank transition detection from visible accessibility nodes.
- [ ] Per-session user consent for sharing a screenshot with the selected model provider.
- [ ] Multimodal backend contract for OpenRouter and Gemini, with image-size/MIME validation.
- [ ] Vision-first model input combining marked screenshot and numbered text tree.
- [ ] Safe capture retry/fallback behavior for apps that deny screenshot capture.
- [ ] Loading-aware stable-screen sampling with full animation classification.

## Device actions

- [x] Launch app, Back, Home, indexed/labelled tap, safe search-field text entry, vertical scroll.
- [x] Swipe, pinch/zoom, rotation and two-finger swipe dispatch through Android AccessibilityService.
- [x] Normalized 0..10000 gesture coordinates mapped to the current display size.
- [x] Gesture duration and coordinate bounds validation.
- [ ] Long press and drag/drop with live target validation.
- [ ] Coordinate tap and multi-step batch tools with revalidation between steps.
- [ ] Direct URI / intent routing with package and scheme allowlists.
- [ ] Device information and system controls with explicit permission/confirmation gates.

## Safety and consent

- [x] Financial-app/screen guard in local screen reads and actions.
- [x] Password fields excluded from accessibility text and typed content excluded from task journal.
- [x] Per-action approval and stop control in the native agent loop.
- [x] Fail-closed behavior for incomplete, system, own-app and unverified screens.
- [ ] Risk categories MONEY, SECURITY, DELETE, SEND and CHANGE with keyword + model judgment.
- [ ] Confirmation policy and taint tracking for content read from third-party apps/screens.
- [ ] Explicit consent cards for image sharing, permissions and external connectors.
- [ ] Encrypted secret storage using Android Keystore for any credentials the app must store.

## Functional tool modules (non-UI)

- [ ] File browsing, metadata, reading, writing and attachment processing.
- [ ] Contacts, calendar, reminders, alarms and timers.
- [ ] Photos and media library.
- [ ] Notifications and notification actions.
- [ ] Calls, call logs, SMS/MMS (only if explicitly enabled and legally/technically supported).
- [ ] Location, maps, directions and place resolution.
- [ ] Routines, scheduled runs and device/place triggers.
- [ ] Persistent user memory with confidence, provenance, search, edit, confirm and delete.
- [ ] Google connectors and MCP client/server tools.

## Model and backend

- [x] Text-only planner for one safe next action per request.
- [x] Gemini and OpenRouter provider adapters for text planning.
- [ ] Image input support in the planner, with provider capability checks.
- [ ] Typed tool schemas shared by backend and Android client.
- [ ] Model retries, timeout budgets, structured error codes and usage accounting.
- [ ] Prompt/tool-schema regression tests.

## Validation

- [x] Unit tests added for action policy, gesture geometry and loading detection.
- [ ] Run Kotlin unit tests.
- [ ] Run backend tests.
- [ ] Build one complete Android APK after the modules and API contracts are integrated.
- [ ] Device validation on a real Android phone, including accessibility consent and stop behavior.

## Current scope boundary

The target is the useful **phone-use engine**, not a wholesale copy of the 619-file upstream repository.
PHONE AI PRO keeps its own package, app identity, chat UI, data layer and backend. Android system permissions,
user approvals, secure windows, app restrictions and authentication gates must remain in force.
