import SwiftUI
import Capacitor

@main
struct CapacitorApp: App {
    @UIApplicationDelegateAdaptor(AppDelegate.self) var appDelegate

    var body: some Scene {
        WindowGroup {
            // Sotto la barra di stato la WebView non va: lo spazio in alto è della disposizione, così una pagina corta
            // non scorre. Lo stesso ai lati, dove in orizzontale ci sono la fotocamera e gli angoli arrotondati: lì
            // resta lo sfondo della finestra, dello stesso colore della pagina. In basso arriva al bordo fisico,
            // dietro la barretta della Home, e non si ritira per la tastiera, che la WebView gestisce da sola.
            CapacitorView()
                .ignoresSafeArea(edges: .bottom)
                .onOpenURL { url in
                    SceneDelegateProxy.shared.handle(openURL: url)
                }
                .onContinueUserActivity(NSUserActivityTypeBrowsingWeb) { activity in
                    SceneDelegateProxy.shared.handle(userActivity: activity)
                }
        }
    }
}
