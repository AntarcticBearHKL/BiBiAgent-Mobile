# Native architecture

## Layers

```
iOS                                  Android
┌──────────────────────────┐         ┌──────────────────────────┐
│ UIKit view controllers   │         │ Activity + native Views  │
│ Feed / Player / Search   │         │ FeedView / PlayerOverlay │
├──────────────────────────┤         ├──────────────────────────┤
│ BiliAPI (async wrapper)  │         │ BiliApi / BiliExtras      │
│ BiiBiiAgentBiliClient          │         │ CookieStore               │
├──────────────────────────┤         ├──────────────────────────┤
│ VideoEngine (AVPlayer)   │         │ VideoEngine (ExoPlayer)   │
│ AVKit PiP                │         │ System PiP               │
└──────────────────────────┘         └──────────────────────────┘
```

There is no local HTTP server and no WebView in either platform. UI code calls
the Bilibili clients and native players directly.

## iOS

- `BiiBiiAgentApp.swift` — `AppDelegate`, window, audio session.
- `RootViewController.swift` — tab container and player presentation.
- `FeedViewController.swift` — vertical paging feed, preview autoplay, toolbar
  hide/show, left-swipe search gesture.
- `VideoCardCell.swift` — edge-to-edge card, dark glass panel, avatar, footer.
- `PlayerViewController.swift` — full-screen player, pull-down window, scrub
  wheel, long-press 2x, comments.
- `VideoEngine.swift` — `AVPlayer`, progressive media, KVO progress, looping,
  AVKit PiP.
- `BiliAPI.swift` — async facade over `BiiBiiAgentBiliClient`.
- `LoginViewController.swift` — native QR login using CoreImage.
- `SearchViewController.swift`, `VideoListViewController.swift`,
  `SettingsViewController.swift`, `CommentsViewController.swift`.
- `Theme.swift` / `ThemeManager.swift` — pure white/black palette and dynamic
  colours.

Media URLs are requested through `BiiBiiAgentBiliClient.playLow` (360P preview) and
`playQuality` (720P/1080P progressive). `AVURLAssetHTTPHeaderFieldsKey` carries
the Bilibili Referer/Origin/User-Agent/Cookie headers. No proxy is used.

## Android

- `MainActivity.java` — native root, tab switching, player overlay, PiP.
- `FeedView.java` — `ViewPager2`-free home `RecyclerView` (single column or
  two-column grid), search drag, pagination, frictionless cruising.
- `HomeCardView.java` / `HomeGridCardView.java` — large and compact cards.
- `PlayerOverlay.java` — portrait player page with drag-anywhere scrubbing,
  frosted seek bubble/loading pill, edge-faded wheel, history resume, and the
  floating detail/comments/recommendations dock.
- `PlayerDetailView.java` — cover/meta card, stacked owner deck, actions,
  playback settings, description, `UP最新视频` / `UP最赞视频`.
- `CommentsPanelView.java` — embedded comments with the 50/50 header, IP
  location, inline replies, image strip and pinch/double-tap viewer.
- `OwnerDeckView.java` — circular multi-UP card deck and follow controls.
- `FollowStore.java` / `WatchStore.java` — shared follow and progress ledgers.
- `RelatedView.java` — related-video page.
- `FrictionlessSettings.java` — 150dp/s base cruise settings.
- `VideoEngine.java` — ExoPlayer + Media3; direct CDN requests with headers.
- `BiliApi.java` / `BiliExtras.java` / `CookieStore.java` — API and session.
- `LoginDialog.java` — native QR login using ZXing.
- `SearchView.java`, `VideoListView.java`, `VideoRowAdapter.java`,
  `GlassTabBarView.java`, `NativeTheme.java`.

## Playback flow

1. Feed loads recommendation JSON from the native API client.
2. The focused card resolves a 360P progressive URL (`qn=16`) and attaches a
   native player view inside the card. Preview is muted and loops. Grid mode
   skips the inline preview.
3. Tapping the card resolves 720P/1080P progressive media and opens the
   portrait player page. Playback resumes from the saved position, or from the
   last watched position carried by the feed item; the final three seconds
   restart at the beginning.
4. The page under the stage switches between detail, comments and related via
   the glass dock; detail loads the owner deck and both UP recommendation
   pools. Opening the UP profile pauses the player and returning resumes it.
5. Pulling down (or the back key) saves progress and returns to the feed.
6. Backgrounding while playing:
   - iOS AVKit starts PiP automatically from the inline layer.
   - Android `onUserLeaveHint` calls `enterPictureInPictureMode` only when the
     main player is playing.
7. Restoring from PiP returns to the player. Closing PiP stops playback.

## Theming

`NativeTheme` / `Theme` expose pure white (`#FFFFFF`) and pure black (`#000000`)
backgrounds, neutral glass panels and dynamic foreground colours. Media overlays
use a dark material so white text stays readable over bright video. The theme
choice is stored in native preferences.

## Data and auth

Cookies are stored in the native cookie stores (`UserDefaults` on iOS,
`SharedPreferences` on Android). QR login polls the Bilibili passport endpoint,
imports the returned `SESSDATA`/`bili_jct`/`DedeUserID` cookies, and never opens
a web login page.
