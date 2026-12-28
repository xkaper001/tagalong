# TagAlong

An NFC toolkit for Android: read, write, copy, protect and automate tags. No account, no ads.

<p>
  <img src="docs/images/phone-1.png" width="24%" alt="Touch a tag, see inside">
  <img src="docs/images/phone-2.png" width="24%" alt="Every record, in plain words">
  <img src="docs/images/phone-4.png" width="24%" alt="One tap runs your routine">
  <img src="docs/images/phone-6.png" width="24%" alt="All the tools a tag needs">
</p>

- **Read** a tag and see every record in plain words, down to the last byte
- **Write** 29 kinds of content: links, Wi-Fi, contacts, places, events, files and more. Every write is read back and checked
- **Run tasks** with a tap, with conditions, waits and repeats. Tasks from someone else's tag always ask first
- **Use the tools**: copy, compare, erase, write many from a CSV file, set a password, lock, check for a genuine chip

TagAlong cannot copy bank, transit or door cards. MIFARE Classic works only on some phones.

## Install
You need Android 8 or newer, and a phone with NFC.

| | [GitHub Releases](https://github.com/xkaper001/tagalong/releases) | [Google Play](https://play.google.com/store/apps/details?id=dev.xkaper.tagalong) |
|---|---|---|
| Status | Every version, new ones first as a pre-release | Finished versions, after testing |
| Direct switches with Shizuku or root | Yes | No |
| Updates | By hand, or with [Obtainium](https://github.com/ImranR98/Obtainium) or [Zapstore](https://zapstore.dev/apps/dev.xkaper.tagalong) | Automatic |

**[Add to Obtainium](https://apps.obtainium.imranr.dev/redirect.html?r=obtainium://add/https://github.com/xkaper001/tagalong)**: install Obtainium first, then open this link on your phone.

**The two cannot update each other**, because they are signed with different keys. To switch, make a backup in the app under Settings, uninstall, install the other one and restore the backup.

The APKs on GitHub are signed with the certificate that has this SHA-256 fingerprint:

```
16:EE:78:05:F2:89:6D:73:00:07:EB:4E:D7:F8:C0:41:32:8B:DE:C7:B5:6A:6A:87:72:52:3A:B2:92:E0:C8:15
```

Check a download with `apksigner verify --print-certs TagAlong-*.apk`.

## Privacy
What is on your tags stays on your phone unless you send it. Release builds send usage analytics and crash reports to PostHog, without tag contents. Debug builds send nothing. The [privacy policy](https://tagalong.xkaper.dev/privacy) has the details.

## Build
You need JDK 21 and the Android SDK.

```bash
./gradlew :app:assembleFullDebug      # with Shizuku and root support
./gradlew :app:assemblePlayDebug      # as on Google Play
./gradlew :core:ndef:test :core:chips:test :core:tasks:test testDebugUnitTest :app:testFullDebugUnitTest
```

How the code is laid out is in [PLAN.md](PLAN.md), and how versions are released is in [docs/RELEASING.md](docs/RELEASING.md).

## Licence
TagAlong is free software under the [GNU General Public License, version 3](LICENSE). The bundled fonts have [their own licences](licenses).
