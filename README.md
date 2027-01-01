<div align="center">

# tinyASR Keyboard

**Offline voice typing for Persian and English on Android**

[راهنمای فارسی](README.fa.md) · [Getting started](#getting-started) · [Build from source](#build-from-source) · [Privacy](#privacy)

![Android 9 and later](https://img.shields.io/badge/Android-9%2B-19765f?style=flat-square)
![arm64-v8a](https://img.shields.io/badge/ABI-arm64--v8a-4654a0?style=flat-square)
![Version 1.7.0](https://img.shields.io/badge/version-1.7.0-4654a0?style=flat-square)
[![GPL 3 or later](https://img.shields.io/badge/license-GPL--3.0--or--later-19765f?style=flat-square)](LICENSE)

</div>

Dictate into an Android text field, watch the words appear, then switch back to your typing keyboard with one tap. Recognition runs on the phone using [tinyASR](https://github.com/dkaraush/tinyasr). The bundled Persian and English model works offline from first launch. Optional speech packs and [tinytranslate](https://github.com/dkaraush/tinytranslate) translation packs download over HTTPS when requested.

## Features in 1.7.0

- **Meetings** — Mark important moments while recording. Once transcription finishes, tap a passage to play the corresponding audio.
- **Subtitles** — Select a video, language and time range. After processing or when reopening a project, the video and timed captions appear together. Adjust cue boundaries and export SRT or WebVTT. Open **Editing tools → Project management** to reconnect a file or resume an incomplete project.
- **Offline translation** — Download the required language pack once in Settings, then translate meeting transcripts or subtitles on the device.
- **Formulas** — Dictate an expression or build it with the keypad. Check the preview and insert the result in a format such as LaTeX.
- **Floating microphone** — Open **میکروفون شناور** in Settings and enable the optional accessibility service to access dictation while using your regular keyboard.

| Voice keyboard | Timed transcript | Subtitle editor |
|:---:|:---:|:---:|
| ![Voice keyboard](previews/keyboard.png) | ![Timed transcript](previews/meeting.png) | ![Subtitle editor](previews/subtitles.png) |

| Formula keypad | Speech models | Translation and floating mic settings |
|:---:|:---:|:---:|
| ![Formula keypad](previews/formula.png) | ![Speech models](previews/models.png) | ![Translation and floating mic settings](previews/settings.png) |

Screenshots from Android versions of the app (1.6.1 and 1.6.2) use sample content.

## Getting started

You need Android 9 or later and an **arm64-v8a** device. The interface is in Persian. This voice-only keyboard works alongside Gboard or another typing keyboard.

1. [Build and install the APK](#build-from-source), then open **tinyASR**.
2. Allow microphone access. Tap **فعال‌سازی کیبورد** and enable tinyASR in Android's input settings.
3. Return to the app, tap **انتخاب کیبورد** and choose tinyASR. Try the practice field before switching to another app.
4. Select **فارسی**, **EN** or **Auto**. Persian is the initial default. The last choice is remembered.

**By default, recording starts when the keyboard opens in an eligible field.** Tap the square to stop, or pause for three seconds after speaking. To start only when you want, choose tap-to-toggle or press-and-hold in settings.

## While you speak

| Control | Behavior |
|---|---|
| Microphone | Starts dictation. The waveform responds to your voice. The ring shows the silence timeout during a pause. |
| Stop | Ends the recording and applies the final correction. You can also choose final-only insertion. |
| Trash | Cancels the current take or removes the last dictation if the text and cursor still match. |
| Backspace | Removes a selection or one character. Hold to repeat. During live dictation it stops the current take first. |
| Keyboard | Tap for enabled Gboard, otherwise the previous Android keyboard. Hold to open the system picker. |
| Settings | Choose when to record, when to insert text, and whether to return to the previous keyboard automatically. |

Silence detection supports 1, 2, 3, 5 or 10 seconds, or no timeout. Press-and-hold always ends on release.

## Privacy

The recognizer works locally. Keyboard dictation does not save microphone audio. Meeting recordings, transcripts, summaries and confirmed media copies are stored in private app storage. Notifications control background recording and transcription. The optional accessibility service checks window types to show the floating microphone and switch keyboards. Model files are unpacked to private app storage on first use, so allow additional space beyond the approximately 40 MiB APK.

For spacing, corrections and undo, the keyboard reads text around the cursor through Android's input connection. Text you dictate goes to the app you are typing in, which has its own privacy and sync settings.

## What to expect

- Auto uses the beginning of speech to identify the language. Try experimental mixed-language recognition for Persian and English in the same sentence. For short phrases, manual selection may work better.
- If an editor rejects live composition, the keyboard attempts a preview and inserts the final text once. Some editors restrict cursor access, which may disable undo.
- An earlier build was tested on an HONOR phone running Android 17. Synthetic speech tests covered both languages, automatic selection and silence detection. Persian samples showed some recognition errors. These checks do not establish an accuracy score or compatibility with every editor.

## Build from source

Use JDK 21, Android SDK platform 36, Python 3 and curl. The build downloads four pinned model files to your computer on the first run and verifies their SHA-256 digests. The resulting APK contains the models. To prepare them separately, run `python3 models.py`. With a USB debugging device connected, run:

```sh
git clone https://github.com/kimcom2026-create/tinyASR-Keyboard.git
cd tinyASR-Keyboard
./gradlew assembleDebug
adb install -r build/outputs/apk/debug/TinyVoice-debug.apk
```

Android requires a matching signing key for updates. A debug build cannot update another developer's signed release. For your own release, sign the unsigned APK separately or provide your own local/voice.p12 (alias voice) and local/sign.pass. Keep these files private.

### Native engine

The Kotlin [input method](src/main/java/Voice.kt) sends 16 kHz mono samples through [JNI](src/bridge.c) to the [Rust engine](src/lib.rs). A joint English–Persian model handles recognition, tinyLID handles language identification and Silero VAD detects speech.

The ARM64 JNI library is included. To rebuild it from source, set ANDROID_NDK_HOME to an installed NDK and use a Rust toolchain supporting edition 2024:

```sh
rustup target add aarch64-linux-android
./native.sh
./gradlew assembleDebug
```

The original native build used Rust build-std, SDK LLD and public Android system libraries as dynamic link inputs. The NDK script is a portable alternative.

### Tests

Run `./test-core.sh` for the host smoke test. For a separate, signed device test build, configure the local signing key as above and run:

```sh
./gradlew -Pisolate assembleRelease assembleReleaseAndroidTest
adb install -r build/outputs/apk/release/TinyVoice-release.apk
adb install -r build/outputs/apk/androidTest/release/*.apk
adb shell am instrument -w io.tiny.voice.lab.test/io.tiny.voice.Probe
```

The probe exercises live and final insertion, undo, grapheme deletion, language selection and silence timing. It uses synthetic 16 kHz mono fixtures produced with eSpeak NG. Its timing values measure processing, not live microphone latency.

## License and credits

This is an independent Android project. Source and tinyASR models are distributed under [GPL-3.0-or-later](LICENSE).

- [dkaraush/tinyasr](https://github.com/dkaraush/tinyasr/tree/39021c5372df3d311c9968583c60331e03ab097b) — upstream Rust library, vendored in [core](core). See the [upstream README](core/README.md) for attribution and model details.
- [TelegramMessenger/TinyASR](https://huggingface.co/TelegramMessenger/TinyASR/tree/main/models) — en-fa and tinylid models.
- [Silero VAD](https://github.com/snakers4/silero-vad) — speech detection, [MIT license](SILERO-LICENSE). The bundled vad.gz is the upstream silero_vad.onnx.gz.
