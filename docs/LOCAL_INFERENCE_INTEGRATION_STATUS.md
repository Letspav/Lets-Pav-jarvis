# Local inference integration status

Last checked: 2027-01-02  
Target branch: `feature/llama-inference-prototype`

The prototype is isolated from `main`. The current goal is to verify the complete local inference path on a real Android device while keeping the offline assistant usable when the native runtime or model is unavailable.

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

## Implemented inference path

- `LlamaNative.kt` declares optional native loading, model loading, text generation and unloading.
- `jarvis_llama_jni.cpp` implements system information, GGUF model loading, bounded prompt tokenization/evaluation, token sampling, text generation and resource release.
- The native runtime uses a 2048-token context ceiling, batch size 64 and two CPU threads in this prototype.
- Generation clamps the requested output to 1–256 tokens. Sampling currently uses top-k 40, top-p 0.90 and temperature 0.70.
- `LocalAssistantEngine` sends the assembled Russian system prompt and bounded conversation context to `LlamaNative.generate` when a model has loaded successfully.
- If generation returns no usable text, the assistant falls back to the existing offline command processor.
- Model operations are serialized by a native mutex. A user-interruptible generation/cancellation mechanism is not implemented yet.
- GGUF import is user-initiated. The app stages a candidate file, validates it, and commits it only after the candidate loads; the previous stable model is preserved for recovery.
- Abandoned staged files older than 24 hours are cleaned up during model discovery. Recent staged files are retained.

## Model candidate

The current downloadable candidate is **Qwen3-0.6B Q4_0**, from the `ggml-org/Qwen3-0.6B-GGUF` repository:

- File: `Qwen3-0.6B-Q4_0.gguf`
- SHA-256: `da2572f16c06133561ce56accaa822216f2391ef4d37fba427801cd6736417d4`
- A dedicated GitHub Actions workflow downloads the file, checks this SHA-256 and uploads it as an artifact.
- The verified artifact is separate from the APK. It has not been installed or tested on the user's phone.

Do not automatically download a model, bundle GGUF weights in the APK, or start model loading without an explicit user action.

## CI evidence

Android build workflow run **#133** completed successfully on 2027-01-02:

- Run ID: `53223652830`
- Commit: `455455ac25f1abc4bcd21ba0a82e1646027e8c2e`
- Unit tests passed.
- Debug APK assembly passed.
- The workflow verified that both `libjarvis-llama.so` and `libc++_shared.so` are packaged for `arm64-v8a`.
- APK artifact: `lets-pav-jarvis-debug` (14,007,485 bytes; SHA-256: `af605d61be63285ccf417c67328d1269ff9fa9969ff89c349a0c2d3288e0dffb`).
- Run: https://github.com/Letspav/Lets-Pav-jarvis/actions/runs/53223652830

Native compatibility workflow run **#13** also completed successfully:

- Run ID: `53223652853`
- Same commit: `455455ac25f1abc4bcd21ba0a82e1646027e8c2e`
- Built the static llama/ggml runtime and JARVIS JNI library for `arm64-v8a`, targeting Android API 26.
- Verified JNI exports and native dependencies.
- Artifact: `jarvis-llama-android-arm64-api26` (18,017,680 bytes; SHA-256: `0a33ddf75927adc3a6e0c89b967af69a58d0f87bcdf4e498dcefe43105f9d5f8`).
- Run: https://github.com/Letspav/Lets-Pav-jarvis/actions/runs/53223652853

These CI runs prove the app builds, unit tests pass, JNI libraries are packaged, and the native compatibility probe builds for the stated Android target. They do **not** prove that the GGUF model loads or generates useful text on a physical phone.

## Timeout hardening in review

A draft change is isolated on branch `fix/native-generation-timeout` (PR #2, targeting this prototype branch):

- Kotlin passes a 120-second generation budget to JNI.
- Native prompt evaluation checks the deadline between prompt batches; token generation checks it between generated tokens. The pinned llama.cpp context also receives an abort callback that checks the deadline during CPU graph computation.
- A timeout has its own generation stage and a readable Russian error.
- This is cooperative timeout handling, not a way to forcibly interrupt a single stuck `llama_process` call. If an individual native call never returns, the deadline cannot be observed until it returns. Physical-device testing is still required.
- The change does not touch `main`, the installed app, local model files or chat history.

## Next steps

1. Perform a controlled manual device test after the user explicitly chooses to install the test APK and import the model.
2. Verify model load, short Russian prompts, multi-turn context, unload/reload and fallback after a failed generation.
3. Record device model, Android version, available RAM, model load time, first-token latency, generation speed, peak memory and thermal behavior.
4. Add safe cancellation and prevent concurrent load/unload/generate races across the Kotlin/native boundary.
5. Test long prompts and context overflow; ensure truncation or a clear fallback rather than a silent failure.
6. Add tests for malformed model paths, repeated load/unload, staged-file recovery, generation limits and fallback behavior.
7. Only then consider a broader test release or changes to the default branch.

## Release and privacy safeguards

- No changes have been made to `main`.
- Do not merge this prototype or replace the user's installed working APK until CI passes and the user has tested the resulting APK on their phone.
- No cloud requests, API keys, billing, subscriptions, paid services or paid credits.
- No automatic model download.
- No model weights bundled into the regular APK.
- Local prompts and conversation history must remain on-device in this local inference path.
