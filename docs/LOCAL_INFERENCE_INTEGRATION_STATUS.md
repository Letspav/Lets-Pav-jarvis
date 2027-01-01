# Local inference integration status

Last checked: 2027-01-02  
Target branch: `feature/llama-inference-prototype`

This document records the repository state before enabling on-device generation. It is intentionally conservative: the existing offline assistant must remain usable when the native runtime or model is unavailable.

## Verified repository state

- `LlamaNative.kt` declares optional native loading, model loading and unloading.
- `jarvis_llama_jni.cpp` currently implements system information, model loading and unloading only. It does **not** implement tokenization, prompt evaluation or text generation.
- `native/android/CMakeLists.txt` expects llama.cpp at `third_party/llama.cpp`.
- The repository currently has no `third_party/` directory, so that CMake configuration cannot configure successfully as written.
- `app/build.gradle.kts` does not configure `externalNativeBuild`, an NDK version, CMake, or supported native ABIs.
- The current Android Actions workflow installs Java and Android SDK build tools, but does not install/configure the NDK or CMake and does not build native code.
- `AssistantEngineFactory` still selects `LocalAssistantEngine`. No native inference path is connected to chat.

## Why generation is not being added yet

The JNI source includes `llama.h`, but the repository does not contain the llama.cpp headers or implementation it expects. The exact upstream llama.cpp revision is also not pinned. Implementing generation against an unknown API revision would be guesswork and could leave the branch uncompilable.

The current official llama.cpp Android example is also not a drop-in dependency for this app: its Android library currently declares a higher minimum Android SDK than this project. Do not raise this app's minSdk or copy the example wholesale without a compatibility review.

## Required next steps

1. Choose and pin an exact llama.cpp commit. Do not use a moving `master` dependency.
2. Decide how the pinned source is brought into the build (for example, a Git submodule or a documented source archive). Do not commit generated build output or model weights.
3. Confirm the selected revision's Android/NDK requirements and whether it can support the app's current minSdk 26. Keep the existing minSdk unless a deliberate compatibility decision says otherwise.
4. Configure one initial ABI, `arm64-v8a`, and the exact NDK/CMake versions in Gradle and CI.
5. Build the native library in CI before adding JNI inference. Verify that the native library is actually packaged in the APK.
6. Implement a bounded, cancellable generation API against the pinned llama.cpp headers. Protect model/context lifetime and generation with the existing runtime mutex; release resources on every failure path.
7. Keep model files outside the APK. Loading must require an explicit user action, validate the file, and never download a model automatically.
8. Keep local commands ahead of model inference. If native loading, model loading, or inference fails, fall back safely to the existing offline assistant.
9. Add unit/build checks and test memory use, generation latency, cancellation, repeated load/unload, and thermal stability on a real device before making a test APK.

## Current release safety

This branch is separate from `main`. Do not merge this prototype into `main` or replace the user's installed working APK until CI passes and the user has tested the resulting APK on their phone.

No model has been downloaded, no paid service has been enabled, and no model weights are included in this branch.
