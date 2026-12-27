# Releasing

## A new version
1. Raise `tagalong.version` in `gradle.properties`, for example to `1.0.1`. Google Play's version code follows from it: `1.0.1` becomes `10001`.
2. Commit, then tag it and push both:

   ```bash
   git tag v1.0.1 && git push origin main v1.0.1
   ```

3. `.github/workflows/release.yml` runs all tests, builds and signs the `play` bundle, and uploads it to **internal testing**. It stops when the tag and the version differ.
4. Move it on to more people by hand in Play Console.

`.github/workflows/ci.yml` runs the tests and both release builds on every push to `main` and every pull request.

## First upload
Google's upload service only accepts an app that already has a build. So upload the first bundle by hand in Play Console, under Internal testing. That version code is then used up, and the first tag must be a higher version.

Until the app has been published once, Google only takes drafts, and you roll each one out in Play Console. After that, set the repository variable `PLAY_STATUS` to `completed`, so uploads reach your testers at once.

## Secrets on GitHub
| Name | What |
|---|---|
| `UPLOAD_KEY_BASE64` | The upload key file, as base64 |
| `UPLOAD_KEY_PASSWORD` | Its password. The key's alias is `upload` |
| `PLAY_SERVICE_ACCOUNT_JSON` | Key of a Google service account that may release this app to testing tracks, and nothing more |

## On your computer
Copy `keystore.properties.example` to `keystore.properties` and fill it in. Git ignores it. Then:

```bash
./gradlew :app:bundlePlayRelease
```

The bundle is `app/build/outputs/bundle/playRelease/app-play-release.aab`. Without a key, release builds are signed with the debug key, which Google Play refuses.
