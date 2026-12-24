# KhebbieKeys sentence correction — UX review

Scope: the sentence-correction feature added on top of FUTO Keyboard
(trigger → generation → chip → apply → next sentence). Not a review of FUTO's
keyboard itself.

## Plan

1. **Map the state machine.** Enumerate every state of the correction feature
   (idle, detecting, generating, chip visible, applied, error) and the events
   that move between them (keystroke, sentence end, model result, chip tap,
   long-press, focus change, cursor move).
2. **Reproduce the reported problems** on the emulator:
   - P1: two sentences typed in a row — only the first is analysed.
   - P2: the correction chip stays visible after starting a new sentence.
3. **Probe the edge cases** by reading the code paths and exercising them:
   - stale model results arriving after the user moved on
   - applying a correction while the text has moved on (`applySentenceCorrection`)
   - text state after applying (does typing keep working?)
   - double-space vs punctuation triggers, 3-word minimum, wrong-language text
   - discoverability of the chip, what it shows, dismiss/undo
   - latency and feedback while the model is working
4. **Write findings** with severity and a concrete recommendation each.
5. **Fix** the confirmed bugs, add regression tests (logic + model), rebuild,
   and re-run the scenarios on the emulator.

## Findings

### State machine

```
idle
 └─ sentence terminator (., !, ? or double-space) and >= 3 words
      → generating (no UI change; suggestions stay)
           ├─ result differs  → chip visible: "✓ <corrected sentence>"
           │       ├─ tap chip        → sentence replaced, chip removed
           │       ├─ user types on   → chip removed (new sentence started)
           │       └─ next sentence    → old chip removed, new check starts
           ├─ result same / OK → no chip (silent)
           └─ error → no chip (logged)
```

### Findings

| # | Severity | Finding | Status |
|---|---|---|---|
| F1 | High | **Chip hangs on after starting the next sentence.** The chip was only cleared when a new sentence finished or the model produced a new result, so it stayed visible while typing the whole next sentence. Fix: a chip is only valid while its sentence is still the text before the cursor (`CorrectionCore.isChipStillApplicable`); the first character typed past it clears it. | fixed |
| F2 | High | **Stale model results.** Results were shown without checking if the user had typed on or if a newer sentence check had started (serialised coroutine, so sentence 2's result waits behind sentence 1's). The old result popped up over the new text. Fix: generation counter + re-check `isChipStillApplicable` before showing a chip; stale results are dropped. This also explains "only the first sentence is analysed": the first chip guarding the strip makes a no-change second sentence look unanalysed. | fixed |
| F3 | Medium | **No feedback while generating.** On the phone it takes ~1.8 s (measured), on slow devices much longer; the suggestion strip gives no hint that a check is in flight, and a "no change" result is indistinguishable from "nothing happened". Recommend a subtle "checking…" state or a brief flash when done. | open |
| F4 | Medium | **No undo.** Tapping the chip replaces the sentence immediately; a wrong correction has to be undone by hand. Recommend a short-lived "Undo" chip after applying. | open |
| F5 | Medium | **Chip shows the whole corrected sentence without highlighting what changed.** Users cannot see why it thinks something is wrong (`✓ See you by the kunde.` next to almost identical text). Recommend highlighting the changed word(s) or showing `old → new`. | open |
| F6 | Low | **The ✓ icon reads as "applied"** although the chip is a proposal. Recommend plain text with a different accent or "↵" style affordance. | open |
| F7 | Low | **Two-word sentences are never checked** (`See you.`). Three words was chosen so an accidental double-space costs nothing, but punctuation-terminated sentences could safely allow two words. | open |
| F8 | Low | **Dismiss gesture is undiscoverable** (long-press the chip). Recommend a small ✕ or a swipe-up action. | open |
| F9 | Low | **Apply silently fails if the sentence is no longer in the last 600 chars** (cursor moved), the chip just disappears. Acceptable, worth a log/telemetry line. | open |
| F11 | High | **The chip area is far too small for a whole sentence.** The strip slot is ~700 px wide and one line high; `AutoFitText` scales the full corrected sentence horizontally to fit, so a long sentence becomes tiny and unreadable (observed with a 3-word sentence already using half the strip). Recommendation: stop showing the whole sentence — show only the change (`old → new`, e.g. `kundersrten → kunde`), or wrap to two lines, or allow horizontal scrolling/marquee. Changed-word-only also fixes F5 (no visible diff). | open |
| F10 | Low | **Unverified risk after apply:** in one emulator run the text before the applied sentence was lost while typing the next sentence. Not reproducible in a repeat of the same flow; keep an eye on RichInputConnection cache resync after `deleteTextBeforeCursor` + `commitText` + `send()`. | watch |

### Good behaviour to keep

- Never rewrites text silently: the correction is only a proposal in the strip.
- Works with both triggers (typed `.`/`!`/`?` and double-space, which FUTO converts to `. `).
- Dictionary hints + fallback mean an unknown word gets a dictionary guess even when the LLM returns the sentence unchanged.
- 1.8 s generation on the Pixel 8 Pro is short enough for a chip that appears after you finish a sentence.

### Test coverage added with the fixes

- `isChipStillApplicable` unit tests (at end, after trailing space, stale after typing on, stale after apply).
- Model test: second sentence typed after the first is extracted and corrected.
- Existing suites: 75 logic tests, 9 model sentence tests, 60-sentence corpus test.
