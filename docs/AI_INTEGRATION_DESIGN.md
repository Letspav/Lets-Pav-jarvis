# AI integration design

Status: design proposal, not an enabled network feature.
Date: 2027-01-02

## Goals

Add an optional cloud language-model capability without weakening the existing offline assistant. The Android app must continue to answer local commands when the network is unavailable, the free quota is exhausted, or the AI service is disabled.

The first implementation must remain usable without payment. No paid API, subscription, credit purchase, automatic top-up, paid fallback, or billing upgrade is allowed unless the project owner separately approves it.

## Proposed architecture

```text
Android chat UI
    |
    v
AssistantEngine router
    |----------------------|
    v                      v
LocalCommandProcessor   RemoteAiEngine (opt-in only)
                           |
                           | HTTPS, bounded request
                           v
                    Authenticated gateway
                           |
                           | server-side secret
                           v
                    Selected free model
```

The gateway is a small server-side component. It keeps the provider key outside the APK and repository, authenticates the app/user, applies strict quotas, validates request sizes, and forwards requests only to the exact approved free model.

A public unauthenticated proxy is not acceptable. A provider key must never be embedded in the Android package, source code, Git history, logs, or crash reports.

## Request routing

1. Run deterministic local commands first. Date, time, arithmetic, help, and other supported offline commands must not require network access.
2. If the input is not a local command, check whether cloud AI is enabled by the user.
3. If cloud AI is disabled, use the existing local response.
4. If enabled, show a clear first-use consent notice before any text is transmitted. Explain that the current message and a limited amount of recent context will be sent to the gateway and external model provider.
5. Send only the minimum context needed for the current response. Never upload the full locally stored chat history by default.
6. If the gateway or provider fails, times out, rejects the request, or reports quota exhaustion, return to a clear local fallback. Do not silently retry through a paid model.

## Free-only enforcement

The server must pin one exact provider model identifier that is explicitly marked free at the time of deployment. Do not use automatic model routing or a generic fallback alias.

The gateway must:
- reject any model identifier other than the configured exact free model;
- reject requests if the configured model is no longer available as free;
- enforce per-user and global daily request/token limits;
- cap input characters, output tokens, request duration, and concurrent requests;
- disable provider fallbacks and paid plugins/features;
- fail closed when configuration or pricing status cannot be verified;
- never request or store payment details.

Provider free tiers and model availability can change. A free label today is not a permanent guarantee. Recheck the provider's current terms and limits before enabling the service.

## Privacy and consent

- Cloud AI is off by default.
- Display the provider name and a concise explanation of data transfer before the first cloud request.
- Provide a visible way to disable cloud AI again.
- Do not send local history, exported TXT files, device identifiers, contacts, location, or other app data.
- Do not log prompts or model responses on the gateway.
- Use HTTPS only.
- Set short retention/no prompt logging options where the provider supports them, and review the downstream provider's own data policy. A gateway cannot guarantee how a downstream model provider handles submitted content.
- Do not send sensitive personal information to the cloud model.
- Do not select a free endpoint that may train on prompts or has unclear retention terms by default. If a candidate retains prompts for a fixed period, disclose that period before asking for consent.
- A zero price is not a privacy guarantee.

## Android implementation boundaries

The Android client should contain only the gateway URL and non-secret configuration. It must not contain the provider API key.

Use a dedicated remote engine behind the existing `AssistantEngine` interface. Keep network work asynchronous and bounded by connection/read timeouts. Handle cancellation, malformed responses, HTTP errors, and empty model output. Do not block the main thread.

The app must not request broad storage, contacts, microphone-background, or unrelated permissions for cloud AI. Existing speech recognition and TTS remain independent.

## Rollout stages

### Stage A: design and review
- Keep the current app offline.
- Document the gateway contract, privacy notice, free-only restrictions, and failure behavior.
- Do not add a provider key or enable network calls.

### Stage B: isolated gateway prototype
- Deploy only after the owner explicitly approves the chosen free provider and the gateway account/setup.
- Use free-tier resources only and do not add billing details.
- Test authentication, rate limits, exact model pinning, and rejection of paid/unknown models.

### Stage C: Android opt-in integration
- Add the remote engine and settings only after the gateway is verified.
- Keep cloud mode disabled by default.
- Add unit tests for routing, opt-in checks, request limits, cancellation, and fallback.

### Stage D: device verification
- Verify offline commands with airplane mode.
- Verify that no request is sent before consent.
- Verify cloud response, timeout, quota exhaustion, and gateway failure.
- Confirm that no provider key can be found in the APK.

## Current decision

No network integration is enabled by this document. The current version 0.4.7 remains offline. A compact local-model candidate (Qwen3-0.6B Q4_K_M) has been selected for research only; it has not been downloaded or integrated.

For the first on-device proof of concept, prefer the official llama.cpp Android Studio binding rather than requiring the user to operate Termux. Keep the model in app-private storage, download it only after explicit user action, verify its SHA-256, and test with a 2048-token context before considering larger settings. No model weights belong in the APK.

OpenRouter remains a candidate transport because it provides an OpenAI-compatible API and free model variants. However, the 2027-01-02 provider review found privacy caveats in several popular free endpoints: NVIDIA free endpoints disclose prompt logging and advise against sending personal data; Liquid states that prompts and outputs may be retained and used for training; another candidate, Ling 3.2 Flash, is scheduled to retire on 2027-01-04. Therefore no exact model has been approved. See `docs/AI_PROVIDER_RESEARCH.md`.

Cloudflare Workers AI is an alternative gateway/runtime candidate, not an automatically selected dependency. Its free allowance is limited, and usage must fail closed rather than trigger a paid upgrade.

No provider account, API key, payment method, gateway deployment, or live network request has been created or configured. No APK release should be produced from this design-only stage.
