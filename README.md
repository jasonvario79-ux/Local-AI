# GeoMind AI (Android)

GeoMind AI is an offline-first Android assistant built on the original GGUF Chat project and llama.cpp.

## Chat and local models
- Import and run compatible `.gguf` language models locally.
- Chat history, new chats, retry, stop generation, and copy responses.
- System prompt, temperature, context size, and maximum response-token settings.
- arm64 Android devices, minimum SDK 26.

## Automatic tools
- **Automatic web search:** when a question contains freshness-sensitive topics (for example current news, prices, weather, deadlines, laws, schedules, or software versions), the app searches DuckDuckGo and supplies the results to the local model. The model can also request a search through its built-in tool protocol. Answers should cite result links.
- **Automatic document creation:** when a user requests a downloadable report, document, PDF, Word file, or spreadsheet, the model can return a document payload. GeoMind AI opens Android's save-file dialog and writes a PDF, DOCX, or XLSX file.
- The **Tools** menu retains manual conversation export and manual web search.
- Automatic web search can be disabled in **Settings**.

## Privacy and connectivity
- Local GGUF inference and PDF/DOCX/XLSX generation work offline.
- Web search requires an internet connection. Search queries are sent to DuckDuckGo and the returned snippets/links are passed into the local model's prompt.
- Search results are not guaranteed to be complete or authoritative; verify important claims at their linked sources.
- Android's system file picker asks where to save each generated document.

## Use
1. Import a compatible `.gguf` file using the model control in the top bar.
2. Start with a small quantized model (around 1B-3B parameters); performance depends on model size and device memory.
3. Ask a question normally. GeoMind AI will search automatically when its freshness checks or model tool request indicate that live information is useful.
4. Ask for a file directly, for example: "Prepare a PDF report about urban heat islands" or "Create an Excel spreadsheet of my monthly expenses". The save dialog should open when the document is ready.

Small local models may not reliably identify every situation requiring a search or document. The app includes automatic keyword triggers for common time-sensitive requests, plus an explicit tool-calling prompt.

## Build
Push to a `geomind-ai/**` branch or run the **Build APK** GitHub Actions workflow manually. Download the `geomind-ai-apk` artifact and extract `app-release.apk`.
