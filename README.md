# BiiBiiAgent-Mobile

哔哔姬移动端 — native iOS + Android Bilibili video client. The app contains **no
WebView, HTML, CSS, JavaScript, local web server, or bundled web UI**.

- iOS: Swift, UIKit, AVFoundation, AVKit.
- Android: Java, Android Views, Media3/ExoPlayer.
- Both platforms use the same screen structure, labels, spacing, colours and
  interaction rules, documented in [NATIVE_SPEC.md](NATIVE_SPEC.md).

## Repository layout

| Path | Role |
| --- | --- |
| `ios-native/` | iOS app, XcodeGen project, Swift sources |
| `app/` | Android app, Gradle project, Java sources |
| `NATIVE_SPEC.md` | Shared product/design/behaviour contract |
| `ARCHITECTURE.md` | Native architecture and data flow |

## Implemented features

- Native vertical video feed with muted 360P previews, home card layout,
  magnitude-coloured play counts and 50pt avatar.
- Interactive toolbar: 72pt glass bar with an 18pt radius, mounted 8pt above
  the physical bottom, with a full-height selection highlight that touches the
  bar edges and springs between tabs with an icon bounce and haptic.
- Feed previews show a slim inset progress bar with an accent-blue played span
  and a glowing head on the focused card.
- Interactive navigation: finger-following left drawer (right drag opens,
  left drag closes, feed recedes live) and finger-following search open/close.
- Portrait player: the video opens centred and playing at full width with
  square edges over a full-screen live blurred copy of the same video, with the
  status bar visible, no progress panel until tapped, and full-screen danmaku;
  swipe up to pin the video below the status bar and reveal the redesigned
  comments, pull the comments down from the top to spring back to the centre
  stage, and swipe down on the centre stage to shrink and close with a rounded
  window.
- Rotates to the full-screen landscape player when the phone is physically
  rotated (device orientation drives the geometry request) and returns to
  portrait on close.
- Related-video panel on left swipe, using the home card feed; selecting a card
  replaces the current playback with no navigation stack.
- Video-details panel on right swipe, with 画质, 弹幕设置 and 循环模式 at the
  bottom; the old upward settings menu is gone.
- Native player: UGC progressive/DASH-capable source, PGC episodes, live HLS,
  quality/speed cycling, follow, 2x long-press, precision progress wheel,
  pull-down-to-window in landscape, comments, danmaku overlay and danmaku
  input.
- System PiP:
  - iOS AVKit inline PiP.
  - Android `onUserLeaveHint`.
  - Pulling the player closed never enters PiP.
- Native QR login (Bilibili passport), no web login page.
- Native search with drag tracking, hot-search list, live suggestions and
  result list.
- 推荐 / 关注 / 动态 / 养鱼 tabs.
- 我的 hub with account and modules: 热门, 排行, 番剧, 影视, 直播, 分区,
  收藏, 历史, 关注, 动态, 消息, 会员中心, 养鱼, 设置, 我的主页.
- Native module lists and pagination; UP space; season episode lists.
- Member centre with VIP status, daily experience tasks and recent exp log.
- Live player with a native WBI-signed WebSocket danmaku column.
- Comments with native input and one-tap nested reply lists, in a flat minimal
  layout with aligned avatars, semibold names, right-aligned relative times,
  generous line spacing and text-column separators; danmaku load/send/toggle.
- AI Agent page opened from the bottom Agent tab as a full-screen conversation:
  OpenCode Go chat completions (`deepseek-v4.1-flash`, streaming thinking and
  replies), desktop-style foldable tool calls/results, markdown rendering,
  saved local history and API-key settings; the conversational tool set covers
  Bilibili discovery, subtitles, danmaku, comments, frame contact-sheet clips,
  web search, account reads, workspace files, knowledge bases and poster drafts.
  Final replies are Markdown; a `video` fenced code block (one BVID per line)
  renders as the same native video row used by search results and opens the
  player on tap.
- Settings: theme system/light/dark, default quality, account, about.
- First-visit guides are mask overlays over the real pages instead of a
  standalone tutorial page: the home feed shows a gesture-only scrim that
  blocks taps and asks the user to swipe up to expand the real bottom toolbar
  live (swipe down closes); other pages spotlight the relevant real controls
  with a compact coach card. Settings › 外观 › 使用教程 replays any page guide
  or resets all first-visit markers.
- Light theme pure `#FFFFFF`; dark theme pure `#000000`.

The iPhone build is the current reference for the toolbar, drawer, search,
portrait player, related feed and details panel. Android keeps the same screen
model; the newest interactive/player changes are being ported to
`PlayerOverlay` and `GlassTabBarView`.

## Build

### Android

```powershell
.\gradlew.bat :app:assembleDebug
adb install -r app\build\outputs\apk\debug\app-debug.apk
```

### iOS

The unsigned IPA is built by `.github/workflows/ios-native.yml` on GitHub
Actions. Locally (macOS):

```bash
cd ios-native
xcodegen generate
xcodebuild -project BiiBiiAgent.xcodeproj -scheme BiiBiiAgent \
  -configuration Release -sdk iphoneos \
  -destination 'generic/platform=iOS' \
  CODE_SIGNING_ALLOWED=NO CODE_SIGNING_REQUIRED=NO build
```

For device installation, sign the app with your own team or use Sideloadly.
See [SIGNING.md](SIGNING.md).
