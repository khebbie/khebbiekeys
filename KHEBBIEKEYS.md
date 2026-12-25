# KhebbieKeys

A personal fork of FUTO Keyboard (`futo-org/android-keyboard`, source-available,
non-commercial licence — see `LICENSE.md`).

**Not a separate keyboard project.** The only reason for the name and
applicationId change (`dk.khebbie.khebbiekeys`) is so this fork can be installed
alongside the real FUTO Keyboard on the same phone — the FUTO app stays my daily
keyboard, and this build is for experimenting with sentence correction. It is
not an attempt to make my own keyboard app. FUTO Keyboard is the upstream and
does the actual work (keyboard, layouts, swipe, suggestions, dictionaries).

It adds a **sentence-level "did you mean" correction** for fat-finger typing:
when you finish a sentence (by typing `.`, `!`, `?` or by double-spacing, which
FUTO turns into `. `), a small local LLM looks at the sentence and offers a
correction chip in the suggestion strip. Tap the chip to replace the sentence.

## What was added on top of FUTO

| Piece | Where |
|---|---|
| JNI bridge to modern llama.cpp | `native/jni/khebbie_llm_jni.cpp`, `native/jni/CMakeLists.txt` |
| Modern llama.cpp (upstream clone) | `native/third_party/llama.cpp` (bootstrapped in `Bootstrap` below) |
| Kotlin LLM wrapper | `java/src/org/futo/inputmethod/latin/llm/KhebbieLlm.kt` |
| Sentence detection + prompt + state | `java/src/org/futo/inputmethod/latin/llm/SentenceCorrector.kt` |
| Hook after each committed event | `engine/general/GeneralIME.kt` (`onEventInternal`, `applySentenceCorrection`) |
| Chip in the suggestion strip | `uix/ActionBar.kt` (`CorrectionChip`), `uix/UixManager.kt` (`applyPendingCorrection`) |
| App id / name | `build.gradle` (`dk.khebbie.khebbiekeys`), `res/values/strings-appname.xml`, `translations/devbuild/*/strings-appname.xml` |

The sentence is detected from the editor text (~400 chars before the cursor)
when it ends in `[.!?]` followed only by whitespace and has at least 3 words.
The FUTO vendored `native/jni/src/ggml/llama.cpp` is a 2023 snapshot used for
FUTO's own 30 MB next-word model (`ml4_q6_k.gguf`) and cannot load current
instruct models, so a second, current llama.cpp is built as
`libkhebbie_llm.so`. Internal symbols are hidden and `-Bsymbolic` is used so
the two ggml copies cannot interpose on each other.

## Model

- Model: `Qwen3.5-0.8B-Q4_K_M.gguf` (533 MB, from `unsloth/Qwen3.5-0.8B-GGUF`).
- Must be called `khebbie_llm.gguf` and placed at either:
  - `/sdcard/Android/data/dk.khebbie.khebbiekeys.unstable/files/khebbie_llm.gguf` (external files dir), or
  - the app's internal `files/` dir.
- Without the file the feature is silently disabled.

Prompt: Qwen3.5 ChatML with an empty `</think>` block (thinking off) and a
few-shot system prompt ("Fix spelling mistakes and wrongly placed spaces…").
Greedy sampling (`llama_sampler_init_greedy`), max 32 new tokens.

## Build

```bash
# one-time: ndk 28.2.13676358, cmake 3.22.1, platform android-37.1, local.properties sdk.dir
./gradlew assembleUnstableDebug -Pandroid.injected.build.abi=arm64-v8a
# APK: build/intermediates/apk/unstable/debug/futo-keyboard-unstable-debug.apk
```

`native/third_party/llama.cpp` is a plain git clone (commit `532f04b`,
llama.cpp 1.2-dev). It is untracked by the outer repo — clone it with:

```bash
git clone --depth 1 https://github.com/ggml-org/llama.cpp.git native/third_party/llama.cpp
```

## Install / test

```bash
adb install -r -t build/intermediates/apk/unstable/debug/futo-keyboard-unstable-debug.apk
adb shell ime enable dk.khebbie.khebbiekeys.unstable/org.futo.inputmethod.latin.LatinIME
adb shell ime set    dk.khebbie.khebbiekeys.unstable/org.futo.inputmethod.latin.LatinIME
adb shell mkdir -p /sdcard/Android/data/dk.khebbie.khebbiekeys.unstable/files
adb push khebbie_llm.gguf /sdcard/Android/data/dk.khebbie.khebbiekeys.unstable/files/khebbie_llm.gguf
```

Type three or more words and double-space; after the model finishes, the
suggestion strip shows `✓ <corrected sentence>`. Tap it to replace the
sentence, long-press (or type anything) to dismiss.

If the keyboard does not appear after reinstalling, force-stop the app and
re-run `ime enable`/`ime set` (the system sometimes keeps a stale binding).

## Keyboard layout: Khebbie 9

The default Latin layout is now `khebbie9` (`java/assets/layouts/Default/khebbie9.yaml`),
based on the "Layout 3" design in `docs/keyboard-layout-ideas.html`:

- core QWERTY unchanged: `q w e r t y u i o p` / `a s d f g h j k l` / `z x c v b n m`
  (10/9/7 keys, every row stretches to full width so row 2 is ~11% wider and row 3 ~43% wider)
- bottom thumb row: `⇧ (1.7u)` · `L2 (1.7u)` · `space (2.3u, centered)` · `, . ! ? popup (1.1u)` ·
  `⌫ (1.2u)` · `↵ (Grow ~1.1u)` — no wide space bar, shift/backspace/enter live on the thumb row
  (custom widths sum to 0.88; enter is `Grow`, so float rounding cannot overflow the row)
- **L2** (alt page): numbers `1–0`, Danish `æ ø å`, US-International-Mac dead keys
  `´ ` ` ¨ ^ ~`, and `@ # = + / \ ( ) [ ] { }` (via long-press). Bottom row: `⇧ · L1 · space ·
  L3 · ⌫ · ↵` — the punctuation slot on L2 opens **L3**
- **L3** (reached only from L2): the remaining ASCII symbols missing from the main layers
  `$ % & * | < >`, plus `€ £ ° ± × ÷ √ π µ © ® – — … · • § ™ ¥ ¢`. Bottom row:
  `L1 · L2 · space · , . ! ? popup · ⌫ · ↵` (L1 returns to the letters, L2 goes back a layer)
- long-press **space** = language picker (stock FUTO behaviour); the currently selected language is
  passed to the sentence corrector as a prompt hint ("The keyboard is currently set to: Danish (da)")

## Suggestion-quality fixes over FUTO

- **ALL-CAPS dictionary entries are filtered from suggestions** when typing lowercase
  (`DictionaryFacilitatorImpl.filterAllCapsDictionarySuggestions`). Before this, typing `tik`
  offered/auto-corrected to `TIK` (an abbreviation) instead of `til`; now the strip shows
  `tip | til | "tik"` and space commits `til`.
- **The LLM corrector is conservative**: prompt says only fix clearly misspelled words and never
  change correctly spelled words, names or uppercase abbreviations; `CorrectionCore.guardCorrection`
  rejects any change to an all-caps token, any change to a word the dictionary considers valid
  (unless the word was flagged unknown), and any change whose replacement is not a dictionary word.
  Spacing fixes that change the word count (e.g. `ha r` -> `har`) are always kept.
- **Individual suggestions in the chip**: the correction is split into selectable changes
  (`CorrectionCore.sentenceChanges`): each changed word is its own chip item
  (`hre → here · mment → moment`); tapping one applies only that word and the item disappears;
  the chip is gone when no changes remain. Spacing fixes that change the word count are one
  whole-sentence item. The ✕ dismisses all.
- punctuation popup key: tap = comma, long-press = `. ! ? : ; ' " -`
- `mapping.yaml` puts `khebbie9` first for `da`, `en_US` and `en_GB`; existing subtypes using
  `nordic` / `qwerty` are migrated to `khebbie9` once on IME start
  (`Subtypes.migrateToKhebbieLayoutIfNecessary`)
- to go back to the stock layout, pick another layout in language settings or edit the subtype
  (`KeyboardLayoutSet=khebbie9` -> `qwerty` / `nordic`)

The layouts asset directory (`java/assets/layouts`) is vendored into this repo as normal files
(no longer a submodule) so layout changes are tracked here.

## UX review
See `docs/ux-review.md` for the state machine, findings and their status.

## Tests

```bash
tools/khebbiekeys-tests/run_tests.sh                    # all tests
tools/khebbiekeys-tests/run_tests.sh --tests "*CorrectionCoreTest"   # logic only, no model
```

- `tests/unit/src/.../CorrectionCoreTest.kt` — 71 pure JVM tests of the logic
  (sentence extraction, same-sentence filter, model output parsing, dictionary
  hints, prompt building, correction decisions). No Android, no model needed.
- `ModelSentenceTest.kt` — loads Qwen3.5-0.8B through the host runner
  (`tools/khebbiekeys-tests/llama_prompt_runner`) and checks real sentence
  corrections (English + Danish, hints, multi-sentence text).
- `SentenceCorpusTest.kt` — runs 60 sentences (50 fat-finger typos, 10 already
  correct) from `tools/khebbiekeys-tests/data/sentence_cases.tsv`, generated by
  `gen_sentence_cases.py` from 30 English + 20 Danish sentences using QWERTY /
  Danish-layout adjacency mutations; asserts >=50% typo fix rate and >=80%
  no-chip rate on clean sentences.

Model tests are skipped automatically when `/tmp/khebbie_llm.gguf` or the host
runner is missing.

## Verified on

- Emulator (x86_64, Android 16, 2 vCPU): end-to-end works, generation ~47 s
  for 10 chars (~0.5 s/token) because of the slow emulator.
- Pixel 8 Pro (arm64, Android 17): not yet installed (phone was not connected
  at build time).
