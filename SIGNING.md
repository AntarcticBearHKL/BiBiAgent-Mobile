# Signing

## Android

Debug builds use the local debug keystore:

```powershell
.\gradlew.bat :app:assembleDebug
adb install -r app\build\outputs\apk\debug\app-debug.apk
```

CI publishes `biibiagent-debug` / `android-debug` APK artifacts.

Release builds use the same local debug keystore so the release APK can be
installed over an existing debug install:

```powershell
.\gradlew.bat :app:assembleRelease
# app\build\outputs\apk\release\app-release.apk
```

### Android update channels (stable / beta)

The app's `设置 → 更新 → 下载测试版` switch controls which GitHub Releases are
eligible:

- **Off (stable)**: only normal releases are considered; prereleases and tags
  with a beta/rc/test suffix are ignored.
- **On (beta)**: both stable and beta releases are considered, picking the
  highest SemVer version. A final release outranks a beta/rc of the same base
  version.

Publish convention (always upload the signed `app-release.apk`):

```powershell
# Stable: normal release, vX.Y.Z, versionCode must increase.
gh release create v1.0.2 app\build\outputs\apk\release\app-release.apk `
  --title "BiiBiiAgent Mobile 1.0.2" --notes "正式版更新说明"

# Beta: prerelease, vX.Y.Z-beta.N, versionName "X.Y.Z-beta.N", versionCode higher than the last beta/stable.
gh release create v1.0.3-beta.1 app\build\outputs\apk\release\app-release.apk `
  --title "BiiBiiAgent Mobile 1.0.3 Beta 1" --prerelease --notes "测试版更新说明"
```

In the GitHub web UI, mark beta releases with **Set as a pre-release** (or
`--prerelease` in `gh`). Keep the numeric `versionCode` strictly increasing for
every published APK so Android can install it over the previous build and the
in-app updater can accept it.

## iOS

The `ios-native` GitHub Actions workflow builds an unsigned device IPA. The IPA
is published to the `ios-unsigned` release.

Local unsigned build (macOS):

```bash
cd ios-native
xcodegen generate
xcodebuild -project BiiBiiAgent.xcodeproj -scheme BiiBiiAgent \
  -configuration Release -sdk iphoneos \
  -destination 'generic/platform=iOS' \
  CODE_SIGNING_ALLOWED=NO CODE_SIGNING_REQUIRED=NO build
```

For a physical iPhone, open the generated project in Xcode, select the `BiiBiiAgent`
target, set your Personal Team and a unique bundle identifier, then Run. The
default bundle identifier is `com.biibiagent.app`.

The app uses the audio background mode for PiP/background playback. It does not
need a local network server or any web entitlements.
