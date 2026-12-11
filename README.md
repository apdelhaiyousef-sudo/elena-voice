# Elena Voice

A small, plain Android text-to-speech app. Type or paste text, tap Speak, and it
is read aloud in a neural voice called Elena. Everything runs on the phone. No
account, no ads, no network traffic once the voice is installed.

It was built for a screen reader user, so every control is a real, labelled
Android control with a large touch target, and progress is announced.

## Install

1. Download `elena-voice-1.0.1.apk` from the [Releases](../../releases) page.
2. Open it on the phone and allow installing from this source when Android asks.
3. Open Elena Voice. On first launch it offers to install the voice: a one time
   download of about 132 MB. Tap **Install now** and wait, or tap **Import** if
   you already have the voice zip.
4. When it says the voice is ready, type something and tap **Speak**.

Android 7.0 (API 24) or newer, arm64 phone.

## What is inside

* **Engine**: [sherpa-onnx](https://github.com/k2-fsa/sherpa-onnx) 2.0.4, the
  offline text-to-speech API, used through its Android AAR.
* **Voice**: Kokoro 82M int8 multi-language (`kokoro-int8-multi-lang-v1_1`),
  speaker `af_heart`, 24 kHz. Model files come from the official
  [sherpa-onnx model release](https://github.com/k2-fsa/sherpa-onnx/releases/tag/tts-models).

The APK is about 10 MB because it contains only the engine. The voice is not in
the APK: it is downloaded into the app's private storage on first launch, at
`files/voices/<voice folder>/`, so it can be replaced without rebuilding or
reinstalling the app.

## Names and custom words

The Kokoro dictionary has no entry for a name like Elena or Yousef, and the engine
skips words it cannot look up. The app therefore keeps its own short lexicon in
`files/custom-words.txt`, inside app private storage, and hands both files to the
engine (it accepts a comma separated list, later files win). It ships with Elena
and Yousef in it.

To add a name: Voice settings > Custom words > Add or change a word. Type the word
and then how it sounds in ordinary letters, capital letters marking the stress:

```
yoo-SEF     ->  j u s ˈ ɛ f
eh-LEH-na   ->  ɛ l ˈ ɛ n ə
```

The conversion is a rule of thumb, not a dictionary, and the whole list can be
edited by hand as plain text if you would rather write the sounds yourself. The
symbol set is the voice's own: `A` = day, `I` = my, `O` = go, `W` = how, `Y` = boy,
`u` = you, `i` = see, plus `æ ɛ ɪ ɑ ʌ ʊ ə ɜ ɹ` and ordinary consonants, with `ˈ`
marking the stressed vowel.

## Replacing the voice

Voice settings > **Import a voice file**. Pick a zip that contains one folder
with the model files. The app copies it into private storage and deletes the
previous voice. Files it looks for:

| File | Needed for |
| --- | --- |
| `tokens.txt` | always |
| `model.int8.onnx` or `model.onnx` | Kokoro / VITS model |
| `voices.bin` | Kokoro speakers |
| `lexicon-us-en.txt` | Kokoro English lexicon (required, the engine refuses to start without a lexicon) |
| `espeak-ng-data/` | phonemiser data |
| `model.onnx` + a vocoder | a Matcha voice |

A `voice.json` in that folder describes a voice explicitly:

```json
{
  "engine": "matcha",
  "acousticModel": "model.onnx",
  "vocoder": "vocoder.onnx",
  "tokens": "tokens.txt",
  "lexicon": "lexicon.txt",
  "displayName": "Elena Matcha",
  "defaultSpeaker": 0
}
```

`engine` is `kokoro`, `matcha` or `vits`. Without `voice.json` the app works the
file names out for itself.

## Build from source

There is no Gradle project here on purpose: the whole build is
`aapt2` + `javac` + `d8` + `apksigner`, which makes it easy to run anywhere.

```bash
export ANDROID_SDK_ROOT=$HOME/android-sdk        # build-tools 34.0.0, platform android-34
export SHERPA_AAR_DIR=$HOME/sherpa-onnx-static    # unzipped sherpa-onnx-static-link-onnxruntime-2.0.4.aar
export KOTLIN_STDLIB_JAR=$HOME/kotlin-stdlib-1.9.24.jar
./build.sh
```

The AAR is the `static-link-onnxruntime` build of sherpa-onnx 2.0.4. The plain
AAR works too, it is just larger.

## Known limits

* A word in neither the voice's dictionary nor the custom words list is skipped
  rather than guessed, and a sentence made only of such words produces nothing.
  The app counts those sentences and says so when it finishes reading.
* Audio is played at the model's own level, peak around 0.2 and RMS around 0.04,
  with no extra gain, so nothing clips.
* Only `arm64-v8a` is packaged, which covers every phone made since about 2015.
* Sentence by sentence playback means the first sentence starts in about a
  second on a mid range phone, but a very long text takes a while to read
  through, because the model is int8 and runs on the CPU.

## Credits and licences

* sherpa-onnx: Apache 2.0, © k2-fsa contributors.
* Kokoro 82M: Apache 2.0, © hexgrad.
* App code: MIT, see LICENSE.
