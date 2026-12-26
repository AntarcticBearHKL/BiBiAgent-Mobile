import AVFoundation
import Foundation
import MediaPlayer
import UIKit

/// Owns the lock-screen / Control Center "Now Playing" card and its remote
/// commands. The player registers itself while it is the active playback
/// surface; the feed never registers, so locking the phone outside the player
/// does not leave a stale card behind.
final class NowPlayingController {
  static let shared = NowPlayingController()

  private weak var player: PlayerViewController?
  private var commandsConfigured = false
  private var artworkKey = ""
  private var artwork: MPMediaItemArtwork?
  private var lastUpdate: CFTimeInterval = 0
  private var lastTrace: CFTimeInterval = 0
  private var timer: Timer?

  private init() {}

  func activate(_ player: PlayerViewController) {
    self.player = player
    configureCommands()
    activateAudioSession()
    UIApplication.shared.beginReceivingRemoteControlEvents()
    artworkKey = ""
    artwork = nil
    startTimer()
    update(force: true)
    BiiBiiAgentTrace.mark(
      "nowplaying", "activate bvid=\(player.item.bvid) title=\(player.item.title)")
  }

  func deactivate(_ player: PlayerViewController) {
    guard self.player === player else { return }
    self.player = nil
    timer?.invalidate()
    timer = nil
    MPNowPlayingInfoCenter.default().nowPlayingInfo = nil
    BiiBiiAgentTrace.mark("nowplaying", "deactivate")
  }

  /// A CADisplayLink stops when the app is backgrounded, but the lock screen
  /// clock must keep moving while the DASH audio player is still playing.
  private func startTimer() {
    timer?.invalidate()
    let timer = Timer(timeInterval: 1.0, repeats: true) { [weak self] _ in
      self?.update(force: true)
    }
    RunLoop.main.add(timer, forMode: .common)
    self.timer = timer
  }

  /// Called from the player's progress tick. The lock screen only needs about
  /// one update per second, so the 60fps UI tick is throttled here.
  func update(force: Bool = false) {
    guard let player = player else { return }
    let now = CACurrentMediaTime()
    if !force, now - lastUpdate < 0.8 { return }
    lastUpdate = now

    let item = player.item
    var info = MPNowPlayingInfoCenter.default().nowPlayingInfo ?? [:]
    info[MPMediaItemPropertyTitle] = item.title.isEmpty ? "???" : item.title
    info[MPMediaItemPropertyArtist] = item.owner
    info[MPMediaItemPropertyAlbumTitle] = "???"
    info[MPMediaItemPropertyPlaybackDuration] = max(0, player.nowPlayingDuration)
    info[MPNowPlayingInfoPropertyElapsedPlaybackTime] =
      max(0, player.nowPlayingTime)
    info[MPNowPlayingInfoPropertyPlaybackRate] =
      player.nowPlayingIsPlaying ? 1.0 : 0.0
    info[MPNowPlayingInfoPropertyMediaType] =
      MPNowPlayingInfoMediaType.video.rawValue
    if let artwork = artwork {
      info[MPMediaItemPropertyArtwork] = artwork
    }
    MPNowPlayingInfoCenter.default().nowPlayingInfo = info
    MPNowPlayingInfoCenter.default().playbackState =
      player.nowPlayingIsPlaying ? .playing : .paused

    if now - lastTrace >= 5 {
      lastTrace = now
      BiiBiiAgentTrace.mark(
        "nowplaying",
        "tick t=\(String(format: "%.1f", player.nowPlayingTime)) " +
        "playing=\(player.nowPlayingIsPlaying ? 1 : 0)")
    }

    if artworkKey != item.pic {
      artworkKey = item.pic
      loadArtwork(item.pic)
    }
  }

  private func activateAudioSession() {
    do {
      let session = AVAudioSession.sharedInstance()
      try session.setCategory(.playback, mode: .moviePlayback, options: [])
      try session.setActive(true)
    } catch {
      NSLog("[BiiBiiAgent] now playing audio session failed \(error)")
    }
  }

  private func loadArtwork(_ url: String) {
    guard !url.isEmpty else { return }
    ImageLoader.shared.loadImage(url, maxPixelSize: 600) { [weak self] image in
      guard let self = self, let image = image,
            self.artworkKey == url, self.player != nil else { return }
      let artwork = MPMediaItemArtwork(boundsSize: image.size) { _ in image }
      self.artwork = artwork
      var info = MPNowPlayingInfoCenter.default().nowPlayingInfo ?? [:]
      info[MPMediaItemPropertyArtwork] = artwork
      MPNowPlayingInfoCenter.default().nowPlayingInfo = info
    }
  }

  private func configureCommands() {
    guard !commandsConfigured else { return }
    commandsConfigured = true
    let center = MPRemoteCommandCenter.shared()

    center.playCommand.addTarget { [weak self] _ in
      guard let self = self, let player = self.player else {
        return .noActionableNowPlayingItem
      }
      player.remotePlay()
      BiiBiiAgentTrace.mark("nowplaying", "remote play")
      return .success
    }
    center.pauseCommand.addTarget { [weak self] _ in
      guard let self = self, let player = self.player else {
        return .noActionableNowPlayingItem
      }
      player.remotePause()
      BiiBiiAgentTrace.mark("nowplaying", "remote pause")
      return .success
    }
    center.togglePlayPauseCommand.addTarget { [weak self] _ in
      guard let self = self, let player = self.player else {
        return .noActionableNowPlayingItem
      }
      player.remoteToggle()
      BiiBiiAgentTrace.mark("nowplaying", "remote toggle")
      return .success
    }
    center.changePlaybackPositionCommand.addTarget { [weak self] event in
      guard let self = self, let player = self.player,
            let event = event as? MPChangePlaybackPositionCommandEvent else {
        return .commandFailed
      }
      player.remoteSeek(to: event.positionTime)
      BiiBiiAgentTrace.mark(
        "nowplaying", "remote seek \(String(format: "%.1f", event.positionTime))")
      return .success
    }
    center.nextTrackCommand.isEnabled = false
    center.previousTrackCommand.isEnabled = false
  }
}
