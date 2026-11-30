# Master Workout Builder & Workout Experience PRD v1.0 — shared build contract (iOS + Android + backend)

Sources (read the relevant sections, they are authoritative for behavior and copy):
- PRD text (extracted): `/private/tmp/claude-501/-Users-quincywilliams--claude-spares-spare-pWcwSy/4ba742f5-c476-4052-8e16-8b9eb6d29fbf/scratchpad/prd/prd.txt`
- PRD PDF: `/Users/quincywilliams/Downloads/FitnessLink Master Workout Builder & Workout Expericnce Improvements PRD_v1.0_FULL.docx.pdf` (69 pp)
- Mock screens PDF (11 pp, read with page ranges): `/Users/quincywilliams/Downloads/New Workout Builder Mock Screens .pdf`
  p1 Create a Workout + focus sheet · p2 Workout Details (optional) + empty Build · p3 Add Phase sheet + collapsible phases
  p4 Add Exercise library · p5–6 expanded exercise programming card · p7 Group Exercises mode · p8 superset block
  p9 circuit block · p10 Select Interval Style · p11 Review Workout

Feature branch in all three repos: `feat/master-workout-prd`. Do NOT commit, push, or run EF migrations.
iOS is `/Users/quincywilliams/Repos/FitnessLink/iOS-fitnesslink-fit`, Android `/Users/quincywilliams/Repos/FitnessLink/droid-fitnesslink-fit`,
backend `/Users/quincywilliams/Repos/FitnessLink/fitnesslink-platform`.

## 0. Hard rules

- **Keep the existing color scheme for calls to action** (user instruction). Primary buttons = iOS `Color("FLPrimary")` /
  Android theme primary. Do NOT copy the mocks' purple "Review Full Workout" or cyan buttons. Superset = PurpleTheme,
  Circuit = OrangeTheme, Interval = BlueTheme stay as block/accent tints only. Android lint `checkHardcodedColors` fails
  on raw colors — use theme tokens.
- Not a rebuild: retain existing features (Generate with AI, image upload, equipment/anatomy tag editing, drag-and-drop,
  phase templates, fork-to-edit, EMOM editor, Universal Logging sheet, Interactive Mode).
- Terminology everywhere user-visible (PRD §4): Exercise (not Movement), Exercise Library, Add Exercise, Replace Exercise
  (not Swap), Instructions (programmed) vs Training Notes (personal), HIIT **Cycles** (not Sets), Rest Between
  Sets / Exercises / Rounds / Cycles (no "Passive Rest" label in the builder).
- Display strings (PRD §4.3): `3 sets · 10 reps · 30 lbs`, `2 sets · 30 sec`, `45 sec rest between sets`,
  `3 rounds · 12 reps per round`, `3 cycles`, levels `Beginner – Intermediate` (en dash, ONE icon, canonical order,
  first–last of the selected levels when >1).
- Both platforms must produce identical numbers/strings for the same workout.

## 1. New wire fields (all optional/nullable, backward compatible)

Backend adds them; clients send + decode them and must tolerate absence (old server drops unknown keys).

| Entity | Field (JSON camelCase) | Type | Meaning |
|---|---|---|---|
| Workout (create/update/read, list DTOs) | `trainingFocus` | string ≤ 64 | Training focus label ("Full Body", or a custom label). PUT: null = unchanged, "" = clear |
| WorkoutTask (+ input, + phase-template task) | `targetRpe` | int 1–10 | Target RPE (task level, used when sameAcrossSets) |
| WorkoutTask | `resistance` | decimal | Target equipment resistance setting |
| WorkoutTask | `intervalSequence` | string ≤ 16: `"alternate"` / `"sequential"` | Tabata/HIIT exercise sequencing on the LEAD. null = `alternate` |
| WorkoutTask | `programmedMetrics` | string ≤ 128, CSV of metric keys | Which target metrics the exercise card shows, in order. null = derive (see §3.2) |
| WorkoutTaskSetConfig (+ input) | `targetRpe` | int 1–10 | Per-set target RPE |
| WorkoutTaskSetConfig input | `distance`, `distanceUnit` | decimal / string | Already on the entity; now accepted on input too |

Existing fields reused: `speed`, `incline`, `distance`/`distanceUnit` (task), `intervalSeconds` (duration target),
`weightKg` (whole **lbs** despite the name), `restSeconds` (rest between sets), `roundRestSeconds` (rest between rounds
on a superset/circuit lead), `intervalSets` (Tabata/HIIT **cycles**), `intervalSetRestSeconds` (rest between cycles),
`instructions` (programmed Instructions).

Actual-performance fields (session logs: set RPE, speed, incline) are separate and unchanged — Target RPE is never
written into actual RPE and vice versa (PRD §28.3, §34.2).

Backend also seeds system phases (idempotent SQL) so the standard phase list exists for everyone:
Warm-Up, Strength, Exercises, Core, Conditioning, Cool Down, Mobility, Recovery. Clients must still work if a name is
missing as a system phase: reuse the user's own phase with that name, else create a user phase (existing
create-phase path).

## 2. Training focus (PRD §6)

Presets, in this order: Full Body, Upper Body, Lower Body, Push, Pull, Chest, Back, Shoulders, Arms, Quads, Glutes,
Posterior Chain, Core, Cardio, Mobility, Recovery, then "+ Custom Focus".
- Shared full-height slide-up selector "What Are We Training?" / "Select the primary focus of your workout.",
  2-column grid, single select, check on the selected chip, Custom Focus button (outlined), **Apply** primary button.
  Used by BOTH Workout Builder step 1 and Quick Start (replace Quick Start's current focus grid with this component,
  keeping Quick Start's start behavior).
- Custom focus: text prompt, max 40 chars, saved locally for future selection (iOS UserDefaults key
  `customTrainingFocuses`, Android SharedPreferences same key, JSON string array, most-recent first, max 20, dedupe
  case-insensitive) and shown after the presets. Also offer distinct non-preset `trainingFocus` values from the user's
  own workouts.
- Preserve selection when navigating back (TF-05). Workout name stays independent of focus (TF-07).
- Quick Start: initial title = `"<Focus> · <MMM d>"` (e.g. "Full Body · Nov 29"), renamable (QS-03).
- Stored on `Workout.trainingFocus` (and Quick Start keeps its local session focus too).

## 3. Universal Exercise Programming (PRD §10)

### 3.1 Metric keys (canonical order)
`reps` (reps), `weight` (lbs), `duration` (sec, mm:ss input), `distance` (mi/km, user unit), `rpe` (Target RPE 1–10
picker, label "Target RPE (Optional)"), `speed` (mph), `incline` (%), `resistance` (level).

### 3.2 Defaults / derivation when `programmedMetrics` is null
- Task has `usesDuration` → `duration`; else `reps`.
- Add `weight` if weight > 0 (or any set config weight > 0).
- Add `distance` if distance > 0; `speed`, `incline`, `resistance` if > 0; `rpe` if targetRpe (task or any set) present.
- Newly added exercise: heuristic by exercise equipment/name (cardio machine names like treadmill/bike/rower/elliptical →
  duration, distance; stretch/mobility → duration; equipment includes dumbbell/barbell/kettlebell/cable/machine → reps,
  weight; else reps). Reuse the existing Universal Logging metric-profile heuristic if it fits.
- "+ Add Metric" offers the keys not shown; each metric row can be removed (min 1 metric).
- Persist the shown list in `programmedMetrics` on save.

### 3.3 Exercise card (mock p5–6)
Collapsed: drag handle · thumbnail · name · summary line (`3 sets · 10 reps · 30 lbs`) · ⋯ menu · chevron.
Expanded: View Exercise History (opens existing exercise history component, read-only, programming untouched) ·
Quick Programming chips `3 × 5, 3 × 8, 3 × 10, 3 × 12, 4 × 8, 5 × 5` (timed exercise: `2 × 30s, 3 × 30s, 3 × 45s,
3 × 60s`) — a preset sets sets + primary target only, never weight/rest/instructions; highlight the chip that matches ·
Sets stepper · Target Metrics row (one field per shown metric) · + Add Metric · Edit Each Set Individually toggle (per-set
table rows: Set n + each metric) · Rest Between Sets chips `0s 15s 30s 45s 60s 90s 120s 180s Custom` · Instructions
(Optional) text. Done collapses. Inside a superset/circuit the card says "Target (Per Round)", "Edit Each Round
Individually", hides the sets stepper and rest (block-level), and shows "N rounds inherited from superset/circuit".

Summary formatter (shared, used by builder collapsed card, Review, Workout Information, Playlist):
- individual: `"{sets} sets · {primary}{ · weight}{ · RPE n}"`; duration primary = `30 sec` / `1 min 30 sec`
  (`< 60 → "N sec"`, exact minutes → `"N min"`); distance `1.5 mi`; when sets differ, use a range `8–12 reps` and
  `25–35 lbs`.
- grouped member: `"{reps} reps · {weight} lbs per round"` → simplified as `"10 reps · 30 lbs"` on cards and
  `"12 reps per round"` on Workout Information.
- rest line: `"{n} sec rest between sets"` (≥ 60 and multiple of 60 → `"1 min rest between sets"`); 0 → omit.
- singular forms: `1 set`, `1 round`, `1 cycle`, `1 rep`.

## 4. Phases (PRD §8)

- New workouts start with NO phases (WB-06, PH-01). Empty state card "Build Your Workout" + "Start Building" +
  Add Phase (mock p2 right).
- Add Phase sheet (mock p3 left): rows with icon, name, one-line description: Warm-Up "Prepare the body for physical
  activity.", Strength "Resistance-based training.", Exercises "General exercise programming.", Core "Core strength and
  stability training.", Conditioning "Cardiovascular and metabolic conditioning.", Cool Down "Gradual recovery following
  training.", Mobility "Improve movement capacity and range of motion.", Recovery "Recovery-focused activities.",
  then My Phases (user phases + existing phase templates section) and Custom Phase (create). Picking creates the phase
  and EXPANDS it (PH-03).
- Phase card (mock p3 right / p7): icon tile, name, "N exercises", chevron (expand/collapse; expanded by default,
  collapse never changes programming), ⋯ menu: Rename, Move Up / Move Down (reorder), Remove (plus retain existing
  Duplicate / Save as Template). Remove empty → no confirm. Remove populated → dialog "Remove <Phase>?" with
  **Move Items & Remove Phase** (pick destination phase via the Move to Phase sheet, preserve order) /
  **Remove Phase and Contents** (destructive) / Cancel.
- Persistent phase actions below items, always visible when expanded: Add Exercise, Add Rest (row 1), Superset,
  Circuit, Interval (row 2, tinted outlines) + Group Exercises (link icon) button in the phase header with caption
  "Create a superset, circuit, or interval".
- Phase icon/color mapping is shared across Builder, Quick Start, Workout Information, Playlist: Warm-Up flame/run,
  Strength dumbbell, Exercises list, Core target/abs, Conditioning loop/heart, Cool Down figure.cooldown/snowflake,
  Mobility figure.flexibility, Recovery leaf/lotus, custom = stack icon.

## 5. Grouping (PRD §11)

- Group Exercises toggles selection mode on that phase: header changes to "Select exercises to group / Choose 2 for a
  superset, 3+ for a circuit, or 1+ for an interval", rows get selection circles, bottom bar "N selected · Cancel" +
  Superset / Circuit / Interval buttons enabled ONLY when valid: superset exactly 2, circuit ≥ 3, interval ≥ 1.
- Structure-first (phase action Superset/Circuit/Interval) → Exercise Library with contextual instructions
  ("Select 2 exercises for your superset", "Select 3 or more exercises for your circuit") and a counter; Done enabled
  only at a valid count (superset exactly 2, max 2 selectable).
- On grouping: shared rounds = MAX of the exercises' set counts (no confirm screen); each member keeps its own
  metrics/instructions; per-set configs extended by copying the last set. Default rest between rounds 60 s.
- Block header: icon + SUPERSET/CIRCUIT label, Rounds − n + stepper, "Rest Between Rounds: 60 sec ⌄" (chips
  0/15/30/45/60/90/120/180/Custom), ⋯ menu (Ungroup Exercises, Move to Phase, Remove Superset/Circuit/Interval).
  Educational line: Superset "Perform both exercises back-to-back, then rest before repeating." Circuit "Perform all
  exercises in sequence, then rest before beginning the next round."
- Increasing rounds: every member gains rounds copying its last round. Decreasing rounds when a member has
  individually customized per-round targets in the rounds being removed → confirm "Remove customized rounds?".
- Ungroup: members become individual exercises in place, order preserved, sets = rounds, metrics/instructions kept,
  block rest NOT copied into rest-between-sets (keep their prior/zero), interval timing dropped.
- Removing an exercise from a block (PRD §11.10): superset → offer Replace Exercise or Ungroup; circuit going to 2 →
  offer Replace or Convert to Superset; circuit ≥ 4 → remove directly; last exercise of interval → Replace or Remove
  Interval.

## 6. Intervals (PRD §12–17)

Select Interval Style sheet (mock p10): EMOM / HIIT / Tabata / AMRAP cards with titles, subtitle and the educational
description (PRD §33.3 text), Continue (primary color).

Interval block: color-coded (Blue), header `INTERVAL · TABATA  12:00  Edit`, stat chips, members listed by default
(expandable exercise cards for per-exercise targets; NO metric editing inside the timing editor), educational line.
Member ⋯: Replace Exercise, Remove Exercise. Block ⋯: Ungroup Exercises, Move to Phase, Remove Interval.

### Tabata / HIIT storage (lead task)
`intervalWorkSeconds` = W, `intervalRestSeconds` = R, `rounds` = N = TOTAL work intervals per cycle,
`intervalSets` = C cycles, `intervalSetRestSeconds` = B (rest between cycles), `intervalSequence`.
Editor labels: HIIT "Work", "Rest Between Rounds", "Rounds per Cycle" (alternate) / "Rounds per Exercise" (sequential,
edits r and stores N = r × E), "Cycles", "Rest Between Cycles" (shown when C > 1), "Exercise Sequence" segmented
(only when E ≥ 2): **Alternate Exercises** "Alternate after each work interval." / **One Exercise at a Time**
"Complete assigned rounds before changing exercises.", Total Duration (live), "N total work intervals".
Tabata defaults W 20, R 10, N 8, C 1, B 60.

Durations (PRD §13.3, §14.3) — Tabata now INCLUDES the final rest of each cycle:
- Tabata `T = (W + R)·N·C + B·(C − 1)` → 1 cycle 4:00; 2 cycles B 60 → 9:00; 3 cycles → 14:00.
- HIIT `T = W·N·C + R·(N − 1)·C + B·(C − 1)` → W30 R15 N3 C3 B60 → 8:00.
Sequence (restarts at the first exercise every cycle, PRD §15.4), round index i = 0..N−1 within a cycle:
- alternate: exercise `i % E`.
- sequential: exercise k gets `base = N / E` intervals, the first `N % E` exercises get +1; intervals are consecutive.
Uneven distribution (N % E ≠ 0, alternate) or sequential with N not a multiple of E: info banner (never blocks save):
"Uneven exercise distribution: Squat 3 intervals, Push-Up 2 intervals." + one-tap buttons
"Use {down} rounds" / "Use {up} rounds" (nearest multiples of E, down ≥ E). Even → "Even exercise distribution".
Sequence preview: "Cycle 1 · Repeated at the beginning of each cycle", chips `A R1`, `B R2` …, per-exercise
counts "Squat · 8 intervals". Tabata description when customized: "Modified Tabata protocol. Traditional Tabata uses
8 rounds of 20 sec work and 10 sec recovery."
Execution (Interactive runner) must follow the same sequence + cycle-restart; Tabata cycle ends with its rest R
before the between-cycle rest B.

### EMOM — unchanged (already built per `docs/parity/EMOM_PRD.md`); just make sure the layout matches PRD §16.5
(Duration / Interval / Rounds / Cycles chips; Cycles hidden for one exercise).
### AMRAP — total duration only; members listed; progress = 1 unit for the whole block.

## 7. Rest (PRD §18)
Shared rest component: title by context (Rest Between Sets / Exercises / Rounds / Cycles), big value (1:00), chips
0 sec 15 30 45 60 90 120 180 + Custom (mm:ss), helper line ("Recovery between exercises or training blocks.").
Standalone rest card label "Rest Between Exercises" + duration, ⋯: Move to Phase, Remove Rest; tap to edit.

## 8. Organization (PRD §19)
- Keep long-press drag within a phase (exercises, blocks, rest); reorder exercises inside a block.
- No cross-phase drag; use ⋯ → Move to Phase: slide-up selector listing the workout's phases (current one disabled);
  after moving, expand destination + toast "Moved to <Phase>".
- Menus: exercise: Replace Exercise, Move to Phase, Remove Exercise · member in block: Replace Exercise, Remove Exercise
  · superset/circuit/interval: Ungroup Exercises, Move to Phase, Remove <Type> · rest: Move to Phase, Remove Rest ·
  phase: Rename, Move Up/Down, Remove (+ existing Duplicate / Save as Template).
- Replace Exercise keeps position, sets/rounds and the targets of metric keys the new exercise also uses; it CLEARS
  Instructions (exercise-specific, PRD §19.5). History is per exercise and never transfers.

## 9. Creation flow & saving (PRD §5, §7, §20, §21) — mock p1–p3, p7, p11
Header for steps: ✕ close, "Create a Workout", "Step n of 4" + percentage + progress bar (25 / 50 / 75 / 100).
1. **Create a Workout**: dumbbell icon, title, subtitle "Build a custom workout tailored to your goals, equipment and
   training style.", Workout Name field, Training Focus row (opens focus sheet; shows selection), Generate with AI row
   (existing generator), Next (enabled when name non-empty; focus optional).
2. **Workout Details (Optional)** — "Add more details to your workout or skip to start building.": Add Workout Image,
   Estimated Time chips 15/30/45/60/90 + Custom min, Training Level multi-select (Beginner, Intermediate, Specialized,
   Advanced), Location chips (Gym, Home, Outdoors, Track, Studio, Pool), Equipment / Muscles Worked (existing tag
   editors, auto-populated from exercises), Description. Buttons Back · Skip · Next.
3. **Build**: summary card (thumb, name, chips time/level/location/equipment/focus, "Edit Details" opens step-2 content
   as a sheet), phases, Add Phase, bottom **Review Full Workout** (primary color), Save in the top-right is available
   from step 3 on.
4. **Review Workout**: ‹ back, "Review Workout", Save (top-right); cover image with Edit Cover, name + Edit Details,
   time/level/location line, description, Workout Details cards (Anatomy, Equipment → existing tag editors), Workout
   Structure with the SAME fully editable phase/item components as step 3 (all phases expanded), Add Phase, and
   **Save & Close** at the bottom. The same in-memory draft is shared with step 3 (no reload).
- Editing an existing workout skips steps 1–2 (SAVE-11) and opens step 3 with the header "Edit Workout" (no step
  counter); Review is still available.
- Save rules (PRD §21.2): requires a name and ≥ 1 exercise; otherwise show "Add a workout name to save." /
  "Add at least one exercise to save." Optional fields never block. Component rules still apply (superset = 2…).
- Save = persist, stay; Save & Close = persist then open Workout Information (existing hand-off). On failure keep the
  draft, show error with **Retry** (SAVE-07/08). Never show success before persistence succeeds.
- Close (✕/back from step 1 or the builder) with unsaved changes → "Unsaved Changes" / "You have unsaved changes to
  your workout. Would you like to save your progress before leaving?" with **Save & Close**, **Continue Editing**,
  **Discard Changes** (discard = revert to last saved; never deletes a saved workout).
- Editing updates in place (no duplicates).

## 10. Workout Information (PRD §22)
Keep the dark layout and existing actions (Share, Edit, Delete, Add to Calendar, Start Now). Changes:
`Beginner – Intermediate` with one icon; meta line `50 min · 15 exercises · Home`; descriptive summaries (§3.3) and
context rest labels; training block educational descriptions; Instructions shown (expandable); expandable per-set
details when set targets differ; phases collapsible, expanded by default; Workout Structure summary rows
(phase → "6 exercises · 2 sets each" / "3 supersets" / "8-minute HIIT") scroll to the phase and expand it;
cover image scrolls away naturally and a compact header (name + back/share/edit/delete) appears; Delete asks for
confirmation.

## 11. Execution (PRD §23–32)
Progress units (PRD §26.3): individual exercise = 1 per set; superset/circuit = 1 per exercise entry per round;
Tabata/HIIT = 1 per work interval (N × C per block); EMOM = 1 per round; AMRAP = 1 for the whole block; rest = 0.
Progress = completed / current total (session adds/removes change the denominator; may decrease).
Playlist Mode: no cover image, header = name, "Workout in Progress", elapsed timer, progress bar with %, labeled
"Switch to Interactive Mode" (existing icon), pinned while scrolling. CURRENT EXERCISE / UP NEXT badges: current = last
exercise the user logged/selected that still has incomplete entries; up next = first incomplete exercise in workout
order excluding current; never auto-scroll; out-of-order selection allowed; when all done, no Up Next.
Logging helper text `↑ Tap here to log metrics` (Quick Start + Playlist). Completed entries teal check.
Contextual menu (Playlist): Replace Exercise (only when nothing performed; unconfirmed user-entered metrics → warn),
Add Exercise After, Add Exercise After Block, Remove Exercise (protect logged data). Remove "Edit Sets & Time".
Finish: disabled until ≥ 1 completed activity; unconfirmed user-entered entries → "You Have Unconfirmed Sets / Rounds /
Entries" with Review … / Finish Without Completing (reuse existing Universal Logging finish alert; adjust titles).
Workout Complete messaging must not claim full completion for partial workouts.
Home: "Workout Paused"/"Workout in Progress" resume card with name, elapsed time, progress %, Resume Workout.
Quick Start reusable workout: superset/circuit programmed rounds = highest completed round count (QSR-05); history
keeps actual partial rounds.

## 12. Foundation API (built first, used by every feature area)

| Concern | iOS (Swift) | Android (Kotlin) |
|---|---|---|
| new fields | `Workout.trainingFocus: String` · `WorkoutTask.targetRpe: Int?`, `.resistance: Double?`, `.intervalSequence: IntervalSequence?`, `.programmedMetrics: [ProgramMetric]?` · `TaskSetConfig.targetRpe: Int?` (+ wire DTOs, Codable cache) | same names on the Kotlin models, Gson DTOs and the SQLite cache |
| metric keys | `enum ProgramMetric: String, CaseIterable` (reps, weight, duration, distance, rpe, speed, incline, resistance) + `ProgramMetrics.resolved(for: WorkoutTask) -> [ProgramMetric]` + `ProgramMetrics.defaults(forExerciseNamed:equipment:)` | `enum class ProgramMetric(val key)` + `ProgramMetrics.resolved(task)` / `defaults(name, equipment)` |
| sequencing | `enum IntervalSequence: String { alternate, sequential }` · `IntervalSequencer.order(exerciseCount:roundsPerCycle:sequence:) -> [Int]` · `.distribution(...) -> [Int]` · `.adjustments(exerciseCount:rounds:) -> [Int]` | `IntervalSequencer.order/distribution/adjustments` |
| durations | `IntervalMath` Tabata includes the final rest per cycle (formula §6) | same |
| copy | `ProgrammingSummary.exercise(_:)`, `.groupMember(_:)`, `.restBetweenSets(_:)`, `.duration(_:)`, `.levels(_:)` (Beginner – Intermediate), `.blockSubtitle(row)` ("4 rounds · 60 sec rest between rounds"), `.blockDescription(kind)` | `ProgrammingSummary` object, same functions |
| focus | `TrainingFocusCatalog.presets`, `.customFocuses()`, `.addCustom(_:)` | `TrainingFocusCatalog` |
| phases | `PhaseCatalog.standard: [PhaseCatalog.Entry]` (name, description, icon, tint) + `PhaseCatalog.icon(forPhaseNamed:)` | `PhaseCatalog` |
| progress | `WorkoutProgressUnits` (execution area builds it) | same |

## 13. Backend status (built 2026-11-29, branch feat/master-workout-prd, NOT deployed, SQL NOT applied)
JSON: `trainingFocus` (workout create/update/read/list), `targetRpe` `resistance` `intervalSequence` `programmedMetrics`
(task + template task), `targetRpe` `distance` `distanceUnit` on `setConfigs[]`. Reads always include them (null when
unset). Server normalizes `intervalSequence` / `programmedMetrics` to lowercase. 400s: "task TargetRpe must be between
1 and 10", "set {n} TargetRpe must be between 1 and 10", "task IntervalSequence must be one of alternate, sequential",
"task ProgrammedMetrics contains unknown metric ...", "TrainingFocus must be at most 64 characters".
System phase seed adds Strength, Core, Conditioning, Mobility, Recovery; prod's warm-up phase stays named **"Warmup"**
and cool-down "Cool Down" — map by `PhaseCatalog.key` (letters only, lowercase) so "Warmup" = Warm-Up row.
Until the server deploys, old servers drop the new keys; clients keep the values in their local cache.

## 14. iOS foundation (done) — `FitnessLink/Models/WorkoutProgramming.swift`
`ProgramMetric`, `ProgramMetrics.resolved/defaults`, `IntervalSequence`, `IntervalSequencer.order/distribution/
isEven/adjustments/distributionText/letter`, `ProgrammingSummary.duration/clock/plural/restBetweenSets/
restBetweenRounds/restBetweenCycles/levels/metricFragments/exercise/groupMember/groupMemberPerRound/blockKind/
blockDescription/blockSubtitle/RestContext/restPresets`, `TrainingFocusCatalog.presets/customFocuses/addCustom/
customOptions/quickStartTitle`, `PhaseCatalog.standard/key/entry/icon/tint`. Model fields + DTO wiring done;
`IntervalMath` Tabata now keeps the final rest per cycle (runner + its tests still need updating — execution area).
WorkoutEditorViewModel shared state: `collapsedPhaseIds`, `groupingPhaseIndex`, `moveToPhaseContext`
(`MoveToPhaseContext`), `toastMessage`, `lastSavedWorkout`, `exerciseHistoryContext` (`ExerciseHistoryContext`).
Stub to replace: `Views/Workouts/Builder/GroupingControls.swift` (`GroupExercisesHeaderButton`, `GroupSelectionBar`).
