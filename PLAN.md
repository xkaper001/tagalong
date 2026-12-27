# Tagalong: plan and decisions

You asked for the whole app in one go, with your testing at the end. So this plan was not held for approval; it records what was built, what was decided for you and what is still open. Your test list is in [docs/TESTING.md](docs/TESTING.md).

## Status

| Milestone | Built | Still needs you |
|---|---|---|
| 1. Foundation | Yes, opens on a phone | Look at the bar's motion |
| 2. Read | Yes, 5 real tags read | A tag from NXP itself; pulling a tag away while reading |
| 3. Write | Yes, all 29 types tested on fake tags. Link and Wi-Fi arrived on real tags, with a false "The check failed" (B3) | Retest B3 and B4 |
| 4. Library | Yes, a backup restored on the phone | Groups, search, restarting the phone |
| 5. Everyday and inspecting tools | Yes, tested on fake tags. Copy, write many and erase were tried on real tags and showed B1 to B3 | Retest those; compare, dumps, the tap counter; a Japanese transit card if you have one |
| 6. Protection and expert tools | Yes, tested on fake tags. Only raw commands ran on real tags | Passwords, locks, byte editing. **Spare** tags only |
| 7. Tasks and Be a tag | Yes, one task ran from a real tag | Wi-Fi, Bluetooth and hotspot, with and without Shizuku; a second phone |
| 8. Release | Release builds and drafts are ready. The phone test ran on a release build | Your key, review of the drafts |

**One phone test so far, on 27 December 2026**, with 5 tags on a OnePlus CPH2767. It found bugs B1 to B7. They are fixed in code and pass tests on a computer, but the fixes have not run on a phone. Results and what to retest: [docs/TESTING.md](docs/TESTING.md).

## Modules

| Module | Holds |
|---|---|
| `:app` | Activity, navigation, side-by-side layout, tags opened from outside |
| `:core:ndef` | Records, the 29 types, sizes, CSV, QR text |
| `:core:chips` | Chip facts, memory maps, command bytes, signature check, dumps, comparison |
| `:core:tasks` | Task model, action registry, conditions, runner |
| `:core:nfc` | `TagSession`, the Android and fake versions, all tag work, phone as a tag |
| `:core:data` | Library, settings, encryption, backup, webhooks |
| `:core:designsystem` | Theme, shapes, type, motion, shared parts |
| `:core:system` | `SystemControl`, standard actions, panels |
| `:core:analytics` | Usage counts and crash reports through PostHog. `Scrub.kt` lists everything that may be sent |
| `:core:privileged` | Shizuku and root. **Extra module**, so the `play` flavor cannot contain that code |
| `:feature:*` | scan, tag, write, tasks, library, tools, card, settings |

## Decisions you can change

| Decision | Now | Where |
|---|---|---|
| Name | TagAlong, as in Play Console. Folders, classes and the build still say Tagalong | `brand` in `core/designsystem`, `app_name` in `app` |
| Application ID | `dev.xkaper.tagalong`, also the domain of task and webhook records. Android treats a changed ID as a new app, and tags written with the old one stop opening it | `app/build.gradle.kts`, together with `RecordCodec.EXTERNAL_DOMAIN` and the `nfc` path in the manifest |
| Language, price | English only, free | |
| Flavors | `full` with Shizuku and root, `play` without | `app/build.gradle.kts` |
| Analytics | PostHog project TagAlong (US) in release builds of both flavors, none in debug builds. No tag contents, typed text, error messages or location. This replaces "no analytics" in `PROMPT.md` | `core/analytics` |
| Website | tagalong.xkaper.dev, a Cloudflare Worker. Deploy with `pnpm install` and `pnpm run deploy` in `site` | `site` |
| Wi-Fi and tag passwords in exports | Left out unless switched on | |

## Permissions

You asked to be asked first. Since you wanted no stops, here is every one, so you can object.

| Permission | Why | When the user is asked |
|---|---|---|
| NFC | Reading and writing | Never, granted on install |
| Internet, network state | Analytics, crash reports, webhooks and web request steps | Never, granted on install |
| Wi-Fi state, change Wi-Fi state | Suggest a network from a tag, check Wi-Fi switches | Never, granted on install |
| Bluetooth, Bluetooth admin | Android 11 and older only: the Bluetooth switch | Never, granted on install |
| Set alarm | Alarm and timer steps | Never, granted on install |
| Vibrate | A long pulse for success, two short for failure, light ticks. You approved this one | Never, granted on install |
| Do Not Disturb access | Do Not Disturb steps | When such a step is added |
| Change system settings | Brightness and screen steps | When such a step is added |
| Camera | Scanning QR codes | When the QR camera opens |

No location, contacts, calls, SMS or storage permission. The `full` flavor also carries Shizuku's own permission.

## Where the app differs from the pictures or the prompt

- **QR scanning uses ZXing, not a separate barcode kit.** Google's ML Kit reports usage data of its own, outside our control. ZXing was already on your list for drawing codes.
- **Action counts** come from the real registry, so they are lower than in the picture.
- **Antenna** shows three states the phone can measure (nothing, found, steady) instead of eight bars.
- **Transit** shows Suica, PASMO, ICOCA and other Japanese cards of that format. Every other card shows its type and "Private". The pictured dollar card has no documented open format. Station names and "about 5 more rides" are left out, since the card holds no such facts.
- **WPA3**: the Wi-Fi tag standard has no value for it. It is written as WPA2 and the app says so.
- **Small extras** where the pictures had no control for a needed function: Earlier, Later and Remove in the builder, a backup switch on Erase, an explanation while sharing.
- **Bar labels** grow by a third at most when text is set very large, so five of them still fit. All other text follows the phone's setting in full.
- **MCT dumps** are for MIFARE Classic only, since that format describes nothing else.

## Risks and things to know

1. **NXP's public key** for the chip check is published in a note that needs an NXP login. The value here comes from the open source Proxmark3 project, and genuine chip signatures verify against it. Please compare it with AN11350. The check itself is a small piece of our own code on public data (`Signature.kt`), so no extra crypto library was added.
2. **Hotspot and airplane mode** use hidden Android commands that differ by maker. Each switch is checked afterwards and falls back to the panel, but none has been tried on a phone.
3. **The transit reader** follows public documentation and passes a test, but has not seen a real card.
4. **While sharing a card the phone cannot read tags.** Android switches card mode off during reading, so the app pauses reading.
5. **The baseline profile is written by hand.** Measuring one needs a phone.
6. **Release builds use the debug key** until `keystore.properties` exists. Those are for testing, never for a store.
7. **Google Play** may ask about the "change system settings" and Do Not Disturb permissions. Check its policy before uploading.

8. **Compatible chips.** The tags in the phone test come from another maker and give the answer of an NTAG213 with a different maker number. The app calls them "NTAG213 compatible" and never names a maker. NTAG215 and NTAG216 compatible chips are recognised by the same answer format, but that is assumed: only the 213 kind has been measured. Such chips have no signature from NXP to check.
9. **Crash reports from release builds have shortened names.** To read one, keep `app/build/outputs/mapping/<build>/mapping.txt` of every version you publish and run it through R8's `retrace`. PostHog's Gradle plugin can upload it instead, which needs a personal key.

## Libraries beyond your list

For the app: PostHog (analytics and crash reports, and with it OkHttp, Gson and Curtains), AndroidX profile installer (needed for a baseline profile) and graphics-shapes (the morphing shapes). For tests only: JUnit, Robolectric, Compose UI test, Ktor's fake server.

## Building

Android Studio opens the folder directly. On the command line:

```bash
./gradlew :app:assembleFullDebug
```

```bash
./gradlew :core:ndef:test :core:chips:test :core:tasks:test testDebugUnitTest :app:testFullDebugUnitTest
```

The second one also redraws every screen into `screenshots/`. For your own release key, copy `keystore.properties.example` to `keystore.properties` and fill it in.

Debug builds show a **Test tag** button on devices without working NFC, such as an emulator. Release builds do not contain it.
