# Interactive Mode Master PRD v3.0 — implementation spec (iOS + Android)

Source: "FitnessLink Interactive Mode Master PRD v3.0", "Final Visual Mockup Companion v1.0" and the EMOM / Tabata / AMRAP
Visual Companions v1.0 (target 2027-01-15).
iOS is built first (`iOS-fitnesslink-fit` `d1899e6`, `InteractiveModePRDTests.swift` is the executable spec); Android ports
the same rules. This file is the shared contract — both apps MUST make the same decisions, show the same strings and give
the same cues for the same workout.

Precedence: iOS behaviour → PRD → companions. Where this file and `EMOM_PRD.md` differ, this file wins (block-complete line,
block completion screen, progress written live).

**Out of scope:** Playlist Mode is not touched. The companion that sends an interval block's "Log Metrics" to Playlist Mode is
wrong: it opens the logger inside Interactive Mode. Primary buttons keep the app's green; mockups are layout references. No
backend or SQL change. TV apps are separate.

## 1. Logging protection (IM-05 / IM-06)

Opening the logger never pauses or ends work, and nothing moves on underneath it.

| Clock | Reaches 0:00 with the logger open | When the logger closes |
|---|---|---|
| Timed set | holds at 0:00 (`isSetHeldAtZero`) | §2 expiry rule, once |
| Rest / preparation | holds at 0:00 (`isRestHeldAtZero`) | moves on once (waits for Resume when paused) |
| Interval phase | runner `holdsAtZero` → `isHeldAtZero` | next phase starts IN FULL from now |

"Logger open" = `showLogSheet` (set under the cursor) or `reviewLogTarget != null` (review / pending / metrics).

`loggerDoneTapped()` — Done:
1. for the active set: finish it. Entered numbers are saved; an untouched target is **not** written as a result.
   No-op on a set's first side, in a rest, in preparation, or when already completed.
2. for a target with `continues`: if another exercise waits, show it and return `true` (sheet stays up).
3. else return `false` (sheet closes).

After closing, the session moves on iff the set is completed and either it was waiting at zero, or Done was tapped on an
untimed set that had no outcome on arrival. Closing without Done never moves on. Editing an earlier set never moves on.

Helper line above Done (`logHelperText`); null when saving moves nothing (timer still running, earlier set, first side):

| What follows | Text |
|---|---|
| next set | `Save your set and begin Set 2 of 3` |
| next member | `Save your set and begin {exercise}` |
| rest | `Save your set and begin your 30-second rest` (≥ 120 s and whole minutes: `2-minute`) |
| next round, no rest | `Save your set and prepare for Round 2` |
| next exercise | `Save your set and prepare for the next exercise` |
| end | `Save your set and finish your workout` |
| pending log, more waiting | `Save your set and log {exercise}.` |
| pending log, last | `Save your set and return to rest.` |

The logger shows a rest bar (label, mm:ss, Pause / Resume) while it is open over a rest: `REST TIME REMAINING` (green), `REST ENDING SOON`
from 10 s (orange), `REST PAUSED` (orange, Resume filled).

## 2. Timed sets (IM-05-FR-001)

```
name = phaseDisplayName(phase).lowercase().lettersOnly
automatic = name contains any of warmup, mobility, flexibility, recovery, cooldown

at zero:
  logger open                                   → hold (§1)
  first side || automatic || set completed      → "Done", next
  else                                          → isAwaitingSetConfirmation, "Great work! Set N is complete." /
                                                  "Log your set or tap Next."
```
Running out is not completing: a waiting set stays `active` until Log Set → Done, or Next.

## 3. Transitions (engine)

- Sequential **rep** set, no rest between sides programmed → 5 s `betweenSides` rest (`sideSwitchAllowanceSeconds`; never
  stored). Timed sets keep their programmed switch time (0 → direct).
- Last member of a superset / circuit round, rounds left, no round rest, and not a Rest task → `prepare` (10 s) for the next
  round, not `step`. Preparation line then reads "Round N, …" and does not repeat the block structure.
- `skippingResolved`: members already skipped for a round are stepped over; an earned rest is kept.

## 4. Skip scopes (IM-07 / IM-08)

| Where | Menu |
|---|---|
| loose exercise | Skip Set · Skip Exercise |
| superset / circuit | Skip Set · Skip Exercise · Skip Round · Skip Group |
| Tabata / HIIT / EMOM | Skip Round · Skip Block |
| AMRAP | Skip Exercise (work only) · Skip Block |
| preparation of an interval block | Skip Block |
| rests, completion screens | nothing |

Skip Set, interval Skip Round and AMRAP Skip Exercise are immediate. The others ask: "{title}?" + message, `{title}` / Cancel.
The answer is ignored when the session has moved on (`token`).

- Skip Exercise in a group: this round and every later one. Skip Round: what is left of this round.
- The rest between rounds survives a skip; rests between sets / members do not. Completed work is always kept.

## 5. Interval blocks (IM-08)

### 5.1 Tabata / HIIT
- Final-round recovery and between-cycle rest are ONE phase: `betweenSetsRest = betweenSets + rest`.
  After the last cycle (or with no between-cycle rest) the plain final recovery runs: "FINAL RECOVERY".
- `skipRound()`: records the work interval skipped and goes to the next work; the last round of a cycle keeps the
  between-cycle rest; the last of the block finishes it.
- Work outcomes are written to progress as they finish. "Cycle" is the user-facing word for interval sets.

### 5.2 EMOM
- **Round Done** (rep targets) → rest of the interval. Outcomes are written live; a completed occurrence is never overwritten.
- Next with the round unconfirmed → `unconfirmed`; Skip Round → `skipped`. The last round finishes the block.
- A **timed** target "per side", both sides in one round: work is twice the target (20 s / side = 40 s), capped at the interval. The clock
  splits it like Tabata: right side first, left side from the midpoint. A rep target keeps "Both sides"; the user decides when to change.

### 5.3 AMRAP
- **Exercise Done** confirms the exercise on screen and brings the next; the clock never stops.
- A round counts only when every exercise of the pass was confirmed. A pass with a skip is not a round.
- Recorded: one completed set per confirmed pass; sets are added when there are more passes than planned. No reps, loads or
  scores are written. Ran out with 0 confirmations → incomplete, method `unconfirmed`.
- Previous steps back one exercise in the pass.

### 5.4 Completion screen (IM-08.13)
Finished or skipped, every block stops on a screen that never advances by itself.

| | Title | Line | Spoken |
|---|---|---|---|
| Tabata | Tabata Complete! | You crushed it! | Tabata complete! You crushed it! |
| EMOM | EMOM Complete! | Great work! You finished strong. | Great work! You finished strong. |
| AMRAP | AMRAP Complete! | Time's up! Great work! | Time's up! Great work! |
| HIIT | HIIT Complete! | Great work. You finished your HIIT block. | HIIT complete! Great work! |
| skipped / nothing performed | {mode} Skipped | That's okay. Everything you did is saved. | — |

**Log Metrics** (outlined; only when something was performed) opens the logger per performed exercise, showing only the performed
sets. **Continue Workout** / **Finish Workout** (filled). Confetti once, not when skipped or with reduced motion. When the last block
celebrated, the workout summary does not celebrate again.

## 6. Pending logs (IM-07.7 / .8)

During a rest between members or rounds, sets of this round completed but not logged. Never skipped ones.
Card above the transport: one → `Log Set N` + exercise; several → `Log Round N` + their names, comma separated.

## 7. Transport, panel, progress

| State | Buttons |
|---|---|
| preparing | Previous · Pause · Skip |
| resting | Previous · Pause · Skip Rest (`Start Now` between sides) |
| EMOM recovery | Previous · Pause · Next |
| first side of a rep set | Previous · Pause · Skip · Switch Sides; Log Set is shown dimmed and does nothing |
| AMRAP | Previous · Pause · Skip |
| interval | Previous · Pause · Skip · Next |
| working | Previous · Pause · Skip · Next (second line `No Log`, in a group `Log Later`, none when logged) |

- Previous is disabled where there is nothing before. Resume is the filled primary button.
- Panel: opens on each new set / phase, collapses after 10 s of work. Opened by hand it stays open for that set. Never collapses
  while logging, paused or waiting.
- Collapsed: `SET 2 OF 3` or `ROUND 1 OF 4`, time or target, side.
- Expanded: target without load (`10 REPS / SIDE`), `{weight} · Programmed` only when programmed, `Last Time` line, notes.
- Workout progress bar + % in the header from the first work on; hidden before.
- Rest shows what comes next with position (`Set 2 of 3`, `Round 2 of 4 · Left side`), target and programmed weight, over that
  exercise's video.

### Layout (Final Visual Mockup Companion v1.0)
- Top to bottom: header (Playlist, workout name over elapsed time, voice, menu), progress line, stage, panel, transport, primary button.
- Panels are dark, translucent and outlined. Primary actions are brand green; orange marks targets and work; the mockups' cyan is not used.
- Prepare and every rest fill the stage: title, countdown ring, and an outlined panel with what comes next. The ring shrinks to fit;
  when nothing fits, the stage scrolls. An interval block's introduction then puts a small ring beside the title.
- Interval introduction: mode pill, fact tiles, rest between cycles, the first exercise and `View All N Exercises`.
- Interval work: mode pill, exercise, position, time left in the block, and the work clock between `LEFT SIDE` / `RIGHT SIDE` when the clock
  splits the sides. Recoveries name themselves (`Rest Between Rounds`, `Rest Between Cycles`, `Final Recovery`, EMOM
  `Recover & Prepare for the Next Round`) and confirm with `Cycle N Complete` / `Final Round Complete`.
- Completion: one outlined card with a badge on its top edge.

## 8. Pause, edits, End Workout (IM-13 / IM-15)

- Only Resume (or Start Now) starts a paused session. Next, Previous and Skip while paused land frozen, in full, silently.
- Editing pauses. Edits apply to this session only (Quick Start: to the workout). Sets already done cannot be edited away.
- An answered call or lost audio pauses.
- End Workout pauses and asks: "End Workout?" / "Your completed exercises and logged performance will be saved. Any remaining
  exercises will not be marked as completed." → Continue Workout (stays paused) / End Workout. Summary: "Workout Ended" / "Your
  progress is saved", no celebration.

## 9. Checkpoint (IM-14)

One slot, device-local, key `interactive_session_checkpoint`:
`{sessionId, taskId, set, round, isLeftSide, stage(preparing|working|resting|block), elapsed, isAwaitingLog, remaining, total, interval,
activated}`. Remaining time is stored as seconds, never a date: time away earns nothing.

Saved at every transition, on pause, in background and on leaving. Cleared on completion, discard and finish request.
Restored once per view model, **paused**, without a second introduction. If recorded sets moved past it (Playlist), open paused on
the next set to do. Leaving from a completion screen comes back on what follows it.

## 10. Coaching (IM-10)

Categories, each with a switch under the master voice switch (`voice_category_<raw>`, default on):
`instructional`, `navigation`, `timing`, `motivational`, `form`. The Playlist hint has no category.

- Introduction once per session, on the first preparation. Start line when work begins ("One rep at a time…" only for reps).
- Recovery by length: ≤ 5 s nothing · 6–10 final 3 · ≥ 11 final 5 · ≥ 31 "Ten seconds remaining." · ≥ 60 encouragement at total−20 and
  "Up next: X." at 20. What comes next is named at the start for 6…59 s.
- Timed set: ≥ 31 s halfway and "Ten seconds remaining."; final three beep, spoken from 6 s up.
- Log reminder on the first two rep sets; a form tip (8–90 characters, library "tip" sections) once per exercise.
- Nothing is said while paused, and nothing is caught up. Optional lines give way to the logger and to other speech.

Haptics, ascending: selection · confirmation (Log Set / Round Done / Exercise Done) · transition · sideSwitch (2 pulses) ·
celebration (3 pulses, 140 ms). Within 250 ms the strongest wins. **Countdowns and warnings never vibrate.**

Speech takes the audio focus as ducking and releases it 1.2 s after the last word, so a countdown is one duck.
