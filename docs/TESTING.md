# Your phone test

Use the `full` debug build. Have ready: two or three **spare** NTAG213, 215 or 216 tags, and a second NFC phone. Anything marked ⚠ changes a tag for good.

## Reading and writing
- [ ] Open the app and touch a tag. It reads, buzzes and opens the tag page.
- [ ] Pull a tag away early while reading. The app says nothing changed.
- [ ] Write a link, a Wi-Fi network and a contact on one tag. It says Written only after reading back.
- [ ] Touch that tag with another phone, without the app. The link opens.
- [ ] Pull a tag away while writing. The app says it may be partly written and offers to finish. Finish it.
- [ ] Close the app and touch a tag written with it. Tagalong opens or is offered.
- [ ] Switch NFC off. The Scan page says so and leads to the setting.

## Library
- [ ] Save a tag, make a group, search for it, restart the phone. All of it is still there.
- [ ] Make a backup with a password, delete a tag, restore.

## Tools
- [ ] Copy one tag to another. Compare the two.
- [ ] Write many from a CSV file. Close the app halfway and go on.
- [ ] Real chip check on a genuine NXP tag. On a cheap clone it may say it does not match.
- [ ] Switch the tap counter on, touch a few times, read it.
- [ ] Save a dump, erase the tag, restore the dump.
- [ ] Scan a QR code, make one.
- [ ] Find my antenna.
- [ ] Transit card, if you have a Japanese one.

## Protection, spare tags only
- [ ] Set a password, try to write from another app, then remove the password.
- [ ] Set a password and pull the tag away halfway. The tag must still be usable with either no password or the new one.
- [ ] ⚠ Limit wrong tries.
- [ ] ⚠ Lock for good, with press and hold. Then try writing.
- [ ] Sector keys with a MIFARE Classic card you own, if your phone supports them.
- [ ] Raw command `60`, byte editing, serial and counter in a link.

## Tasks
- [ ] Build a task, write it, touch it. Your own task runs; the same task from another phone's Tagalong asks first and shows its steps.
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
- [ ] Find my antenna ticks when it finds the tag and knocks when it is steady. Lifting the tag is silent.
- [ ] Settings, Buzz off: nothing buzzes. On again: you feel the long pulse.

## Look and feel
- [ ] The marker moves and changes shape between tabs, without stutter.
- [ ] Largest text size, dark theme, TalkBack, and animations switched off.
- [ ] A foldable or tablet, if you have one.
