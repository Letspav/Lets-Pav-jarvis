# Local inference integration status

Last checked: 2027-01-02  
Target branch: `feature/llama-inference-prototype`

The prototype is isolated from `main`. The current goal is to make the native runtime build reproducibly before implementing generation. The working offline assistant must remain usable when the native runtime or model is unavailable.

## Pinned runtime

- Upstream: https://github.com/ggml-org/llama.cpp
- Pinned submodule path: `third_party/llama.cpp`
- Exact upstream commit: `1642219b9d39a152f273ed18627efc509affa075`
- Android NDK: `29.0.13113456`
- CMake: `3.31.6`
- Initial ABI: `arm64-v8a`
- Android native target platform under test: API 26
- App `minSdk` remains 26.
- llama/ggml are configured as static libraries linked into `libjarvis-llama.so`; dynamic backend loading is disabled to avoid shipping extra backend libraries.

The official llama.cpp Android CLI build documentation currently demonstrates an NDK cross-build using Android platform 28. The upstream Android Studio sample has its own Gradle library module with minSdk 33. Those are different configurations and do not by themselves prove the minimum API required by the core native runtime. JARVIS is deliberately testing API 26 rather than silently raising the app's minSdk. This compatibility claim is not considered proven until the CI build and dependency checks pass.

## Verified JARVIS integration state

- `LlamaNative.kt` declares optional native loading, model loading and unloading.
- `jarvis_llama_jni.cpp` implements system information, model loading and unloading. It does **not** yet implement tokenization, prompt evaluation or text generation.
- `native/android/CMakeLists.txt` builds the JNI shared library against the pinned llama.cpp submodule.
- `app/build.gradle.kts` now configures the native CMake build for arm64-v8a.
- The Android build workflow checks out submodules, installs the pinned NDK/CMake versions, builds the APK and verifies that `libjarvis-llama.so` is packaged.
- `AssistantEngineFactory` still selects `LocalAssistantEngine`. No native inference path is connected to chat yet.

## Current CI checks

Two GitHub Actions workflows are configured:
1. The Android app workflow runs unit tests, assembles the debug APK with the native library, and verifies that the JNI library is inside the APK.
2. The native compatibility probe independently builds the JNI target for arm64-v8a / Android API 26 and checks its exported JNI symbols and dynamic dependencies.

Do not describe native compatibility as passed until both workflows have completed successfully. If API 26 fails, inspect the exact compile/link or runtime dependency before considering any minSdk change.

## Next implementation steps

1. Get both native CI workflows green and resolve any compile, link, packaging or symbol issues.
2. Add a bounded JNI generation method against the pinned llama.cpp API. Start with a conservative output-token limit and temperature/top-p defaults.
3. Add cancellation that can interrupt generation without waiting for the model mutex, and serialize all model/context operations.
4. Keep model files outside the APK. Loading must require an explicit user action, validate the file, and never download a model automatically.
5. Run native loading and generation off the UI thread. Keep local commands ahead of model inference; if native loading, model loading or inference fails, fall back safely to the existing offline assistant.
6. Add tests for repeated load/unload, malformed paths, cancellation, context limits, memory use, generation latency and thermal stability.
7. Only then produce a test APK and have the user test it on the actual phone.

## Model candidate

Initial candidate remains Qwen3-0.6B Q4_K_M. The model must be downloaded only after the user explicitly approves the test, stored separately from the APK, and checked against a documented SHA-256 before loading. No model download has been initiated.

## Current release safety

- No changes have been made to `main`.
- Do not merge this prototype or replace the user's installed working APK until CI passes and the user has tested the resulting APK on their phone.
- No cloud requests, API keys, billing, subscriptions, paid services or paid credits.
- No automatic model download.
- No model weights bundled into the regular APK.
