# Releasing

## A new version
1. Raise `tagalong.version` in `gradle.properties`, for example to `1.0.1`. Google Play's version code follows from it: `1.0.1` becomes `10001`.
2. Commit, then tag it and push both:

   ```bash
   git tag v1.0.1 && git push origin main v1.0.1
   ```

3. `.github/workflows/release.yml` runs all tests and stops when the tag and the version differ. Then:
   - the `play` bundle goes to **Alpha**, the closed testing track on Google Play. Google reviews it before testers get it
   - the `full` APK becomes a **pre-release** on GitHub, with its checksum and the list of commits
4. Try it on a phone.
5. If it is good, open Actions, Promote, Run workflow, and enter the version. That moves the same build to production on Google Play and marks the GitHub release as the latest. Start with 20% and run it again with 50 or 100. The first release to production ever has to be 100. **Only check, change nothing** asks Google whether it would accept the change.

To test the building and signing without releasing anything, start the Release workflow by hand on `main`.

## Channels
| Channel | For |
|---|---|
| Closed testing (Alpha) | Every version first, for the testers chosen in Play Console |
| Internal testing | Not used. It still holds 1.0.1 |
| Open testing | Not used. For a public beta, should there be one |
| Production | Everyone on Google Play, through Promote |
| GitHub Releases | Everyone else |

`.github/workflows/ci.yml` runs the tests and both release builds on every push to `main` and every pull request.

## Before the app is public
Version 1.0.0 (10000) was uploaded by hand on 27 December 2026, because Google's upload service only accepts an app that already has a build.

Until the app has been published once, Google only takes drafts, and you roll each one out in Play Console. After that, set the repository variable `PLAY_STATUS` to `completed`, so uploads reach your testers at once.

## Secrets on GitHub
| Name | What |
|---|---|
| `UPLOAD_KEY_BASE64` | The upload key file, as base64 |
| `UPLOAD_KEY_PASSWORD` | Its password. The key's alias is `upload` |
| `APK_KEY_BASE64` | The key file for the APKs on GitHub, as base64 |
| `APK_KEY_PASSWORD` | Its password. The key's alias is `github` |
| `PLAY_SERVICE_ACCOUNT_JSON` | Key of a Google service account that may release this app to testing tracks. Promote also needs the permission to release to production |

## Keys
Google signs what people get from Google Play with a key that Google keeps. The upload key only proves that an upload is ours, and Google can replace it.

**Nobody can replace the key for GitHub.** Without it, people who installed from GitHub can never update again without uninstalling. Keep a copy of the file and its password in a safe place away from this computer.

## On your computer
Copy `keystore.properties.example` to `keystore.properties` and fill it in. Git ignores it. Then:

```bash
./gradlew :app:bundlePlayRelease
```

The bundle is `app/build/outputs/bundle/playRelease/app-play-release.aab`. Without a key, release builds are signed with the debug key, which Google Play refuses.
