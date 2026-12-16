# GeoMind AI (Android)

GeoMind AI is an offline-first Android assistant built on the original GGUF Chat project and llama.cpp. Local model inference remains on the phone.

## Current features

- Import and run compatible `.gguf` language models locally.
- Chat history, new chats, retry, stop generation, and copy responses.
- System prompt, temperature, context size, and maximum response-token settings.
- Export the active conversation as:
  - PDF
  - DOCX (Microsoft Word-compatible)
  - XLSX (Excel-compatible transcript with Role and Message columns)
- Search the web through DuckDuckGo and open results in the phone's browser.

## Offline and online behavior

- Local GGUF chat and PDF/DOCX/XLSX export work offline.
- Web search requires an internet connection. Search queries are sent to DuckDuckGo; selected result pages open in the browser.
- Web results are displayed in the search panel. They are not automatically inserted into the local model's prompt in this version.

## Install and use

1. Install the release APK from the GitHub Actions artifact.
2. Tap the model pill and import a compatible `.gguf` file.
3. Start with a small quantized model (around 1B-3B parameters); actual performance depends on phone RAM and model requirements.
4. Open **Tools** to export the active conversation or search the web.

## Build the APK on GitHub

Push to the `geomind-ai/**` branch or run the **Build APK** workflow manually. After the workflow succeeds, download the `geomind-ai-apk` artifact and extract `app-release.apk`.

## Technical notes

- Android minimum SDK: 26 (Android 8.0).
- ABI: `arm64-v8a`.
- Native inference uses the pinned llama.cpp version specified in `.github/workflows/build-apk.yml`.
- Word and Excel exports are generated as OOXML files without requiring Microsoft Office libraries.
- Web search currently parses DuckDuckGo's HTML search page. Search-provider markup or availability can change, so this integration may need maintenance.
