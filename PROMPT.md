# Build Tagalong, an NFC toolkit for Android

You are building a production-quality Android app called **Tagalong** (working name). It reads, writes, copies, inspects, protects and automates NFC tags. The design is finished. Your job is to build it faithfully, using Material 3 Expressive throughout.

**Android only.** Do not add iOS targets, Kotlin Multiplatform plugins or cross-platform UI now. An iPhone app may come later, so keep `:core:*` modules marked "pure Kotlin" below free of Android imports. That is the only preparation needed.

## What you have

- `design/` holds one picture per screen, named as in the screen list below. These are the source of truth for layout, copy, color and shape.
- `fixtures/studio-guest-ntag215.hex` is a sample 540-byte tag dump (135 pages, one per line). Its setup pages are zeroed.
- Names, tags, trips, prices and counts in the pictures are sample content. Never ship them as real data. Use them in previews and tests only.

If a picture and this prompt disagree, follow this prompt and mention it.

## How to work

1. Start by looking at every picture in `design/`. Then write `PLAN.md` with the module layout, the milestones below and any risks you see. Stop for my approval.
2. Build one milestone at a time. At the end of each, run the build, lint and tests, then report what works, what you could not verify and what I should test on a real phone. Wait for my go-ahead.
3. NFC does not work in the emulator. Never claim an NFC feature works on hardware unless I have confirmed it. Put a fake tag layer behind the NFC interface so every screen can run without a tag.
4. Look up current stable versions and official documentation. Do not rely on memory for library versions, chip commands or keys. Never invent a cryptographic key, a card format or a chip fact.
5. Ask me before adding a permission, a paid service or a dependency not listed here.
6. If something in the design cannot be done on Android, say so and propose the closest honest version. Do not fake it.

## Stack

- Kotlin, coroutines and Flow. Single activity. Min SDK 26; compile and target the latest stable SDK.
- Jetpack Compose with `androidx.compose.material3` **1.5.0 or newer stable** (Compose BOM 2026.12.00 or newer).
- `MaterialExpressiveTheme` with `MotionScheme.expressive()`. Keep any `@OptIn(ExperimentalMaterial3ExpressiveApi::class)` inside `:core:designsystem`.
- Navigation 3 or the current stable Navigation Compose. Hilt. kotlinx.serialization.
- Room for the library and history. DataStore for settings. Android Keystore for encryption keys.
- CameraX plus on-device barcode scanning for QR. ZXing core to draw QR codes.
- Ktor client, used only by webhooks.
- Shizuku API, `full` flavor only, for system switches in Tasks.
- No accounts, analytics, ads or server.

## Modules

| Module | Holds | Pure Kotlin |
|---|---|---|
| `:app` | Activity, navigation, NFC intent handling | No |
| `:core:ndef` | Records, encoding, parsing, size calculation | Yes |
| `:core:chips` | Chip models, memory maps, command builders, dump formats, comparison | Yes |
| `:core:tasks` | Task model, conditions, step runner interface | Yes |
| `:core:nfc` | `TagSession` interface, Android implementation, fake implementation | No |
| `:core:data` | Room, DataStore, encryption, import and export | No |
| `:core:designsystem` | Theme, shapes, type, motion, shared components | No |
| `:core:system` | `SystemControl` and its providers | No |
| `:feature:*` | scan, tag, write, tasks, library, tools, card, settings | No |

Each screen has a ViewModel exposing one immutable UI state. Composables hold no NFC or storage code.

## Design system

### Color

Use these as the default "Fern" scheme. Build complete light and dark color schemes around them and check text contrast of at least 4.5:1.

| Role | Light | Dark |
|---|---|---|
| Surface | `#F2FBF1` | `#0A1410` |
| Surface container | `#E2F1E3` | `#16241C` |
| Surface container high | `#D3E7D6` | `#22342A` |
| Brightest surface, for content rows | `#FFFFFF` | `#1C2C23` |
| On surface | `#0E1F15` | `#DFEDE1` |
| On surface variant | `#3F5346` | `#AABFAF` |
| Primary / on | `#00522F` / `#FFFFFF` | `#6BF5A8` / `#00210F` |
| Primary container / on | `#6BF5A8` / `#00210F` | `#0B6B41` / `#C9FFDC` |
| Secondary container / on (yellow) | `#FFE05C` / `#2B2200` | same |
| Tertiary container / on (pink) | `#FFB3DA` / `#3D0028` | same |
| Error / on | `#BA1A1A` / `#FFFFFF` | `#FFB4AB` / `#690005` |
| Error container / on | `#FFDAD6` / `#410002` | `#93000A` / `#FFDAD6` |

Settings offers three more schemes, Clay, Dive and Plum. Seeds: Clay `#7A2A00 #FFB68F #C8F06A #A9D4FF`, Dive `#003F6B #8FD0FF #FFD166 #FFB1A3`, Plum `#6A0F45 #FF9FCB #B7F0C1 #FFD98A`, in the order primary, primary container, secondary container, tertiary container.

### Shape carries meaning

| Meaning | Shape | Color |
|---|---|---|
| Everyday tools | 8-lobed cookie. Material has no 8-sided cookie, so build it with `RoundedPolygon` | Mint |
| Inspecting | `Cookie6Sided` | Yellow |
| Protecting | `Cookie4Sided` | Pink |
| Expert tools | `Clover4Leaf` | Dark green |
| Featured items | `Flower` | Varies |
| Success or alert moments | `SoftBurst` | Pink, or red for danger |
| Waiting for a tag | `Cookie12Sided` | Varies |

Lists are segmented: 3 dp gaps, 24 dp outer corners, 6 dp inner corners. Connected button groups use 3 dp gaps and 8 dp inner corners, and the selected button becomes a full pill.

### Type

Bundle Google Sans Flex as a variable font after confirming its license. Use rounded terminals (ROND 100). Headlines: weight 900, width about 128, tight spacing, 46 to 78 sp. Section titles: 22 sp, weight 850, width 115. List titles: 16 sp, weight 700. Body: at least 13.5 sp. Hex and code: Google Sans Code. Everything must survive 200% font scaling: headlines may shrink or wrap, but nothing may be cut off.

### Motion

Use the expressive spring tokens from `MotionScheme`, not fixed durations. Morph shapes with `Morph`. There are only two hero moments: **scanning** (the shape behind the Scan button keeps morphing between cookie, clover, burst and rounded square) and **Written** (a morphing burst with a check). Keep everything else calmer. When system animations are off, show finished states with no looping.

### Bottom bar: "Shape shifter"

A custom floating bar, used on Scan, Write, Tasks, Tools and Library.

- 74 dp tall, full pill, 16 dp side margins, dark green `#00522F` in both themes.
- The active tab has a 70 dp colored shape that rises above the bar. Behind it, the same shape at 98 dp in the bar's green makes the bar's outline bulge around it.
- On tab change, the shape slides to the new tab with a bouncy spring while morphing and recoloring. The active icon lifts and scales to 1.15.
- Shapes: Scan `Cookie12Sided` mint, Write `Flower` pink, Tasks `SoftBurst` yellow, Tools `Clover4Leaf` mint, Library `Cookie6Sided` pink.
- Every label stays visible. Use tab semantics, 48 dp targets and system navigation insets.
- On wide windows it becomes the vertical side bar in `Foldable.png`, with list and detail side by side.

## Screens

| Picture | Screen |
|---|---|
| `Main`, `ScanDark` | Scan home: Read, Read and save, Many; last scan |
| `Reading` | Reading in progress |
| `Lost` | Tag moved away |
| `Tag`, `TagDark` | Tag details, records and actions |
| `Memory` | Memory map with Hex, Text and Bits |
| `Write` | Record types |
| `Compose` | Multi-record builder with a live size bar |
| `Hold`, `Written` | Touch to write, then success |
| `Tasks`, `TaskBuilder` | Task list and editor |
| `Library` | Tags, Cards, History, with the add menu |
| `Emulate` | Phone acts as a tag |
| `Settings` | Theme, scan behavior, data |
| `Tools`, `ToolsDark` | Toolbox |
| `Copy`, `WriteMany`, `Erase`, `QR`, `Compare` | Everyday tools |
| `ChipCheck`, `Antenna`, `Restore`, `Transit` | Inspecting tools |
| `Protect`, `Keys` | Protection tools |
| `Console`, `LinkMirror`, `Webhook` | Expert tools |
| `Foldable` | Wide layout |
| `Foundations`, `BarA` | Design reference |

Tall pictures are scrolling screens. Also build the states not pictured: NFC off, phone without NFC, empty library, no search results, unsupported chip, locked tag, content too large, wrong password and permission denied.

## Features

### Reading and writing

- Use `NfcAdapter.enableReaderMode` while the app is open, plus manifest intent filters for tags opened from outside. Do all tag work off the main thread.
- Identify chips by technology, ATQA, SAK and version response. Show "Unknown" rather than guess.
- 29 record types. Featured: Link, Wi-Fi, Contact. Say something: Text, Email, Message, Call, Video call, Social profile, Web search, From a QR code. Go somewhere: Location, Address, Directions, Nearby search. Share something: File link, Photo, Video, Pay link, Crypto address, Review link, Calendar event, Emergency info. Connect and build: Bluetooth, Open an app, Task, Webhook, Custom URI, MIME data.
- Use standard formats: NFC Forum URI and Text records, vCard, Wi-Fi Simple Configuration, Bluetooth out-of-band data and Android Application Records. Photos and videos are links, since tags hold only a few hundred bytes.
- The size bar uses the real encoded size, including overhead, and names the smallest NTAG that fits.
- After writing, read the tag back and compare before showing Written.
- If a **read** is interrupted, say nothing changed. If a **write** is interrupted, say the tag may be partly written and offer to finish. Never reuse the read message.

### NTAG21x details to implement and verify against the NXP datasheet

- User memory: NTAG213 144 bytes, NTAG215 504, NTAG216 888.
- Commands: GET_VERSION `60`, READ `30`, FAST_READ `3A`, WRITE `A2`, READ_CNT `39 02`, READ_SIG `3C 00`, PWD_AUTH `1B`.
- Split FAST_READ to fit `getMaxTransceiveLength()`. Reconnect after a refused command.
- When setting a password, write the password and its acknowledge value first and the start page last, so an interruption cannot leave the tag protected by an unknown password. Preserve unrelated configuration bits.
- Passwords cannot be read back from a chip. Never show one as if it came from the tag.
- The tap counter counts reads only when enabled on the chip, and it cannot be set.
- Chip check: verify the 32-byte signature over the serial number on curve secp128r1. Take the public key from NXP's published application note and cite it in code. Platform crypto may lack this curve, so a vetted library may be needed; ask first.
- Serial and counter mirroring: compute the mirror position from the encoded record and test it.

### Toolbox, 24 entries

Copy, Protect, Memory, Be a tag, Erase, Write many, Format, QR to tag and tag to QR, Compare, Real chip check, Tap counter, Save a dump, Restore a dump, Transit card, Find my antenna, Set a password, Remove a password, Lock for good, Sector keys, Raw commands, Serial and counter in links, Wipe memory, Send scans to a URL, Edit bytes. Erase, Format and Wipe memory share the Erase screen.

- **Copy:** copies records, or data pages for the same chip type. State that the serial number does not copy.
- **Write many:** repeat one tag, or import CSV and map columns to records. Remember progress so a batch can resume.
- **Dumps:** import and export BIN, HEX, JSON and MCT.
- **Sector keys:** MIFARE Classic works only on phones whose NFC hardware supports it. Detect this and explain it. Store only keys the user enters or imports. Do not build key recovery, cracking or dictionary attacks.
- **Be a tag:** use `HostApduService` to present an NFC Forum Type 4 tag holding NDEF records. Do not emulate payment, transit or access cards, and do not claim to copy a serial number.
- **Transit card:** show only what is readable without secret keys. Support a format only with a documented source and a test. Otherwise show the card type and say the balance is private.
- **Find my antenna:** use the phone's reported antenna position where Android provides it. Otherwise guide by whether a tag is detected. Android gives apps no signal strength, so replace the eight-step bar with states the phone can really measure.
- **Webhooks:** off by default, HTTPS only, with a visible queue and retry. Show exactly what is sent.

### Tasks

Triggers are tag taps. Support conditions (time, day), otherwise, wait, repeat, reorder, test and "Ask before running". Build actions from a registry, so the category counts in the interface are real, not the numbers in the pictures.

Support Wi-Fi, Bluetooth, hotspot, mobile data, airplane mode, NFC and location switches as real actions. Android blocks ordinary modern apps from flipping most of these, so build a `SystemControl` interface with several providers. For each action, use the best provider available on that phone:

| Provider | What it covers | Setup |
|---|---|---|
| **Standard** | Do Not Disturb, brightness, volume, flashlight, media, apps, links, alarms and timers, plus saving or suggesting a Wi-Fi network | Normal Android permissions |
| **Shizuku** | Direct switches for Wi-Fi, Bluetooth, hotspot and the rest | User installs and starts Shizuku. No root. Without root it must be started again after each reboot |
| **Root** | Same as Shizuku | Only on phones already rooted, off by default |
| **Panel** | Opens the matching system panel or settings page | None. This is the fallback |

- Add an "Advanced control" page in Settings: explain it in plain words, guide the Shizuku setup, show whether it is running, and test each switch on this phone.
- In the task builder, mark each action "Automatic" or "Opens a panel" for this phone, before the user saves it.
- Methods differ by Android version and phone maker, hotspot most of all. Check support at runtime, confirm that the setting really changed, and fall back to the panel if it did not. Never report success without checking.
- If switching off Wi-Fi or mobile data would break a later step, such as a webhook, warn the user in the builder.
- Send only fixed commands from the app's own list through Shizuku or root. Never run a command that came from a tag, an import or free text.
- Do not use an accessibility service to tap switches.
- Do not lower the target SDK to regain old switches. A separate helper app built for an old SDK is another known approach, but newer Android versions make it hard to install. Propose it only if Shizuku proves insufficient.
- Keep Shizuku and root in a `full` build flavor. Make a `play` flavor without them until current Google Play policy has been checked and I decide. Both flavors share everything else.
- Calls and messages: open the dialer or message app with content filled in. Do not request call or SMS permissions.

Ask for each permission when the user adds an action that needs it, and explain why.

## Safety and privacy

- Treat all tag content as untrusted. Show the full address before opening a link unless the user turned on automatic opening. Never auto-open anything except `https` links.
- A task or webhook read from a tag the user did not create here always asks first and shows its steps.
- Locking a tag is permanent. Require press-and-hold, plus an accessible alternative with a clear confirmation. Do the same before limiting password attempts.
- Offer a backup before erasing, wiping, restoring or editing bytes. Never write lock or configuration pages from the byte editor or restore flow without a separate warning.
- Encrypt Wi-Fi passwords, tag passwords and sector keys at rest. Hide them by default, keep them out of logs, notifications and cloud backup, and leave them out of exports unless the user chooses to include them.
- Request the internet permission only when webhooks are built.

## Quality

- **Accessibility:** TalkBack labels on every icon button, 48 dp targets, live announcements for reading, success and failure, and no meaning carried by color alone.
- **Text:** all copy in string resources. Use the short, friendly wording from the pictures.
- **Tests:** unit tests for every record type in both directions, malformed and truncated input, chip command bytes, CSV mapping and dump formats. Parse the fixture and expect three records of 29, 94 and 31 bytes, and 157 bytes used including the wrapper and terminator.
- **Screenshot tests** for the main screens in light, dark and 200% font size, compared by eye with `design/`.
- **Performance:** smooth motion on a mid-range phone, no dropped tag connections caused by UI work, and a baseline profile before release.

## Milestones

1. **Foundation.** Project, modules, theme, type, shapes, bottom bar A, navigation and all five tab screens with sample data. *Done when* the bar's motion matches the description and light, dark and wide layouts work.
2. **Read.** NFC layer, fake tags, chip identification, record parsing, Scan, Reading, Lost and Tag. *Done when* the fixture passes and I can read a real NTAG.
3. **Write.** All 29 record types, builder, size bar, Hold, verification, Written, Erase and Format. *Done when* every type survives a write and read-back in tests, and I confirm several on real tags.
4. **Library.** Saving, History, groups, search, encryption, backup, QR. *Done when* data survives restart and secrets are encrypted.
5. **Everyday and inspecting tools.** Copy, Write many, Compare, Memory, dumps, restore, tap counter, chip check, antenna, transit.
6. **Protection and expert tools.** Password, lock, sector keys, raw commands, byte editing, mirroring, webhooks. *Done when* each irreversible action has been tested on fake tags first, then by me on spare tags.
7. **Tasks and Be a tag.** Builder, runner, permissions, Advanced control, card sharing. *Done when* I have run the Wi-Fi, Bluetooth and hotspot tests on my phone, with and without Shizuku.
8. **Release.** Accessibility pass, all missing states, performance, signed release build, store listing draft and a privacy policy draft for me to review.

## Decisions for me

Use these defaults and list them in `PLAN.md` so I can change them: app name Tagalong, application ID `com.example.tagalong` (must change before release), English only, free with no purchases.

**Begin now:** review the pictures, write `PLAN.md`, and stop for my approval.
