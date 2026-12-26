import AVFoundation
import AVKit
import QuartzCore
import UIKit

struct VideoLoadStatus {
  enum Phase {
    case connecting
    case buffering
    case preparing
    case playing
    case idle
  }

  var phase: Phase
  var bytesPerSecond: Double

  var isActive: Bool {
    phase == .connecting || phase == .buffering || phase == .preparing
  }
}

struct VideoLoadFeedback {
  var active: Bool
  var stage: String
  var detail: String
}

struct VideoLoadInfo {
  var title: String
  var speed: Double
  var bitrate: Double
  var host: String?
  var quality: String
  var buffered: Double = 0
  var stage: String = ""
  var elapsed: Double = 0

  var headline: String {
    return quality.isEmpty ? title : "\(title) · \(quality)"
  }

  var detail: String {
    var parts: [String] = []
    if elapsed > 0 {
      parts.append(String(format: "已等待 %.1fs", elapsed))
    }
    if speed > 1000 {
      parts.append(String(format: "下载 %.1f Mbps", speed * 8 / 1_000_000))
    }
    if bitrate > 0 {
      parts.append(String(format: "码率 %.1f Mbps", bitrate / 1_000_000))
      parts.append(String(format: "建议 ≥ %.1f Mbps", bitrate * 2 / 1_000_000))
    }
    if buffered > 0.3 {
      parts.append(String(format: "缓冲 %.1fs", buffered))
    }
    var lines: [String] = []
    let first = parts.joined(separator: " · ")
    if !first.isEmpty { lines.append(first) }
    if let host = host, !host.isEmpty {
      lines.append("CDN \(host)")
    }
    return lines.joined(separator: "\n")
  }
}

final class VideoEngine: NSObject {
  let player = AVPlayer()
  let playerLayer: AVPlayerLayer
  private let traceName: String
  private var installStartedAt: TimeInterval = 0
  private var loggedPlaying = false
  private var loggedBufferStart = false
  private var loggedAudioStart = false
  private var pendingPlayForAudio = false
  private var startWithoutAudioGate = false
  private var audioGateTimeout: DispatchWorkItem?

  var onTime: ((Double, Double) -> Void)?
  var onPlaying: ((Bool) -> Void)?
  var onReady: (() -> Void)?
  var onError: ((String) -> Void)?
  var onLoadStatus: ((VideoLoadStatus) -> Void)?
  var onLoadInfo: ((VideoLoadInfo) -> Void)?
  /// Set by the player while it is resolving a URL or switching quality, so
  /// the HUD can explain the wait instead of showing a generic spinner.
  var loadStageNote: String?
  var onEnd: (() -> Void)?
  var onPipStart: (() -> Void)?
  var onPipClose: (() -> Void)?
  var onPipRestore: (() -> Void)?

  private var timeObserver: Any?
  private var statusObservation: NSKeyValueObservation?
  private var bufferObservation: NSKeyValueObservation?
  private var keepUpObservation: NSKeyValueObservation?
  private var rateObservation: NSKeyValueObservation?
  private var lastBufferEmpty: Bool?
  private var lastKeepUp: Bool?
  private var endObserver: NSObjectProtocol?
  private var backgroundObserver: NSObjectProtocol?
  private var pipController: AVPictureInPictureController?
  private var pipDelegate: PictureInPictureDelegate?
  private var restoringProgrammatically = false
  private var backupURLs: [String] = []
  private var useLocalProxy = true
  private var useResourceLoader = true
  private var useHLS = false
  private var usingLoader = false
  private var isPreload = false
  private var proxyVideoToken: String?
  private var proxyAudioToken: String?
  private var audioPlayer: AVPlayer?
  private var audioItem: AVPlayerItem?
  private var audioStatusObservation: NSKeyValueObservation?
  private var audioBackupURLs: [String] = []
  private var wantsSeparateAudio = false
  /// The video track must be ready before the independent audio player is
  /// allowed to start. Otherwise a quality switch or a slow video track shows
  /// the poster/spinner while the audio is already playing.
  private var videoReady = false
  /// Set while a new quality is being resolved; prevents the progress sync
  /// from immediately restarting the just-paused audio.
  private var audioSuspended = false
  private var wantsMuted = false
  private var loop = false
  private var shouldAutoplay = false
  private var userPaused = false
  private var startAt: Double = 0
  private(set) var isPreparingStart = false
  private var onPreparedForPlayback: (() -> Void)?
  private var headers: [String: String] = [:]
  private var restoringFromPip = false
  private var loadPhase: VideoLoadStatus.Phase = .idle
  private var speedTimer: Timer?
  private var lastBytes: Double = 0
  private var hasBytesSample = false
  private var lastSpeedSample: CFTimeInterval = 0
  private var smoothedSpeed: Double = 0
  private var videoBitrate: Double = 0
  private var videoQualityLabel = ""
  private var currentVideoURL = ""

  init(name: String = "engine") {
    traceName = name
    playerLayer = AVPlayerLayer(player: player)
    playerLayer.videoGravity = .resizeAspect
    super.init()
    player.actionAtItemEnd = .none
    // Start as soon as one second is buffered; do not let AVPlayer's
    // conservative stall heuristic hold a ready item at rate 0.
    player.automaticallyWaitsToMinimizeStalling = false
    // Keep the audio track alive when the screen locks. Without this the
    // video player is paused by the system and the lock-screen card turns
    // into a play button even though the app has the audio background mode.
    player.audiovisualBackgroundPlaybackPolicy = .continuesIfPossible
    addPeriodicObserver()
    // Do not auto-enter PiP when the screen locks: the lock-screen Now
    // Playing card owns playback there, and PiP would replace it. The manual
    // PiP button still calls startPipNow().
  }

  deinit {
    BiiBiiAgentMediaProxy.shared.release(token: proxyVideoToken)
    BiiBiiAgentMediaProxy.shared.release(token: proxyAudioToken)
    if let observer = timeObserver {
      player.removeTimeObserver(observer)
    }
    if let observer = endObserver {
      NotificationCenter.default.removeObserver(observer)
    }
    if let observer = backgroundObserver {
      NotificationCenter.default.removeObserver(observer)
    }
    statusObservation?.invalidate()
    bufferObservation?.invalidate()
    keepUpObservation?.invalidate()
    rateObservation?.invalidate()
    audioStatusObservation?.invalidate()
    speedTimer?.invalidate()
  }

  var isPlaying: Bool {
    return player.timeControlStatus == .playing
  }

  var isUserPaused: Bool { userPaused }

  var currentTime: Double {
    let value = player.currentTime().seconds
    return value.isFinite ? value : 0
  }

  /// DASH uses a separate audio player. When the screen locks the video
  /// player can be paused by the system while audio keeps going, so the lock
  /// screen clock follows the track that is actually audible.
  var playbackTime: Double {
    if wantsSeparateAudio, let audio = audioPlayer {
      let value = audio.currentTime().seconds
      if value.isFinite { return value }
    }
    return currentTime
  }

  var isAudiblePlaying: Bool {
    if wantsSeparateAudio, let audio = audioPlayer,
       audio.timeControlStatus == .playing {
      return true
    }
    return isPlaying
  }

  var duration: Double {
    let value = player.currentItem?.duration.seconds ?? 0
    return value.isFinite ? value : 0
  }

  var videoAspect: CGFloat {
    guard let size = player.currentItem?.presentationSize,
          size.width > 1, size.height > 1 else {
      return 16.0 / 9.0
    }
    return size.width / size.height
  }

  func load(
    url: String,
    backup: String = "",
    backups: [String] = [],
    audio: String = "",
    audioBackup: String = "",
    audioBackups: [String] = [],
    headers: [String: String],
    autoplay: Bool,
    muted: Bool,
    loop: Bool,
    startAt: Double = 0,
    isPreload: Bool = false,
    bitrate: Double = 0,
    qualityLabel: String = ""
  ) {
    self.headers = headers
    self.loop = loop
    self.shouldAutoplay = autoplay
    self.userPaused = false
    self.wantsMuted = muted
    self.startAt = max(0, startAt)
    self.isPreload = isPreload
    // AVPlayer's native HTTP loader probes the tail/index correctly; the
    // custom resource loader makes long files read sequentially from zero.
    // Put the shared multi-thread chunk cache behind a localhost HTTP Range
    // server so the player can jump to the index and still use every
    // connection for the bytes it actually needs.
    self.useLocalProxy = true
    self.useResourceLoader = true
    // A separate audio track means this is a DASH fMP4 pair. Wrap the video
    // track in a local HLS playlist so AVPlayer can start at the first
    // fragment instead of downloading the whole .m4s.
    self.useHLS = !audio.isEmpty
    self.videoBitrate = max(0, bitrate)
    self.videoQualityLabel = qualityLabel
    self.videoReady = false
    self.audioSuspended = false
    self.pendingPlayForAudio = false
    self.startWithoutAudioGate = false
    audioGateTimeout?.cancel()
    audioGateTimeout = nil
    BiiBiiAgentMediaProxy.shared.release(token: proxyVideoToken)
    BiiBiiAgentMediaProxy.shared.release(token: proxyAudioToken)
    proxyVideoToken = nil
    proxyAudioToken = nil
    // A reload must never leave the previous track's audio running while the
    // new video track is still showing its poster/spinner.
    player.pause()
    audioPlayer?.pause()
    isPreparingStart = self.startAt > 0.01
    onPreparedForPlayback = nil
    var chain: [String] = []
    for value in ([backup] + backups) where !value.isEmpty && value != url
      && !chain.contains(value) {
      chain.append(value)
    }
    self.backupURLs = chain
    player.isMuted = muted
    if audio.isEmpty {
      teardownAudio()
    } else {
      installAudio(url: audio, backup: audioBackup, backups: audioBackups)
    }
    install(url: url)
  }

  private func mediaAsset(
    for mediaURL: URL,
    contentType: String,
    backups: [String],
    prefetchAudio: Bool = false
  ) -> AVURLAsset {
    let path = mediaURL.path.lowercased()
    let isManifest = path.hasSuffix(".m3u8") || path.hasSuffix(".mpd")
      || contentType.lowercased().contains("mpegurl")
    if useLocalProxy, !isManifest,
       mediaURL.scheme == "http" || mediaURL.scheme == "https" {
      // Wrap the separate audio DASH track in the same local HLS playlist as
      // the video: AVPlayer then starts from the first audio fragment instead
      // of requesting and parsing the whole m4a before it reports ready.
      let hls = useHLS
      if let local = BiiBiiAgentMediaProxy.shared.localURL(
        for: [mediaURL.absoluteString] + backups,
        headers: headers,
        contentType: contentType,
        preload: prefetchAudio ? false : isPreload,
        hls: hls) {
        BiiBiiAgentTrace.mark(
          "media",
          "\(traceName) proxy asset hls=\(hls) host=\(mediaURL.host ?? "?")")
        return AVURLAsset(url: local, options: [
          "AVURLAssetOutOfBandMIMETypeKey":
            hls ? "application/vnd.apple.mpegurl" : contentType,
        ])
      }
      useLocalProxy = false
    }
    if useResourceLoader, !isManifest,
       mediaURL.scheme == "http" || mediaURL.scheme == "https" {
      BiiBiiAgentTrace.mark(
        "media", "\(traceName) loader asset host=\(mediaURL.host ?? "?")")
      let loader = isPreload
        ? BiiBiiAgentMediaLoader.shared : BiiBiiAgentMediaLoader.priority
      return loader.asset(
        for: mediaURL, headers: headers, contentType: contentType,
        priority: isPreload ? 1 : 0)
    }
    return AVURLAsset(url: mediaURL, options: [
      "AVURLAssetHTTPHeaderFieldsKey": headers,
      "AVURLAssetOutOfBandMIMETypeKey": contentType,
      "AVURLAssetAllowsExpensiveNetworkAccess": true,
      "AVURLAssetAllowsConstrainedNetworkAccess": true,
    ])
  }

  private func canFallbackFromProxy(_ url: String) -> Bool {
    guard useLocalProxy, let mediaURL = URL(string: url),
          mediaURL.scheme == "http" || mediaURL.scheme == "https" else {
      return false
    }
    return true
  }

  private func installAudio(
    url: String,
    backup: String,
    backups: [String]
  ) {
    guard let mediaURL = URL(string: url), !url.isEmpty else {
      teardownAudio()
      return
    }
    var chain: [String] = []
    for value in ([backup] + backups) where !value.isEmpty && value != url
      && !chain.contains(value) {
      chain.append(value)
    }
    audioBackupURLs = chain
    BiiBiiAgentTrace.mark(
      "media", "\(traceName) audio install host=\(mediaURL.host ?? "?")")
    setupAudioItem(url: url)
  }

  /// Bilibili DASH delivers picture and sound as two independent fragmented
  /// MP4 tracks, which AVPlayer cannot merge. The video player stays muted and
  /// a second player carries the audio; both are kept on one timeline.
  private func setupAudioItem(url: String) {
    guard let mediaURL = URL(string: url), !url.isEmpty else { return }
    let audioStarted = BiiBiiAgentTrace.now
    audioStatusObservation?.invalidate()
    BiiBiiAgentMediaProxy.shared.release(token: proxyAudioToken)
    proxyAudioToken = nil
    let asset = mediaAsset(
      for: mediaURL, contentType: "audio/mp4", backups: audioBackupURLs,
      prefetchAudio: !isPreload)
    if asset.url.host == "127.0.0.1" {
      proxyAudioToken = asset.url.deletingPathExtension().lastPathComponent
    }
    let item = AVPlayerItem(asset: asset)
    item.preferredForwardBufferDuration = 1
    audioItem = item
    let audio = audioPlayer ?? AVPlayer()
    audio.actionAtItemEnd = .none
    audio.audiovisualBackgroundPlaybackPolicy = .continuesIfPossible
    // The audio track is small and must not sit in "waiting to minimize
    // stalling" while the HLS picture is already on screen. Start it the
    // moment it is ready and let syncAudio keep it on the video clock.
    audio.automaticallyWaitsToMinimizeStalling = false
    audioPlayer = audio
    audio.isMuted = wantsMuted
    wantsSeparateAudio = true
    player.isMuted = true
    audio.replaceCurrentItem(with: item)
    // Replacing an item on a playing AVPlayer keeps the player's rate. Force
    // the audio to stay silent until the video item becomes ready.
    audio.pause()
    audioStatusObservation = item.observe(\.status, options: [.new, .initial]) {
      [weak self] observed, _ in
      guard let self = self else { return }
      if observed.status == .readyToPlay {
        DispatchQueue.main.async {
          guard self.audioPlayer?.currentItem === observed else { return }
          BiiBiiAgentTrace.mark(
            "media",
            "\(self.traceName) audio ready \(BiiBiiAgentTrace.since(audioStarted))")
          let target = self.player.currentTime()
          if target.seconds.isFinite, target.seconds > 0.05 {
            observed.seek(
              to: target,
              toleranceBefore: CMTime(seconds: 0.1, preferredTimescale: 600),
              toleranceAfter: CMTime(seconds: 0.1, preferredTimescale: 600),
              completionHandler: { _ in }
            )
          }
          if self.videoReady, !self.audioSuspended,
             (self.pendingPlayForAudio ||
              self.player.timeControlStatus == .playing) {
            self.startPlaybackNow()
          }
        }
      } else if observed.status == .failed {
        DispatchQueue.main.async {
          guard self.audioPlayer?.currentItem === observed else { return }
          if self.canFallbackFromProxy(url) {
            self.useLocalProxy = false
            BiiBiiAgentTrace.mark(
              "media", "\(self.traceName) audio proxy failed, retry direct")
            self.setupAudioItem(url: url)
            return
          }
          if !self.audioBackupURLs.isEmpty {
            let next = self.audioBackupURLs.removeFirst()
            BiiBiiAgentTrace.mark(
              "media", "\(self.traceName) audio retry host=\(URL(string: next)?.host ?? "?")")
            self.setupAudioItem(url: next)
          } else {
            BiiBiiAgentTrace.mark(
              "media",
              "\(self.traceName) audio failed: \(observed.error?.localizedDescription ?? "?")")
            self.wantsSeparateAudio = false
            self.audioPlayer?.replaceCurrentItem(with: nil)
            self.player.isMuted = self.wantsMuted
          }
        }
      }
    }
  }

  private func teardownAudio() {
    audioStatusObservation?.invalidate()
    audioStatusObservation = nil
    audioPlayer?.pause()
    audioPlayer?.replaceCurrentItem(with: nil)
    audioPlayer = nil
    audioItem = nil
    audioBackupURLs = []
    wantsSeparateAudio = false
    player.isMuted = wantsMuted
  }

  private func resumeAudio() {
    guard !audioSuspended, videoReady, let audio = audioPlayer,
          let item = audio.currentItem,
          item.status == .readyToPlay else { return }
    audio.play()
    if player.rate > 0.01 {
      audio.rate = player.rate
    }
    if !loggedAudioStart {
      loggedAudioStart = true
      BiiBiiAgentTrace.mark(
        "media",
        "\(traceName) audio start at=\(String(format: "%.2f", player.currentTime().seconds)) \(BiiBiiAgentTrace.since(installStartedAt))")
    }
  }

  private var isAudioReady: Bool {
    return audioPlayer?.currentItem?.status == .readyToPlay
  }

  /// True while a separate audio track exists but has not finished preparing.
  /// The picture must not start before it, otherwise the feed shows a moving
  /// video with no sound for several seconds.
  private var needsAudioGate: Bool {
    return wantsSeparateAudio && audioPlayer?.currentItem != nil && !isAudioReady
  }

  private func armAudioGateTimeout() {
    audioGateTimeout?.cancel()
    let work = DispatchWorkItem { [weak self] in
      guard let self = self, self.pendingPlayForAudio else { return }
      BiiBiiAgentTrace.mark(
        "media", "\(self.traceName) audio gate timeout; start video")
      self.startPlaybackNow()
    }
    audioGateTimeout = work
    DispatchQueue.main.asyncAfter(deadline: .now() + 1.0, execute: work)
  }

  private func startPlaybackNow() {
    guard shouldAutoplay, !userPaused else { return }
    pendingPlayForAudio = false
    audioGateTimeout?.cancel()
    audioGateTimeout = nil
    player.play()
    resumeAudio()
  }

  private func syncAudio(videoTime: Double) {
    guard let audio = audioPlayer, let item = audio.currentItem,
          item.status == .readyToPlay else { return }
    guard !audioSuspended, videoReady else {
      if audio.timeControlStatus == .playing { audio.pause() }
      return
    }
    let playing = player.timeControlStatus == .playing
    if playing {
      if audio.timeControlStatus != .playing {
        resumeAudio()
      }
      let audioTime = audio.currentTime().seconds
      if audioTime.isFinite, abs(audioTime - videoTime) > 0.35 {
        audio.seek(
          to: CMTime(seconds: videoTime, preferredTimescale: 600),
          toleranceBefore: CMTime(seconds: 0.05, preferredTimescale: 600),
          toleranceAfter: CMTime(seconds: 0.05, preferredTimescale: 600),
          completionHandler: { _ in }
        )
      }
    } else if audio.timeControlStatus == .playing {
      audio.pause()
    }
  }

  private func install(url: String) {
    guard let mediaURL = URL(string: url), !url.isEmpty else {
      onError?("播放地址为空")
      return
    }
    statusObservation?.invalidate()
    bufferObservation?.invalidate()
    keepUpObservation?.invalidate()
    if let observer = endObserver {
      NotificationCenter.default.removeObserver(observer)
      endObserver = nil
    }
    resetSpeed()
    loadStageNote = nil
    publish(.buffering)
    videoReady = false
    audioPlayer?.pause()
    installStartedAt = BiiBiiAgentTrace.now
    loggedPlaying = false
    loggedBufferStart = false
    loggedAudioStart = false
    lastBufferEmpty = nil
    lastKeepUp = nil
    BiiBiiAgentTrace.mark("media", "\(traceName) install host=\(mediaURL.host ?? "?") startAt=\(String(format: "%.1f", startAt))")
    currentVideoURL = url
    BiiBiiAgentMediaProxy.shared.release(token: proxyVideoToken)
    proxyVideoToken = nil
    let asset = mediaAsset(
      for: mediaURL, contentType: "video/mp4", backups: backupURLs)
    if asset.url.host == "127.0.0.1" {
      proxyVideoToken = asset.url.deletingPathExtension().lastPathComponent
    }
    let item = AVPlayerItem(asset: asset)
    usingLoader = asset.url.scheme == "biibiagentmedia"
    item.preferredForwardBufferDuration = 1
    // No total-time watchdog: the loader reports real HTTP/session errors, and
    // a healthy transfer must never be killed just because AVPlayer needs a
    // few more seconds to parse a large file.
    // Temporary start-up diagnostics. The poll runs off the main queue so a
    // busy UI cannot delay the measurements, and never calls a blocking
    // AVAsset property. The heartbeat reports how long the main queue was
    // unavailable while the player was loading.
    let pollQueue = DispatchQueue(label: "biibiagent.media.startup.poll")
    let poll = DispatchSource.makeTimerSource(queue: pollQueue)
    var lastStatus = -1
    var polls = 0
    poll.schedule(deadline: .now() + 0.4, repeating: 0.4,
                  leeway: .milliseconds(80))
    poll.setEventHandler { [weak self, weak item] in
      guard let self = self, let item = item,
            self.player.currentItem === item else {
        poll.cancel()
        return
      }
      polls += 1
      let status = item.status.rawValue
      if status != lastStatus || status == 1 || polls >= 20 {
        lastStatus = status
        let seconds = item.duration.seconds
        let duration = seconds.isFinite
          ? String(format: "%.1f", seconds) : "nan"
        let log = item.accessLog()?.events.last
        BiiBiiAgentTrace.mark(
          "media",
          "\(self.traceName) poll t=\(BiiBiiAgentTrace.since(self.installStartedAt)) " +
          "status=\(status) dur=\(duration) bytes=\(log?.numberOfBytesTransferred ?? 0)")
      }
      if status == 1 || polls >= 20 { poll.cancel() }
    }
    poll.resume()
    let heartbeatQueue = DispatchQueue(label: "biibiagent.media.startup.heartbeat")
    let heartbeat = DispatchSource.makeTimerSource(queue: heartbeatQueue)
    heartbeat.schedule(deadline: .now() + 0.2, repeating: 0.2,
                       leeway: .milliseconds(50))
    heartbeat.setEventHandler {
      let sent = CACurrentMediaTime()
      DispatchQueue.main.async {
        let lag = CACurrentMediaTime() - sent
        if lag > 0.2 {
          BiiBiiAgentTrace.mark("media", "main stall \(Int(lag * 1000))ms")
        }
      }
    }
    heartbeat.resume()
    DispatchQueue.main.asyncAfter(deadline: .now() + 13) { heartbeat.cancel() }
    let diagnose = DispatchWorkItem { [weak self, weak item] in
      guard let self = self, let item = item,
            self.player.currentItem === item else { return }
      let error = item.error.map {
        "\(($0 as NSError).domain)/\(($0 as NSError).code) \($0.localizedDescription)"
      } ?? "-"
      let audio = self.audioItem.map {
        "\($0.status.rawValue)/\($0.error?.localizedDescription ?? "-")"
      } ?? "none"
      BiiBiiAgentTrace.mark(
        "media",
        "\(self.traceName) diag item=\(item.status.rawValue) err=\(error) tcs=\(self.player.timeControlStatus.rawValue) wait=\(self.player.reasonForWaitingToPlay?.rawValue ?? "-") audio=\(audio)")
    }
    DispatchQueue.main.asyncAfter(deadline: .now() + 10, execute: diagnose)
    statusObservation = item.observe(\.status, options: [.new, .initial]) { [weak self] observed, _ in
      guard let self = self else { return }
      if observed.status == .readyToPlay {
        guard self.player.currentItem === observed else { return }
        BiiBiiAgentTrace.mark(
          "media",
          "\(self.traceName) ready duration=\(String(format: "%.1f", observed.duration.seconds)) \(BiiBiiAgentTrace.since(self.installStartedAt))")
        if let event = observed.accessLog()?.events.last {
          BiiBiiAgentTrace.mark(
            "media",
            "\(self.traceName) accessLog bytes=\(event.numberOfBytesTransferred) bitrate=\(Int(event.observedBitrate)) server=\(event.serverAddress ?? "-")")
        }
        DispatchQueue.main.async {
          self.videoReady = true
          self.publish(.buffering)
          var start = self.startAt
          let duration = observed.duration.seconds
          if duration.isFinite, duration > 0 {
            start = min(start, max(0, duration - 0.5))
          }
          self.startAt = 0
          let finish = {
            guard self.player.currentItem === item else { return }
            self.isPreparingStart = false
            let prepared = self.onPreparedForPlayback
            self.onPreparedForPlayback = nil
            prepared?()
            self.onReady?()
            if self.userPaused {
              self.player.pause()
              self.publish(.idle)
            } else if self.shouldAutoplay {
              if self.needsAudioGate, !self.startWithoutAudioGate {
                self.player.pause()
                self.pendingPlayForAudio = true
                self.armAudioGateTimeout()
              } else {
                self.startPlaybackNow()
              }
            }
          }
          if start > 0 {
            self.player.seek(
              to: CMTime(seconds: start, preferredTimescale: 600),
              toleranceBefore: CMTime(seconds: 0.3, preferredTimescale: 600),
              toleranceAfter: CMTime(seconds: 0.3, preferredTimescale: 600)
            ) { _ in
              DispatchQueue.main.async(execute: finish)
            }
          } else {
            finish()
          }
        }
      } else if observed.status == .failed {
        guard self.player.currentItem === observed else { return }
        let error = observed.error.map {
          "\(($0 as NSError).domain)/\(($0 as NSError).code) \($0.localizedDescription)"
        } ?? "?"
        BiiBiiAgentTrace.mark(
          "media",
          "\(self.traceName) failed \(BiiBiiAgentTrace.since(self.installStartedAt)) \(error)")
        if let event = observed.errorLog()?.events.last {
          BiiBiiAgentTrace.mark(
            "media",
            "\(self.traceName) errorLog \(event.errorStatusCode) \(event.errorDomain) \(event.errorComment ?? "-")")
        }
        DispatchQueue.main.async {
          self.publish(.idle)
          self.videoReady = false
          self.audioPlayer?.pause()
          if self.isPreload {
            // A failed preload must stay failed. Retrying direct would pull
            // the whole file in the background and starve the video the
            // viewer is actually watching.
            self.isPreparingStart = false
            self.onPreparedForPlayback = nil
            self.onError?("preload failed")
            return
          }
          if self.usingLoader {
            self.useResourceLoader = false
            BiiBiiAgentTrace.mark(
              "media", "\(self.traceName) loader failed, retry direct")
            self.install(url: url)
            return
          }
          if self.canFallbackFromProxy(url) {
            self.useLocalProxy = false
            BiiBiiAgentTrace.mark(
              "media", "\(self.traceName) proxy failed, retry direct")
            self.install(url: url)
            return
          }
          if !self.backupURLs.isEmpty {
            let next = self.backupURLs.removeFirst()
            BiiBiiAgentTrace.mark("media", "\(self.traceName) retry backup host=\(URL(string: next)?.host ?? "?")")
            self.install(url: next)
          } else {
            self.isPreparingStart = false
            self.onPreparedForPlayback = nil
            self.onError?(observed.error?.localizedDescription ?? "播放失败")
          }
        }
      }
    }
    bufferObservation = item.observe(\.isPlaybackBufferEmpty, options: [.new]) {
      [weak self] observed, _ in
      DispatchQueue.main.async {
        guard let self = self, let current = self.player.currentItem,
              current === observed else { return }
        let empty = observed.isPlaybackBufferEmpty
        guard empty != self.lastBufferEmpty else { return }
        self.lastBufferEmpty = empty
        BiiBiiAgentTrace.mark(
          "media",
          "\(self.traceName) bufferEmpty=\(empty) \(BiiBiiAgentTrace.since(self.installStartedAt))")
      }
    }
    keepUpObservation = item.observe(\.isPlaybackLikelyToKeepUp, options: [.new]) {
      [weak self] observed, _ in
      DispatchQueue.main.async {
        guard let self = self, let current = self.player.currentItem,
              current === observed else { return }
        let keepUp = observed.isPlaybackLikelyToKeepUp
        guard keepUp != self.lastKeepUp else { return }
        self.lastKeepUp = keepUp
        BiiBiiAgentTrace.mark(
          "media",
          "\(self.traceName) keepUp=\(keepUp) \(BiiBiiAgentTrace.since(self.installStartedAt))")
      }
    }
    endObserver = NotificationCenter.default.addObserver(
      forName: .AVPlayerItemDidPlayToEndTime,
      object: item,
      queue: .main
    ) { [weak self] _ in
      guard let self = self else { return }
      if self.loop {
        self.player.seek(to: .zero)
        self.audioPlayer?.seek(to: .zero)
        self.player.play()
        self.resumeAudio()
      } else {
        self.audioPlayer?.pause()
        self.onEnd?()
      }
    }
    player.replaceCurrentItem(with: item)
    if shouldAutoplay, startAt <= 0.01, !needsAudioGate {
      player.playImmediately(atRate: 1)
    } else {
      // Never let AVPlayer run from zero while a resume seek is pending.
      player.pause()
    }
    if shouldAutoplay, needsAudioGate {
      // The audio track is installed but still preparing. Hold the picture
      // here so the first visible frame and the first sound arrive together.
      pendingPlayForAudio = true
      armAudioGateTimeout()
    }
    player.isMuted = wantsSeparateAudio ? true : wantsMuted
    if !shouldAutoplay {
      player.pause()
    }
  }

  private func addPeriodicObserver() {
    let interval = CMTime(seconds: 0.25, preferredTimescale: 600)
    timeObserver = player.addPeriodicTimeObserver(forInterval: interval, queue: .main) { [weak self] time in
      guard let self = self else { return }
      let seconds = time.seconds.isFinite ? time.seconds : 0
      self.onTime?(seconds, self.duration)
      self.onPlaying?(self.player.timeControlStatus == .playing)
      self.syncAudio(videoTime: seconds)
    }
    rateObservation = player.observe(\.timeControlStatus, options: [.new]) { [weak self] player, _ in
      DispatchQueue.main.async {
        guard let self = self else { return }
        if player.timeControlStatus == .playing,
           player.currentItem?.status == .readyToPlay,
           !self.loggedPlaying {
          self.loggedPlaying = true
          BiiBiiAgentTrace.mark(
            "media",
            "\(self.traceName) playbackStarted \(BiiBiiAgentTrace.since(self.installStartedAt))")
        }
        self.onPlaying?(player.timeControlStatus == .playing)
        self.refreshLoadPhase()
      }
    }
  }

  func refreshLoadStatus() {
    refreshLoadPhase()
  }

  private func refreshLoadPhase() {
    guard let item = player.currentItem else {
      if loadPhase != .idle { publish(.idle) }
      return
    }
    switch player.timeControlStatus {
    case .playing:
      if loadPhase != .playing { publish(.playing) }
    case .waitingToPlayAtSpecifiedRate:
      publish(item.status == .readyToPlay ? .buffering : .connecting)
    case .paused:
      if item.status != .readyToPlay {
        if loadPhase != .connecting { publish(.connecting) }
      } else if loadPhase == .buffering || loadPhase == .connecting
                  || loadPhase == .preparing {
        // Do not hide the HUD in the gap between readyToPlay and the first
        // frame (seek, audio sync, upgrade). Hide only when the viewer paused.
        publish(userPaused ? .idle : .preparing)
      }
    @unknown default:
      break
    }
  }

  private func publish(_ phase: VideoLoadStatus.Phase) {
    loadPhase = phase
    if phase == .buffering || phase == .connecting || phase == .preparing {
      startSpeedTimer()
    } else {
      stopSpeedTimer()
    }
    let speed = phase == .buffering || phase == .preparing ? smoothedSpeed : 0
    onLoadStatus?(VideoLoadStatus(phase: phase, bytesPerSecond: speed))
    publishInfo()
    if !isPreload {
      BiiBiiAgentMediaProxy.shared.setCurrentBuffering(
        phase == .buffering || phase == .connecting || phase == .preparing)
    }
  }

  private func loaderSpeed() -> Double {
    let url = currentVideoURL
    guard !url.isEmpty else { return 0 }
    let loader = (traceName == "preview" || traceName == "upgrade"
      || traceName == "immersive-preload")
      ? BiiBiiAgentMediaLoader.shared : BiiBiiAgentMediaLoader.priority
    return loader.speed(for: url) ?? 0
  }

  private func loaderBytes() -> Double {
    let url = currentVideoURL
    guard !url.isEmpty else { return 0 }
    let loader = (traceName == "preview" || traceName == "upgrade"
      || traceName == "immersive-preload")
      ? BiiBiiAgentMediaLoader.shared : BiiBiiAgentMediaLoader.priority
    return loader.bytes(for: url)
  }

  private func bufferedSeconds() -> Double {
    guard let item = player.currentItem else { return 0 }
    let current = player.currentTime().seconds
    guard current.isFinite else { return 0 }
    var forward: Double = 0
    for value in item.loadedTimeRanges {
      let range = value.timeRangeValue
      let start = range.start.seconds
      let end = start + range.duration.seconds
      guard start.isFinite, end.isFinite, end > current else { continue }
      forward += end - max(start, current)
    }
    return max(0, forward)
  }

  private func cacheSeconds() -> Double {
    // Report the player's real loaded range, not bytes downloaded by a
    // prefetcher. A huge "buffer" that AVPlayer cannot decode is misleading.
    return bufferedSeconds()
  }

  /// A snapshot the UI can poll while a video is loading. It is independent
  /// of the throttled onLoadInfo callback, so the HUD can always show what is
  /// happening before the first frame.
  func loadFeedback() -> VideoLoadFeedback {
    let active = loadPhase == .connecting || loadPhase == .buffering
      || loadPhase == .preparing
    let elapsed = installStartedAt > 0
      ? BiiBiiAgentTrace.now - installStartedAt : 0
    let metrics = BiiBiiAgentMediaProxy.shared.metrics(token: proxyVideoToken)
    let speed = metrics?.bytesPerSecond
      ?? (smoothedSpeed > 0 ? smoothedSpeed : loaderSpeed())
    var parts: [String] = []
    if elapsed > 0 {
      parts.append(String(format: "已等待 %.1fs", elapsed))
    }
    if speed > 1000 {
      parts.append(String(format: "下载 %.1f Mbps", speed * 8 / 1_000_000))
    }
    let downloaded = loaderBytes()
    if downloaded > 0 {
      parts.append(String(format: "已下载 %.1f MB", downloaded / 1_048_576))
    }
    if videoBitrate > 0 {
      parts.append(String(format: "码率 %.1f Mbps", videoBitrate / 1_000_000))
    }
    parts.append(String(format: "缓冲 %.1fs", cacheSeconds()))
    let host = metrics?.host ?? URL(string: currentVideoURL)?.host
    if let host = host, !host.isEmpty {
      parts.append("CDN \(host)")
    }
    return VideoLoadFeedback(
      active: active || !(loadStageNote ?? "").isEmpty,
      stage: currentLoadStage(),
      detail: parts.joined(separator: " · "))
  }

  private func currentLoadStage() -> String {
    if let note = loadStageNote, !note.isEmpty { return note }
    if let item = player.currentItem {
      if item.status != .readyToPlay {
        if let metrics = BiiBiiAgentMediaProxy.shared.metrics(token: proxyVideoToken),
           metrics.phase == .probing {
          return "正在选择 CDN…"
        }
        if proxyVideoToken != nil {
          return "正在读取视频索引…"
        }
        return "正在连接视频服务器…"
      }
      if let audio = audioItem, audio.status != .readyToPlay {
        return "正在同步音频…"
      }
      if player.timeControlStatus != .playing {
        return "正在准备起播…"
      }
    }
    return "正在加载…"
  }

  private func publishInfo() {
    guard loadPhase == .connecting || loadPhase == .buffering
            || loadPhase == .preparing else { return }
    let metrics = BiiBiiAgentMediaProxy.shared.metrics(token: proxyVideoToken)
    let speed = metrics?.bytesPerSecond
      ?? (smoothedSpeed > 0 ? smoothedSpeed : loaderSpeed())
    let host = metrics?.host ?? URL(string: currentVideoURL)?.host
    let buffered = cacheSeconds()
    let title: String
    if loadPhase == .connecting {
      let elapsed = BiiBiiAgentTrace.now - installStartedAt
      if speed > 1000 {
        title = "正在下载视频"
      } else if proxyVideoToken != nil, elapsed < 1.0 {
        title = "正在测试 CDN 线路"
      } else if metrics?.phase == .probing {
        title = "正在测试 CDN 线路"
      } else {
        title = "正在连接 CDN"
      }
    } else if loadPhase == .preparing {
      title = "正在准备起播"
    } else {
      title = speed > 1000 ? "正在下载视频" : "缓冲中"
    }
    onLoadInfo?(VideoLoadInfo(
      title: title,
      speed: speed,
      bitrate: videoBitrate,
      host: host,
      quality: videoQualityLabel,
      buffered: buffered,
      stage: currentLoadStage(),
      elapsed: installStartedAt > 0
        ? BiiBiiAgentTrace.now - installStartedAt : 0))
  }

  private func resetSpeed() {
    stopSpeedTimer()
    lastBytes = 0
    hasBytesSample = false
    lastSpeedSample = 0
    smoothedSpeed = 0
  }

  private func startSpeedTimer() {
    guard speedTimer == nil else { return }
    let timer = Timer(timeInterval: 0.5, repeats: true) { [weak self] _ in
      self?.sampleSpeed()
    }
    RunLoop.main.add(timer, forMode: .common)
    speedTimer = timer
    sampleSpeed()
  }

  private func stopSpeedTimer() {
    speedTimer?.invalidate()
    speedTimer = nil
  }

  private func sampleSpeed() {
    guard loadPhase == .buffering || loadPhase == .connecting,
          let item = player.currentItem else { return }
    // One second of decodable data is enough to start. AVPlayer may still
    // sit at rate 0 with isPlaybackLikelyToKeepUp == false; push it.
    if loadPhase == .buffering, !userPaused, shouldAutoplay,
       player.timeControlStatus != .playing,
       item.status == .readyToPlay,
       bufferedSeconds() >= 1.0 {
      if !loggedBufferStart {
        loggedBufferStart = true
        BiiBiiAgentTrace.mark(
          "media",
          "\(traceName) start at buffer=\(String(format: "%.2f", bufferedSeconds()))s")
      }
      player.play()
      resumeAudio()
    }
    let now = CACurrentMediaTime()
    var instant: Double = 0
    if let event = item.accessLog()?.events.last {
      let bytes = Double(event.numberOfBytesTransferred)
      if bytes > 0 {
        if hasBytesSample, now > lastSpeedSample, bytes >= lastBytes {
          instant = (bytes - lastBytes) / (now - lastSpeedSample)
        }
        lastBytes = bytes
        hasBytesSample = true
      }
      if instant <= 0, event.observedBitrate > 0 {
        instant = Double(event.observedBitrate) / 8.0
      }
    }
    if instant <= 0 {
      instant = loaderSpeed()
    }
    lastSpeedSample = now
    if instant > 0 {
      smoothedSpeed = smoothedSpeed > 0
        ? smoothedSpeed * 0.62 + instant * 0.38
        : instant
    }
    onLoadStatus?(VideoLoadStatus(phase: loadPhase, bytesPerSecond: smoothedSpeed))
    publishInfo()
  }

  func play(forceStart: Bool = false) {
    userPaused = false
    shouldAutoplay = true
    if forceStart {
      startWithoutAudioGate = true
    }
    if !startWithoutAudioGate, needsAudioGate {
      pendingPlayForAudio = true
      armAudioGateTimeout()
      return
    }
    startPlaybackNow()
  }

  /// Runs immediately when no resume seek is pending, otherwise after the
  /// initial seek has landed. Used by the handoff player so it never starts
  /// from zero before the saved position is applied.
  func whenPrepared(_ completion: @escaping () -> Void) {
    if isPreparingStart {
      onPreparedForPlayback = completion
    } else {
      completion()
    }
  }

  func pause() {
    userPaused = true
    shouldAutoplay = false
    pendingPlayForAudio = false
    audioGateTimeout?.cancel()
    audioGateTimeout = nil
    player.pause()
    audioPlayer?.pause()
  }

  /// Stop only the independent audio track, keeping the current picture and
  /// playback intent intact. Used while a new quality is being resolved.
  func suspendAudio() {
    audioSuspended = true
    audioPlayer?.pause()
  }

  /// Freeze the picture for an interactive scrub without recording a user
  /// pause. The matching play() resumes exactly as playback was before.
  func pauseForSeek() {
    player.pause()
    audioPlayer?.pause()
  }

  func toggle() {
    if isPlaying { pause() } else { play() }
  }

  func seek(to seconds: Double, resume: Bool = true, tolerance: Double = 0,
            completion: (() -> Void)? = nil) {
    let target = CMTime(seconds: max(0, seconds), preferredTimescale: 600)
    let slack = CMTime(seconds: max(0, tolerance), preferredTimescale: 600)
    let wasPlaying = isPlaying || player.rate > 0.01
    player.seek(to: target, toleranceBefore: slack, toleranceAfter: slack) { [weak self] _ in
      guard let self = self else {
        completion?()
        return
      }
      if resume, wasPlaying {
        self.player.play()
        self.resumeAudio()
      }
      completion?()
    }
    audioPlayer?.seek(
      to: target,
      toleranceBefore: CMTime(seconds: 0.05, preferredTimescale: 600),
      toleranceAfter: CMTime(seconds: 0.05, preferredTimescale: 600),
      completionHandler: { _ in }
    )
  }

  func setRate(_ rate: Float) {
    let value = max(0.1, min(4.0, rate))
    if player.timeControlStatus == .playing || player.rate > 0.01 {
      player.rate = value
      if audioPlayer?.timeControlStatus == .playing {
        audioPlayer?.rate = value
      }
    }
  }

  func setLoop(_ value: Bool) {
    loop = value
  }

  func setMuted(_ muted: Bool) {
    wantsMuted = muted
    player.isMuted = wantsSeparateAudio ? true : muted
    audioPlayer?.isMuted = muted
  }

  func enablePiP() {
    guard AVPictureInPictureController.isPictureInPictureSupported(),
          pipController == nil else { return }
    guard let controller = AVPictureInPictureController(playerLayer: playerLayer) else { return }
    let delegate = PictureInPictureDelegate(engine: self)
    controller.delegate = delegate
    controller.canStartPictureInPictureAutomaticallyFromInline = false
    pipController = controller
    pipDelegate = delegate
  }

  func startPipIfPossible() {
    startPipNow()
  }

  @discardableResult
  func startPipNow(requirePlaying: Bool = true) -> Bool {
    guard let controller = pipController,
          !requirePlaying || isPlaying,
          !controller.isPictureInPictureActive,
          controller.isPictureInPicturePossible else { return false }
    controller.startPictureInPicture()
    return true
  }

  var isPipActive: Bool {
    return pipController?.isPictureInPictureActive ?? false
  }

  func stopPipForRestore() {
    guard let controller = pipController, controller.isPictureInPictureActive else { return }
    restoringProgrammatically = true
    controller.stopPictureInPicture()
  }

  func stopPip() {
    guard let controller = pipController, controller.isPictureInPictureActive else { return }
    controller.stopPictureInPicture()
  }

  func stop() {
    pendingPlayForAudio = false
    audioGateTimeout?.cancel()
    audioGateTimeout = nil
    player.pause()
    player.replaceCurrentItem(with: nil)
    teardownAudio()
    shouldAutoplay = false
    isPreparingStart = false
    onPreparedForPlayback = nil
    resetSpeed()
    BiiBiiAgentMediaProxy.shared.release(token: proxyVideoToken)
    BiiBiiAgentMediaProxy.shared.release(token: proxyAudioToken)
    proxyVideoToken = nil
    proxyAudioToken = nil
    publish(.idle)
  }

  /// A preloaded engine keeps its cache but stops being a low-priority asset
  /// once the user swipes to it.
  func promoteToCurrent() {
    isPreload = false
    BiiBiiAgentMediaProxy.shared.promote(token: proxyVideoToken)
    BiiBiiAgentMediaProxy.shared.promote(token: proxyAudioToken)
  }

  fileprivate func pipWillRestore() {
    restoringFromPip = true
    onPipRestore?()
  }

  fileprivate func pipDidStop() {
    if restoringProgrammatically {
      restoringProgrammatically = false
      onPipRestore?()
      return
    }
    let restoring = restoringFromPip
    restoringFromPip = false
    if restoring {
      onPipRestore?()
      return
    }
    DispatchQueue.main.asyncAfter(deadline: .now() + 0.2) { [weak self] in
      self?.onPipClose?()
    }
  }

  fileprivate func pipDidStart() {
    onPipStart?()
  }

  fileprivate func pipFailed(_ message: String) {
    onError?(message)
  }
}

private final class PictureInPictureDelegate: NSObject, AVPictureInPictureControllerDelegate {
  weak var engine: VideoEngine?

  init(engine: VideoEngine) {
    self.engine = engine
  }

  func pictureInPictureControllerDidStartPictureInPicture(_ pictureInPictureController: AVPictureInPictureController) {
    engine?.pipDidStart()
  }

  func pictureInPictureController(
    _ pictureInPictureController: AVPictureInPictureController,
    failedToStartPictureInPictureWithError error: Error
  ) {
    engine?.pipFailed(error.localizedDescription)
  }

  func pictureInPictureController(
    _ pictureInPictureController: AVPictureInPictureController,
    restoreUserInterfaceForPictureInPictureStopWithCompletionHandler completionHandler: @escaping (Bool) -> Void
  ) {
    engine?.pipWillRestore()
    completionHandler(true)
  }

  func pictureInPictureControllerDidStopPictureInPicture(_ pictureInPictureController: AVPictureInPictureController) {
    engine?.pipDidStop()
  }
}
