# GGUF Chat (Android)

Offline Android chat app. Import any `.gguf` model and chat with it using llama.cpp, in a Claude-style interface.

## Build the APK on GitHub
1. Create a new GitHub repository and push this folder to the `main` branch.
2. Open the **Actions** tab, choose **Build APK**, then **Run workflow** (it also runs on every push).
3. When it finishes (about 10-15 minutes), open the run and download the `gguf-chat-apk` artifact.
4. Unzip it, copy `app-release.apk` to your phone, and install it (allow "install unknown apps").

## Use
Tap the model pill at the top, then **Import .gguf file**. The file is copied into the app's private storage, so keep free space equal to the model size. Start with a small Q4 model (1B-3B).

## Notes
- arm64 phones only (almost every phone since 2017).
- llama.cpp is pinned by `LLAMA_TAG` in `.github/workflows/build-apk.yml`. The JNI code in `app/src/main/cpp/llama_jni.cpp` matches that version's API; if you change the tag, the API may need small changes.
- Speed: the app keeps the chat in the model cache, so only the new message is processed each turn. ARM dotprod is enabled in `CMakeLists.txt`; if the app crashes immediately on a very old phone, remove the `GGML_CPU_ARM_ARCH` line. After each reply the app shows tokens/sec.
