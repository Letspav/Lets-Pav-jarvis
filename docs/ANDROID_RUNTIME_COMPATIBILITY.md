# Android local inference runtime compatibility

Status date: 2027-01-02

## Goal

Evaluate an embedded, fully local GGUF inference runtime for LET'S PAV JARVIS without changing the working 0.4.7 application until a separate prototype has passed build and device tests.

## Verified upstream reference

- Upstream: https://github.com/ggml-org/llama.cpp
- Android sample path: `examples/llama.android`
- Reference commit inspected: `8ca5a8008b57aa39f2601546c0d07912045080a5`
- Sample library Gradle file currently declares compileSdk 36 and minSdk 33.
- Sample uses NDK 29.0.13113456 and CMake 3.31.6.
- Sample native target links llama, llama-common, android and log; it builds shared native libraries.
- Sample ABI filters are arm64-v8a and x86_64. JARVIS prototype should initially target arm64-v8a only.
- The sample's CMakeLists itself does not declare a minSdk value. The Android Gradle library module declares minSdk 33. Therefore minSdk 33 is a sample-module configuration, not yet proof that the native llama runtime intrinsically requires Android 13.
- Do not lower minSdk based on this observation alone. A real build and API/dependency audit are required.

## Important memory finding

The inspected upstream JNI implementation currently defines:
- DEFAULT_CONTEXT_SIZE = 8192
- BATCH_SIZE = 512
- N_THREADS_MIN = 2
- N_THREADS_MAX = 4

Those defaults are too aggressive to adopt blindly on a phone with 4 GB physical RAM. A JARVIS prototype must expose conservative runtime settings and start with context 2048 and a smaller batch (initial test target 64), then measure peak memory and stability. Do not copy upstream defaults unchanged.

## Kotlin integration surface observed

The upstream public API exposes:
- loadModel(pathToModel)
- setSystemPrompt(systemPrompt)
- sendUserPrompt(message, predictLength): Flow<String>
- cleanUp()
- destroy()
- StateFlow state including loading, ready, generating and error states.

The app integration must run model loading and inference off the UI thread, collect token Flow cancellably, serialize model operations, and always release native resources on unload or lifecycle shutdown. Model files must be kept in app-private storage and verified by SHA-256 before loading.

## Proposed compatibility experiment

1. Keep the existing app minSdk 26 and compileSdk 35 unchanged.
2. Build the upstream native runtime as an isolated library/module pinned to the inspected llama.cpp commit, initially for arm64-v8a.
3. First attempt a native build with Android API 26 as the target platform. Record all compile/link failures rather than silently raising the app minSdk.
4. Audit any Kotlin/Java dependencies and API calls for Android 26 compatibility. If the sample's minSdk 33 is required by a dependency or API, identify the exact dependency/API and determine whether it can be replaced or isolated.
5. Patch the native JNI defaults for a low-memory profile: context 2048, batch 64, and conservative thread count. These are starting test values, not performance guarantees.
6. Build a separate prototype APK or test target. Do not replace the current app or change its version code.
7. Test on the actual device: model load/unload, first-token latency, tokens/sec, peak memory, heat, repeated requests, cancellation, app background/foreground, corrupted model, and low-memory failure.
8. Keep local commands higher priority than LLM inference. If the model is absent or fails to load, the existing offline assistant must remain usable.
9. JNI model loading and generation catch native allocation failures, release partial model state, and return controlled failures instead of allowing C++ exceptions to escape across JNI.

## Model candidate

The configured candidate is **Qwen3-0.6B Q4_0**, file `Qwen3-0.6B-Q4_0.gguf`, from the `ggml-org/Qwen3-0.6B-GGUF` repository. The download workflow records SHA-256 `da2572f16c06133561ce56accaa822216f2391ef4d37fba427801cd6736417d4`. This replaces the earlier, inconsistent Q4_K_M note. The model must be downloaded only after the user explicitly approves the test, stored separately from the APK, and checked against this SHA-256 before loading. No model download has been initiated.

## Safety and release gates

- No cloud requests, API keys, billing, subscriptions, paid services, or paid credits.
- No automatic model download.
- No model weights bundled into the regular APK.
- No change to minSdk, app version, or release APK until compatibility is proven.
- No claim that local inference works on the user's phone until the user tests the prototype on-device.

## CI experiment

The isolated GitHub Actions workflow `.github/workflows/native-compatibility.yml` builds the pinned llama.cpp native library and the JARVIS JNI wrapper for arm64-v8a with Android API 26. It also checks the JNI exports and packages the shared libraries as a separate artifact. This workflow is a build-compatibility probe only; it does not change or package the production Android APK, and it does not download model weights.
