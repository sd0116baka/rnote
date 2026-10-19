import UIKit

@main
final class AppDelegate: UIResponder, UIApplicationDelegate {
  func application(
    _ application: UIApplication, configurationForConnecting session: UISceneSession,
    options: UIScene.ConnectionOptions
  ) -> UISceneConfiguration {
    let config = UISceneConfiguration(name: "Rnote", sessionRole: session.role)
    config.delegateClass = SceneDelegate.self
    return config
  }
}
final class SceneDelegate: UIResponder, UIWindowSceneDelegate {
  var window: UIWindow?
  func scene(
    _ scene: UIScene, willConnectTo session: UISceneSession,
    options connectionOptions: UIScene.ConnectionOptions
  ) {
    guard let scene = scene as? UIWindowScene else { return }
    let w = UIWindow(windowScene: scene)
    w.rootViewController = EditorController()
    w.makeKeyAndVisible()
    window = w
    if let url = connectionOptions.urlContexts.first?.url {
      (w.rootViewController as? EditorController)?.importURL(url)
    }
  }
  func scene(_ scene: UIScene, openURLContexts contexts: Set<UIOpenURLContext>) {
    if let url = contexts.first?.url {
      (window?.rootViewController as? EditorController)?.importURL(url)
    }
  }
  func sceneDidEnterBackground(_ scene: UIScene) {
    (window?.rootViewController as? EditorController)?.save()
  }
}
