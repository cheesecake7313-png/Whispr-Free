# Whispr Free (v0.2)

A free, offline Android voice keyboard. Speech is recognised on the phone with Vosk; the app has no
network permission, no accounts, no paid services and no usage limits.

## Use
1. Install the APK (Android 8.0 or later) and open **Whispr Free**.
2. Allow the microphone, enable the keyboard, then switch to it.
3. Tap Mic to start and tap again to stop, or hold it while speaking.
   The first launch takes a little while to unpack the speech model.

**Pause** turns the microphone off and inserts what was heard; **Resume** carries on.
**Undo** removes dictated chunks one at a time (and restores text you dictated over), as long as the cursor
is still right after them. Saying "scratch that" does the same.

| Say | Get |
|---|---|
| comma, period / full stop, question mark, exclamation mark / point | `, . ? !` |
| colon, semicolon | `: ;` |
| new line, new paragraph | line breaks |
| open quote, close quote, open parenthesis, close parenthesis | `" " ( )` |
| literal comma | the word "comma" |

**Dictionary** lines are `heard=written`. **Snippets** are `phrase=expansion` and apply when the phrase is
the whole utterance (`\n` makes a new line). History can be searched, copied, edited, deleted, shared or
exported to a text file. It keeps the newest 500 entries (up to 200,000 characters).

## Privacy
- Password and PIN fields: raw text is inserted; nothing is saved or previewed.
- Number, phone and "incognito" fields: nothing is saved to history.
- Changing field or closing the keyboard discards audio that has not been inserted yet.
- Backups are disabled (`allowBackup=false`). History is stored unencrypted in the app's private storage.
- Recording stops by itself after 2 minutes without speech.

## Build (free)
**GitHub Actions:** push, open Actions > build, download `whispr-free-apk`.

**Locally** (JDK 17, Android SDK 35): put the unpacked
[vosk-model-small-en-us-0.15](https://alphacephei.com/vosk/models) in `src/main/assets/model`, add a text file
`src/main/assets/model/uuid` containing `small-en-us-0.15`, then run `./gradlew testDebugUnitTest assembleRelease`.

Release APKs are signed with the machine's debug key. That is fine for your own phone, not for distribution.
APKs signed on different machines or CI runs cannot update each other: export history, uninstall, reinstall.

## Code
| File | Role |
|---|---|
| `DictationIme` | keyboard UI and lifecycle |
| `RecordingSession` | microphone loop on its own thread |
| `Android` | AudioRecord, Vosk and SharedPreferences adapters |
| `Dictation` | field privacy rules, insertion, undo |
| `TextCleaner` | punctuation, capitals, dictionary, snippets |
| `HistoryStore` | history persistence |
| `MainActivity` | setup, dictionary, snippets, history |

## Device test checklist (not yet run on any device)
- [ ] Allow mic, enable the keyboard, switch to it in another app
- [ ] Airplane mode: dictate, text appears
- [ ] Tap start/stop; hold to talk; Pause and Resume; the mic indicator goes off when stopped or paused
- [ ] Say "comma", "period", "new line", "scratch that"; Undo
- [ ] Switch fields or close the keyboard while recording: nothing is typed afterwards
- [ ] Start a phone call or voice recorder, then tap Mic: error message, no crash
- [ ] Password field: nothing added to history
- [ ] Restart the phone: dictionary, snippets and history are still there
- [ ] Export, delete one entry, delete all
- [ ] Buttons are not hidden behind the navigation bar (Android 15+)

## Limitations
English only. The small model is noticeably less accurate than Whisper. Command words such as "period" are
always punctuation unless prefixed with "literal". No AI rewriting, writing styles, context awareness, audio
retry, meeting notes, sync, iOS or desktop. The native libraries use 4 KB page alignment, so devices running
with 16 KB memory pages may show a warning or fail to load them.

## Licences
vosk-android 0.3.47 (Apache-2.0), JNA 5.13.0 (Apache-2.0 or LGPL-2.1), vosk-model-small-en-us-0.15
(Apache-2.0), JUnit 4 (tests only, EPL-1.0).
