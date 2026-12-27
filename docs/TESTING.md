# Your phone test

Use the `full` debug build. Have ready: two or three **spare** NTAG213, 215 or 216 tags, and a second NFC phone. Anything marked ⚠ changes a tag for good.

`[x]` passed, `[!]` failed, `[~]` partly tested, `[ ]` not tested yet.

## Results, 27 December 2026

OnePlus CPH2767, Android 17, `full` **release** build of `d23b92b`, 5 tags. All 5 have the NTAG213 memory layout but come from another maker (version answer `00 53 04 02 01 00 0F 03`). No crashes.

"Fixed in code" means the fix passes tests on a computer. None of it has run on a phone yet.

| Bug | What happens | Now |
|---|---|---|
| B1 | "Keep a copy first" loses the copy: after the erase, the blank tag is saved over it | Fixed in code, retest on phone. The copy is an entry of its own in the Library. If it cannot be saved, the tag is left as it is |
| B2 | NTAG-compatible chips from other makers show as "Unknown chip", so memory, password, counter, dumps and full copy are off | Fixed in code, retest on phone. Your tags should show "NTAG213 compatible" |
| B3 | A good write reports "The check failed" when the size of the content changed. Seen on tags 1, 2, 3 and 5, each time blank before the write. Tag 4's first write was not checked | Fixed in code, retest on phone |
| B4 | After a failure, "Touch it again to write it once more" only reads the tag. The Try again button works | Fixed in code, retest on phone. Lift the tag for two seconds before you touch again |
| B5 | Switching NFC on or off while the app is open does not update the Scan page until you leave and come back | Fixed in code, retest on phone |
| B6 | With NFC off, the bottom bar partly covers "Turn on NFC" | Fixed in code, retest on phone. The button now sits above the drawing |
| B7 | Raw commands: new answers land off screen | Fixed in code, retest on phone |

The app ID has changed since this test, to `dev.xkaper.tagalong`. Android sees a new app: the old one stays installed next to it, so remove it before you retest. Task tags written with the old app show up as unknown records. Backups from it still restore.

## Reading and writing
- [x] Open the app and touch a tag. It reads, buzzes and opens the tag page. *All 5 tags. Whether the buzz feels right still needs you.*
- [ ] Pull a tag away early while reading. The app says nothing changed.
- [!] Write a link, a Wi-Fi network and a contact on one tag. It says Written only after reading back. *B3. All three do not fit on an NTAG213 and were refused correctly. Link and Wi-Fi arrived on the tag, but the app said the check failed.*
- [ ] Touch that tag with another phone, without the app. The link opens.
- [~] Pull a tag away while writing. The app says it may be partly written and offers to finish. Finish it. *The message and finishing work. After finishing, B3 showed a false failure.*
- [~] Close the app and touch a tag written with it. Tagalong opens or is offered. *Opens with the app in the background, tested with a task tag. A fully closed app is not tested.*
- [~] Switch NFC off. The Scan page says so and leads to the setting. *Correct after returning to the app. B5 and B6. The button itself is not tested.*

## Library
- [ ] Save a tag, make a group, search for it, restart the phone. All of it is still there.
- [~] Make a backup with a password, delete a tag, restore. *Restored after a reinstall. A wrong password is refused. History is not in a backup, by design.*

## Tools
- [!] Copy one tag to another. Compare the two. *B3: the copy arrived, but was reported as failed and not counted. Compare is not tested.*
- [!] Write many from a CSV file. Close the app halfway and go on. *B3: row 1 was on the tag, but the batch stayed at 0 written. The batch does survive a restart.*
- [~] Real chip check on a genuine NXP tag. On a cheap clone it may say it does not match. *No genuine NXP tag at hand. These tags get "Nothing to check", because of B2.*
- [!] Switch the tap counter on, touch a few times, read it. *Blocked by B2.*
- [!] Save a dump, erase the tag, restore the dump. *Dumps are blocked by B2. Erase works, but B1 loses the copy.*
- [ ] Scan a QR code, make one.
- [x] Find my antenna.
- [ ] Transit card, if you have a Japanese one.

## Protection, spare tags only
- [!] Set a password, try to write from another app, then remove the password. *Blocked by B2.*
- [!] Set a password and pull the tag away halfway. The tag must still be usable with either no password or the new one. *Blocked by B2.*
- [ ] ⚠ Limit wrong tries.
- [ ] ⚠ Lock for good, with press and hold. Then try writing.
- [ ] Sector keys with a MIFARE Classic card you own, if your phone supports them.
- [~] Raw command `60`, byte editing, serial and counter in a link. *Raw commands work, see B7. Byte editing and links are blocked by B2.*

## Tasks
- [~] Build a task, write it, touch it. Your own task runs; the same task from another phone's Tagalong asks first and shows its steps. *Your own task runs (torch). A task from another phone is not tested.*
- [ ] Do Not Disturb, brightness and volume.
- [ ] Wi-Fi, Bluetooth and hotspot **without** Shizuku: the panel opens.
- [ ] The same **with** Shizuku: Settings, Advanced control, test each switch. Note your phone model and Android version for any that fail.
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
