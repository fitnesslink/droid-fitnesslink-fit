# Goals & Progress Tools Master PRD 2.0 — implementation contract (iOS ↔ Android)

Source: "FitnessLink Goals & Progress Tools Master PRD 2.0" (23 Nov 2026, target launch 15 Jan 2027).
v2.0 keeps every category flow, metric and calculation from v1 (already built on both
platforms) **unchanged**. Only the items marked NEW / MODIFIED / BUG FIX are in scope:

| PRD id | What |
|---|---|
| GSP-01..04 | Supporting-habit steps in goal setup, review section, confirmation count, Supporting Habits on goal detail, Edit Goal reminder schedule + habits |
| HOME-GOAL-01 | Unlimited independently pinned goals; Home shows every pinned goal |
| HAB-01..06 | Supporting habit catalog, per-goal configuration, reminders (≤6 times/day), completion + streaks, associations + Manage Habits, orphan/duplicate fixes |
| GOAL-REM-01 | Primary-goal reminder: one time + Daily / Mon–Fri / Weekends / Custom weekdays (custom expands inline, ≥1 day) |
| HOME-HAB-01..03 | Today's Habits shows only scheduled + Show-on-Home habits; See All → new All Habits view (not Goals); My Goals See All → Goals |

Both apps must store and read the **same JSON**, because the goal config syncs through the
server and a user can switch devices.

---

## 1. Data model (no new server tables)

### 1.1 Goal config — `GoalConfig.supportingHabits`

The habit↔goal association lives in the goal's existing `config` JSON (server column
`Goal.Config`, opaque string). New optional key:

```jsonc
"supportingHabits": [            // absent/null = goal predates v2 (see 1.4 legacy links)
  {
    "habitId": "5f0c…",          // lowercase uuid of the Habit row
    "catalogKey": "log_meals",   // null for a custom habit
    "weekdays": [1,2,3,4,5,6,7], // 1 = Sunday … 7 = Saturday; never empty; sorted
    "remindersEnabled": true,
    "reminderTimes": [ {"hour": 9, "minute": 0}, {"hour": 12, "minute": 30} ], // ≤ 6, sorted, de-duplicated
    "stopRemindersAfterCompletion": true,
    "showOnHome": true,
    "addedAt": "2026-12-05T14:00:00Z"   // ISO-8601
  }
]
```

Encode with sorted keys / ISO-8601 dates like the rest of GoalConfig. Decoders must tolerate
missing keys (defaults: weekdays all 7, remindersEnabled false, reminderTimes [],
stopRemindersAfterCompletion true, showOnHome true).

Primary-goal reminder is the existing `GoalConfig.reminder` = `{enabled, hour, minute, weekdays}`
(weekdays null/empty = every day). Unchanged shape.

### 1.2 Habit row (existing `Habit` entity / `/core/api/v1/habits`)

One row per **habit identity**. Fields used:
- `id` client-minted lowercase uuid (create is idempotent server-side on id).
- `title`, `description` — catalog text or the user's custom name.
- `habitType` — `ActionBased` for every v2 habit (`Nutrition` for log_meals / water_goal /
  protein_target / fruits_veg / plan_meals / limit_sugary).
- `autoCompleteSource` — catalog auto source (§3) or null.
- `goalId` — the goal the habit was **first** created for (informational only; the association
  authority is the goal config).
- `frequencyType`/`frequencyDays` — informational mirror; not read for scheduling.

**Identity de-duplication (HAB-05/06):** before creating a habit for a goal, look for an
existing habit (any, including orphans) whose normalized title matches
(`trim`, lowercase, collapse internal whitespace). If found, link that habit instead of
creating a new one. A re-linked orphan keeps its completion history.

### 1.3 Completion record (existing `HabitLog`)

Exactly **one log per habit per local calendar day**:
`idempotencyKey = "<habitId>:<yyyy-MM-dd>"` (local day). Manual check → insert
(`completionType = "Manual"`). Uncheck → delete that day's log locally and
`DELETE /core/api/v1/habits/{id}/logs/{yyyy-MM-dd}`. Auto completion (§3) inserts
`completionType = "Auto"`. Inserting when a log for that key already exists is a no-op
(locally and server-side — the server now de-dupes on `(habitId, idempotencyKey)`).

### 1.4 Effective associations (read model)

For every existing (not deleted) goal G:
- If `G.settings.supportingHabits != null` → those links.
- Else (legacy) → derived links for habits whose `goalId == G.id`:
  `weekdays` from `habit.frequencyDays` if non-empty else all 7, no reminders, showOnHome true,
  catalogKey null. When any v2 write touches G's links, **materialize** the derived list into
  the config first, then apply the change.

A link is **active** when its goal's status is `Active`. Paused / Completed / Archived goals'
links don't schedule, don't remind, and don't appear on Today lists (they still show on that
goal's detail/Manage screen).

A habit is:
- **scheduled on day D** if any active link has `weekday(D)` in `weekdays`;
- **on Home on day D** if any active link scheduled on D has `showOnHome`;
- **orphaned** if no existing goal (any status) links it. Orphans are never scheduled, never
  remind, and appear only in Manage → "Unlinked habits" for review/removal (HAB-06). **Never
  auto-delete orphans** (remove the old `purgeOrphanedHabits` sweep and the goal-delete
  cascade).

### 1.5 Goal delete / pause
- Delete goal → delete goal only. Its habits lose that link; habits with no remaining link become
  orphans (history kept). Reschedule habit reminders.
- Pause/complete/archive → its links become inactive (reschedule reminders).

---

## 2. Supporting-habit catalog (HAB-01)

4–6 per category, shown in this order. Lose Weight labels are the signed-off mockup labels;
the other five lists are **drafts pending product sign-off** — keep keys stable.

| key | title | description | icon (SF / Material) | auto source | inherited target |
|---|---|---|---|---|---|
| log_meals | Log Your Meals | Track your meals to stay consistent with your plan. | fork.knife / Restaurant | FoodLog | — |
| water_goal | Meet Your Water Goal | Stay hydrated to support your metabolism and energy. | drop / WaterDrop | Water | hydration goal ("Your hydration target: 80 fl oz daily") |
| daily_steps | Increase Daily Steps | Be more active and burn more calories throughout the day. | figure.walk / DirectionsWalk | — | — |
| strength_train | Strength Train Consistently | Build muscle, boost metabolism, and improve body composition. | dumbbell / FitnessCenter | Workout | — |
| improve_sleep | Improve Sleep | Get quality rest to support recovery, hormones, and weight management. | moon.zzz / Bedtime | — | — |
| manage_stress | Manage Stress | Reduce stress to support hormonal balance and overall progress. | leaf / Spa | — | — |
| protein_target | Hit Your Protein Target | Fuel muscle repair and growth with enough protein. | fork.knife.circle / EggAlt | Protein | nutrition protein target ("Your protein target: 150 g daily") |
| warm_up | Warm Up Before Training | Prepare your body to train safely and perform better. | flame / LocalFireDepartment | — | — |
| mobility | Stretch or Mobility Work | Loosen up to recover faster and move better. | figure.flexibility / SelfImprovement | — | — |
| consistent_bedtime | Keep a Consistent Bedtime | Go to bed at the same time to steady your sleep rhythm. | bed.double / Hotel | — | — |
| no_screens | No Screens Before Bed | Power down 30 minutes before bed to wind down. | iphone.slash / PhonelinkOff | — | — |
| limit_caffeine | Limit Late Caffeine | Skip afternoon caffeine to protect your sleep. | cup.and.saucer / Coffee | — | — |
| meditate | 5-Minute Meditation | Take a few quiet minutes to reset and recover. | figure.mind.and.body / SelfImprovement | — | — |
| fruits_veg | Eat Fruits and Vegetables | Add produce to your meals for fiber and nutrients. | carrot / Eco | — | — |
| plan_meals | Plan Your Meals Ahead | Decide what you'll eat so healthy choices are easy. | calendar / EventNote | — | — |
| limit_sugary | Limit Sugary Drinks | Swap soda and juice for water or unsweetened drinks. | takeoutbag.and.cup.and.straw / LocalDrink | — | — |
| schedule_workouts | Schedule Your Workouts | Put workouts on your calendar so they happen. | calendar.badge.plus / EditCalendar | — | — |
| daily_checkin | Daily Check-In | Take a moment each day to review your progress. | square.and.pencil / EditNote | — | — |

Per category (`GoalType` → keys, in order):
- BodyComposition (Lose Weight): log_meals, water_goal, daily_steps, strength_train, improve_sleep, manage_stress
- Performance (Get Stronger): strength_train, protein_target, improve_sleep, warm_up, mobility, water_goal
- RecoveryWellness (Sleep & Recover): consistent_bedtime, no_screens, limit_caffeine, meditate, mobility, manage_stress
- Nutrition (Eat Better): log_meals, water_goal, protein_target, fruits_veg, plan_meals, limit_sugary
- Consistency (Build a Routine): schedule_workouts, strength_train, mobility, daily_steps, improve_sleep, water_goal
- Custom: daily_checkin, water_goal, improve_sleep, manage_stress, daily_steps, log_meals

Nothing is pre-selected (HAB-01). Inherited targets are **displayed, never asked for** (HAB-02).
Custom supporting habit: name required (1–40 chars after trim), optional description, manual
completion only, no target.

---

## 3. Auto completion (HAB-04)

When building a Today list, for each scheduled habit with an `autoCompleteSource` and no log
today, insert an Auto log if a qualifying record exists today:
- `FoodLog` — ≥ 1 food entry today.
- `Water` — today's water total ≥ hydration daily goal (goal > 0).
- `Workout` — ≥ 1 completed workout session today.
- `Protein` — today's protein ≥ nutrition protein target (target > 0).

An Auto-completed row shows the check but cannot be unchecked (it would re-complete); show
"Completed from your food log" / "…water log" / "…workout" / "…protein" as the subtitle.
Habit completion **never** writes goal metric data (HAB-04 / QA-NEW-18).

## 4. Streak (HAB-04)

Computed from logs, not stored:
```
streak = 0; day = today
if scheduled(today):  if completed(today) streak += 1   // pending today never breaks
day = yesterday
while day >= startDay(habit.createdAt) and within 400 days:
    if scheduled(day): if completed(day) streak += 1 else break
    day -= 1
```
`scheduled` uses the habit's **current** active-link weekday union (all 7 if it has no active
links but is being displayed). Completions on unscheduled days neither add nor break.
Flame shows when streak > 0: "4-day streak" (detail/manage), compact flame + number (lists).

## 5. Daily summary

Home: "X of Y done" + percent bar, over the unique habits shown on Home today.
All Habits: ring with percent + "X of Y habits complete", over all habits scheduled today.
A habit linked to several goals appears **once** and counts **once** (QA-NEW-14).

## 6. Reminders

### 6.1 Primary goal (GOAL-REM-01)
UI: "Remind me" toggle; Schedule chips **Daily | Mon – Fri | Weekends | Custom**; Custom
expands a weekday chip row inline (S M T W T F S); ≥ 1 day required when enabled (disable
Save/Continue otherwise); one Time row; caption "You'll get a reminder daily at 9:00 AM." /
"…Mon – Fri at 7:00 PM." / "…Weekends at …" / "…on Mon, Wed, Fri at …".
Mapping: Daily = weekdays null; Mon–Fri = [2,3,4,5,6]; Weekends = [1,7]; Custom = any other
non-empty set. Shown in setup (existing reminder step) **and** Edit Goal.

### 6.2 Habit reminders (HAB-03)
Per link: Remind me toggle (default **off**; turning on adds 9:00 AM if empty and requests
notification permission), time chips with presets **Morning 9:00 AM / Midday 12:30 PM /
Evening 6:00 PM** (label the chip with the preset name when it matches, else "Custom"),
"× " remove, "+ Add Time (up to 6)" (hidden at 6), "Stop reminders when completed" toggle,
"Show on Home" toggle (default on). Times share the link's weekdays.

Scheduling: rolling window. Remove every pending `habit-reminder-*` request, then for the
next 7 local days compute, per habit, the de-duplicated union of reminder times from its
active links scheduled that day with remindersEnabled; skip times in the past; skip today's
times when the habit is completed today and every link contributing that time has
stopRemindersAfterCompletion. Send nothing on unscheduled days, for orphans, or when
notification permission isn't granted. iOS caps habit requests at the 40 soonest (64 pending
limit); Android may schedule all. Re-run on app launch/foreground, after any check/uncheck,
link edit, goal status change or delete. Notification: title = habit title, body =
"Supports your <goal title> goal." (first active link's goal), deep link → All Habits.

---

## 7. Screens

All in the existing dark/teal design system; primary buttons stay FLPrimary.

1. **Setup flow — "Supporting Habits"** (after the tracking/reminder step, before Review).
   Title "Add supporting habits"; body "Choose habits that complement your goal and help you
   stay consistent. This is optional, and you can always add or change them later."; "Your
   goal: <title>" card; catalog rows (icon, title, description, check circle); "+ Create a
   custom habit" row (inline name field); footer ⓘ "You can set specific schedules and
   additional reminders for each habit on the next step."; Continue always enabled (zero is fine).
2. **"Configure Habit i of N"** — one page per selected habit: header (icon, title,
   description), "Supports your goal: <title>", inherited-target banner when applicable,
   Frequency chips + inline weekdays, Reminders (optional) block, Stop reminders when
   completed, Show on Home. Progress bar counts these pages.
3. **Review** — add a "Supporting Habits" section: each row "<title> · <schedule label> ·
   <N reminders | No reminders> · <Shown on Home | Hidden from Home>". Pin toggle copy:
   "Pin to My Goals on Home" / "Show this goal in My Goals on Home. You can pin multiple goals."
4. **Goal created** — existing design + when habits > 0: "<N> supporting habit(s) added" with
   names (omit entirely when 0).
5. **Goal detail** — "SUPPORTING HABITS (N)" section **below Recent Entries**: rows with icon,
   title, "<schedule> · <N reminders>", flame streak, check circle (if scheduled today, else
   "Not scheduled today"), → habit detail; header action "Manage Habits"; when empty:
   "Add Supporting Habit" button. Overflow/edit includes the reminder schedule (6.1).
6. **Manage Habits (per goal)** — goal header card; one card per linked habit: title,
   "<schedule> · <N reminders>", streak, rows Schedule › (frequency editor), Reminders ›
   (reminder editor), Show on Home toggle, "Remove from This Goal" (destructive). Confirm
   dialog: "Remove "<habit>" from This Goal?" / "This will remove the habit and its reminders
   from your <goal> goal." / ⓘ "If this habit is linked to other goals, it will remain there
   with its existing settings. Your habit history will be preserved." / [Remove from This Goal]
   [Cancel]. Footer ⓘ "Removing a habit will unlink it from your <goal> goal and delete its
   settings for this goal only. …". Toolbar "+" → add flow (catalog minus already-linked +
   custom → configure → save). No enable/disable toggle beside the name.
7. **All Habits** (Home → Today's Habits → See All): back, title "Today's Habits", "Manage"
   action, current date row, summary ring card, "Your Habits (N)" list of every habit
   scheduled today (incl. hidden-from-Home), check/uncheck, streak flame, footer ⓘ "Check off
   habits as you complete them. Streaks build with daily consistency." Empty: "No habits
   scheduled today."
8. **Manage (all habits)** — every linked habit once, with its goal(s) listed ("Lose Weight ·
   Eat Better"), tapping a goal opens that goal's Manage Habits. Section "Unlinked habits" for
   orphans: "Not linked to any goal. History is kept until you remove it." + Remove (confirm,
   then delete habit + its logs locally and on the server).
9. **Home** — My Goals: every pinned goal with status Active/Paused (existing card),
   compact pin/create prompt when none; See All → Goals. Today's Habits: unique habits
   scheduled today with Show on Home; hidden when none; See All → All Habits; footer summary.
10. **Pinning** — pin/unpin on goal detail never affects other goals; unpin never deletes.

---

## 8. Backend (fitnesslink-platform, no SQL)
- Pin: create/update/`PUT /goals/{id}/pin` no longer unpin other goals.
- `POST /habits` idempotent on client id (returns 201 with the existing id).
- `PUT /habits/{id}` also applies frequencyType/frequencyDays/anchorBehavior/targetValue/
  targetUnit/estimatedMinutes; owner-scoped.
- `DELETE /habits/{id}` owner-scoped; deletes the habit's logs too.
- `POST /habits/{id}/log` owner-scoped; if a log with the same `(habitId, idempotencyKey)`
  exists, returns it (201, same id) instead of inserting.
- **New** `DELETE /habits/{id}/logs/{day}` (day = yyyy-MM-dd) — deletes logs whose
  idempotencyKey is `"<id>:<day>"`; 204 (also when none).
- **New** `GET /habits/logs?since=yyyy-MM-dd` — the caller's logs since that day (default 120
  days), `HabitLogDto[]`, for restoring history/streaks on a fresh install.

Until the backend deploys: pins from the server still unpin siblings on refresh, log DELETE
404s (treat 404 as done), `GET /habits/logs` 404s (ignore).
