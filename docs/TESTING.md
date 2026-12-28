# Your phone test

Use the `full` debug build. Have ready: two or three **spare** NTAG213, 215 or 216 tags, and a second NFC phone. Anything marked ⚠ changes a tag for good.

`[x]` passed, `[!]` failed, `[~]` partly tested, `[ ]` not tested yet.

## Results, 27 December 2026

OnePlus CPH2767, Android 17, `full` **release** build, 5 tags. All 5 have the NTAG213 memory layout but come from another maker (version answer `00 53 04 02 01 00 0F 03`). One crash, B9.

Third round, 27 and 28 December, on the published 1.0.3: copying, comparing, CSV and tasks. It found B10 and B11.

First round on `d23b92b`, second round on `923ea95` plus the fixes for B8 and B9. The second round retested B1 to B8 on the phone, and all of them are fixed.

| Bug | What happens | Now |
|---|---|---|
| B1 | "Keep a copy first" loses the copy: after the erase, the blank tag is saved over it | Fixed, retested. The copy is an entry of its own in the Library, and it was restored to the tag |
| B2 | NTAG-compatible chips from other makers show as "Unknown chip", so memory, password, counter, dumps and full copy are off | Fixed, retested on tags 1, 3 and 5. They show "NTAG213 compatible" |
| B3 | A good write reports "The check failed" when the size of the content changed. Seen on tags 1, 2, 3 and 5, each time blank before the write. Tag 4's first write was not checked | Fixed, retested on tags 3, 4 and 5 |
| B4 | After a failure, "Touch it again to write it once more" only reads the tag. The Try again button works | Fixed, retested on tag 5 |
| B5 | Switching NFC on or off while the app is open does not update the Scan page until you leave and come back | Fixed, retested |
| B6 | With NFC off, the bottom bar partly covers "Turn on NFC" | Fixed, retested. The button now sits above the drawing |
| B7 | Raw commands: new answers land off screen | Fixed, retested on tag 3 |
| B8 | After a wrong password, the corrected one is never used, so removing a password keeps failing until you start over | Found in the second round. Fixed, retested on tag 5 |
| B9 | Crash on opening: the app is opened by a tag that has already left, for example after choosing it from the list of apps | Found in the second round, by its crash report. Fixed in code. A quick brush now says "It slipped away", but the exact crash was not recreated |
| B10 | With notifications off, the first touch of a task tag asks to allow them. After "Don't allow" the app says "It slipped away" and the task does not run | Found in the third round, in 1.0.3. Fixed, retested on tag 1 with the tag gone for 10 seconds. Released in 1.0.4 |
| B11 | The task list leaves waits out when it counts the steps | Found in the third round, in 1.0.3. Fixed, retested. Released in 1.0.4 |

The app ID changed between the rounds, to `dev.xkaper.tagalong`. Android sees a new app, so remove the old one: with both installed, touching a tag can bring up a list of apps. Task tags written with the old app show up as unknown records. Backups from it should still restore; a test covers the old format, but no old file was restored on the phone.

After "Force stop" in Android settings, a task tag does not open the app until you open it once yourself. Android does this to every app.

## Reading and writing
- [x] Open the app and touch a tag. It reads, buzzes and opens the tag page. *All 5 tags. Whether the buzz feels right still needs you.*
- [ ] Pull a tag away early while reading. The app says nothing changed.
- [~] Write a link, a Wi-Fi network and a contact on one tag. It says Written only after reading back. *Single records pass since B3 was fixed. All three do not fit on an NTAG213 and were refused correctly. Link and Wi-Fi arrived on the tag in the first round; not repeated.*
- [ ] Touch that tag with another phone, without the app. The link opens.
- [x] Pull a tag away while writing. The app says it may be partly written and offers to finish. Finish it.
- [~] Close the app and touch a tag written with it. Tagalong opens or is offered. *Opens with the app in the background, tested with a task tag. A fully closed app is not tested.*
- [~] Switch NFC off. The Scan page says so and leads to the setting. *The page changes at once. The button itself is not tested.*

## Library
- [ ] Save a tag, make a group, search for it, restart the phone. All of it is still there.
- [~] Make a backup with a password, delete a tag, restore. *Restored after a reinstall. A wrong password is refused. History is not in a backup, by design.*

## Tools
- [x] Copy one tag to another. Compare the two. *Third round, on the published 1.0.3. Both kinds of copy work, a used tag is refused, and Compare says "They match".*
- [x] Write many from a CSV file. Close the app halfway and go on. *Third round, on 1.0.3. Three rows, with a comma and quotes in the text. The app was force stopped after the first row and went on with the second. Tag 3 was read back and is right.*
- [~] Real chip check on a genuine NXP tag. On a cheap clone it may say it does not match. *No genuine NXP tag at hand. The signature these tags return is all zeros. The check itself was not repeated.*
- [x] Switch the tap counter on, touch a few times, read it.
- [x] Save a dump, erase the tag, restore the dump. *With the copy that erasing keeps.*
- [ ] Scan a QR code, make one.
- [x] Find my antenna.
- [ ] Transit card, if you have a Japanese one.

## Protection, spare tags only
- [~] Set a password, try to write from another app, then remove the password. *Setting and removing work, a wrong password is refused. Writing without the password is not tested.*
- [~] Set a password and pull the tag away halfway. The tag must still be usable with either no password or the new one. *The tag left before the first write, and stayed usable. A cut in the middle of the change is not tested.*
- [ ] ⚠ Limit wrong tries.
- [ ] ⚠ Lock for good, with press and hold. Then try writing.
- [ ] Sector keys with a MIFARE Classic card you own, if your phone supports them.
- [~] Raw command `60`, byte editing, serial and counter in a link. *Raw commands work. Byte editing and links are not tested.*

## Tasks
- [x] With another app open, touch your own task tag. That app stays on screen. Android 16 and newer show a chip in the status bar, older phones drop a notification down. The first time, Android asks to allow notifications. *Third round. Settings stayed on screen and the Live Alert showed. The question about notifications comes the first time. Older Android versions are not tested.*
- [x] Do the same with a task that waits 30 seconds. The chip counts down, Stop ends it, and touching the notification opens the task without starting it again. *Third round. Finished after 30.0 seconds, and Stop works.*
- [x] Do the same with a task that opens an app. The app opens right away. After a wait it says "Tap to go on" instead. *Third round, with the calculator and the alarms.*
- [x] Do the same with Live Updates or all notifications switched off for TagAlong. The first gives a normal notification, the second opens the app as before. *Third round. See B10.*
- [~] Build a task, write it, touch it. Your own task runs; the same task from another phone's Tagalong asks first and shows its steps. *Your own task runs (torch). A task from another phone is not tested.*
- [x] Do Not Disturb, brightness and volume. *Third round, started in the app. Checked against the system settings.*
- [x] Wi-Fi, Bluetooth and hotspot **without** Shizuku: the panel opens. *Third round, started in the app.*
- [ ] The same **with** Shizuku: Settings, Advanced control, test each switch. Note your phone model and Android version for any that fail.
- [x] Switch the ringer, and Play or pause, each twice. *Ringer checked against the system settings. Play or pause works with Spotify. Apple Music ignores keys from other apps, so there the task says "Sent. This phone does not say if it worked."*
- [ ] Airplane mode, mobile data, NFC and location.

## Be a tag
- [ ] Share a card and touch another phone to yours, both ways round.

## Feel
- [ ] One long pulse when a tag works, two short when it is pulled away.
- [ ] A light tick on tabs, switches, options and when a dragged step changes place.
- [ ] Hold to lock builds up and stops at once when you let go. **On a spare tag**, check with animations switched off that a short tap does not lock.
- [~] Find my antenna ticks when it finds the tag and knocks when it is steady. Lifting the tag is silent. *The states on screen are right. The feel is not confirmed.*
- [ ] Settings, Buzz off: nothing buzzes. On again: you feel the long pulse.

## Look and feel
- [ ] The marker moves and changes shape between tabs, without stutter.
- [ ] Largest text size, dark theme, TalkBack, and animations switched off.
- [ ] A foldable or tablet, if you have one.
