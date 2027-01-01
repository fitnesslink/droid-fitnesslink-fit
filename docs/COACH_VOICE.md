# The coach's voice

Every spoken cue is a recording of Jade (the default) or Lawrence, the same recordings as the iPhone
app. The device's text-to-speech is never used. What wasn't recorded, such as an exercise a member
named themselves, is left out and stays on screen; the rest of the line is still spoken.

| File | What it does |
|---|---|
| `session/SessionCues.kt` (`CoachLines`, `VoicePhrase`) | The wording. It has to match iOS `CoachLines` word for word, or the line has no recording. |
| `session/CoachRecording.kt` | Finds the recordings that say a line, and where they are in the sound file. |
| `session/CoachPlayer.kt` | Cuts them out, joins them and plays them. |
| `session/AudioCueService.kt` | Priority, queueing, mute, lowering the member's music, and telling the screen when a line is finished. |
| `assets/CoachVoice/<Voice>.m4a` + `.json` | The recordings, and where each word or phrase starts and how long it is, in frames at 24 kHz. |

## Technique tips

Tips belong to their movement and can be edited, so they aren't in the app. They will be downloaded per
movement, as the iPhone's `CueVoiceStore` does. Until Android does the same, no tip is spoken and
encouragement takes its place. The place to plug downloads in is `AudioCueService.tipRecording`, with
`CoachPlayer` taught to play the downloaded file; a tip is spoken whole or not at all.

## New recordings

They are made in the iOS repo (`tools/coach-voice`). Copy them, test, then bring the TV app along:

```bash
cp ../iOS-fitnesslink-fit/FitnessLink/CoachVoice/*.{m4a,json} app/src/main/assets/CoachVoice/
```

```bash
./gradlew :app:testDebugUnitTest --tests '*CoachRecordingTests'
```

```bash
(cd ../droid-tv-fitnesslink-fit && scripts/sync_from_phone.sh)
```

Copy a `.m4a` and its `.json` together: one is useless without the other. The sound files must stay
24 kHz mono AAC. Apple's encoder puts 2,112 frames of silence in front that the `.json` doesn't count;
`CoachSoundFile` reads that number from the file and adds it, so a cut lands on the frame it names.
