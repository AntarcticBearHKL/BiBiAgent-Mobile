import AVFoundation
import UIKit

@main
final class AppDelegate: UIResponder, UIApplicationDelegate {
  var window: UIWindow?

  func application(
    _ application: UIApplication,
    didFinishLaunchingWithOptions launchOptions: [UIApplication.LaunchOptionsKey: Any]?
  ) -> Bool {
    HomeModules.migrate()
    NetworkPrewarm.start()
    let window = UIWindow(frame: UIScreen.main.bounds)
    window.backgroundColor = NativeTheme.background
    window.rootViewController = RootViewController()
    self.window = window
    window.makeKeyAndVisible()
    SideLyingShortcut.shared.install(on: window)
    ThemeManager.shared.apply()
    UIApplication.shared.isIdleTimerDisabled = true
    do {
      let session = AVAudioSession.sharedInstance()
      try session.setCategory(.playback, mode: .moviePlayback, options: [])
      try session.setActive(true)
    } catch {
      NSLog("[BiiBiiAgent] audio session failed \(error)")
    }
    return true
  }

  func application(
    _ application: UIApplication,
    supportedInterfaceOrientationsFor window: UIWindow?
  ) -> UIInterfaceOrientationMask {
    return .allButUpsideDown
  }
}
