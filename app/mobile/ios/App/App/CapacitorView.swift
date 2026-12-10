import SwiftUI
import UIKit
import WebKit
import Capacitor

public struct CapacitorView: UIViewControllerRepresentable {
    public func makeUIViewController(context: Context) -> CAPBridgeViewController {
        PicusViewController()
    }

    public func updateUIViewController(_ vc: CAPBridgeViewController, context: Context) {}
}

/// Apre PICUS e aggiunge quello che il sito da solo non può fare in una WebView: il download di allegati e
/// file .ics. Lo scorrimento dal bordo sinistro non torna indietro come in Safari: apre il menu laterale del sito.
final class PicusViewController: CAPBridgeViewController {
    private var scaricamenti: Scaricamenti?

    override func capacitorDidLoad() {
        super.capacitorDidLoad()
        guard let webView = webView else {
            return
        }
        // La WebView tiene il delegato con un riferimento debole: lo conserva questo controller.
        let scaricamenti = Scaricamenti(originale: webView.navigationDelegate, controller: self)
        webView.navigationDelegate = scaricamenti
        self.scaricamenti = scaricamenti
    }
}

/// Riceve i file che PICUS invia come allegato e li apre nel foglio Condividi, da cui si possono
/// aprire, salvare in File o aggiungere al Calendario. Ogni altro evento di navigazione passa
/// al gestore di Capacitor.
final class Scaricamenti: NSObject, WKNavigationDelegate, WKDownloadDelegate {
    private weak var originale: WKNavigationDelegate?
    private weak var controller: UIViewController?
    private var destinazioni: [ObjectIdentifier: URL] = [:]

    init(originale: WKNavigationDelegate?, controller: UIViewController) {
        self.originale = originale
        self.controller = controller
        super.init()
    }

    override func responds(to aSelector: Selector!) -> Bool {
        super.responds(to: aSelector) || (originale?.responds(to: aSelector) ?? false)
    }

    override func forwardingTarget(for aSelector: Selector!) -> Any? {
        if let originale = originale, originale.responds(to: aSelector) {
            return originale
        }
        return super.forwardingTarget(for: aSelector)
    }

    func webView(_ webView: WKWebView,
                 decidePolicyFor navigationResponse: WKNavigationResponse,
                 decisionHandler: @escaping (WKNavigationResponsePolicy) -> Void) {
        if navigationResponse.isForMainFrame
            && (Scaricamenti.eUnAllegato(navigationResponse.response) || !navigationResponse.canShowMIMEType) {
            decisionHandler(.download)
        } else {
            decisionHandler(.allow)
        }
    }

    func webView(_ webView: WKWebView, navigationResponse: WKNavigationResponse, didBecome download: WKDownload) {
        download.delegate = self
    }

    func webView(_ webView: WKWebView, navigationAction: WKNavigationAction, didBecome download: WKDownload) {
        download.delegate = self
    }

    func download(_ download: WKDownload,
                  decideDestinationUsing response: URLResponse,
                  suggestedFilename: String,
                  completionHandler: @escaping (URL?) -> Void) {
        let cartella = FileManager.default.temporaryDirectory
            .appendingPathComponent(UUID().uuidString, isDirectory: true)
        do {
            try FileManager.default.createDirectory(at: cartella, withIntermediateDirectories: true)
            let nome = (suggestedFilename as NSString).lastPathComponent
            let file = cartella.appendingPathComponent(nome.isEmpty ? "file-picus" : nome)
            destinazioni[ObjectIdentifier(download)] = file
            completionHandler(file)
        } catch {
            completionHandler(nil)
        }
    }

    func downloadDidFinish(_ download: WKDownload) {
        guard let file = destinazioni.removeValue(forKey: ObjectIdentifier(download)),
              let controller = controller else {
            return
        }
        let condividi = UIActivityViewController(activityItems: [file], applicationActivities: nil)
        if let riquadro = condividi.popoverPresentationController {
            riquadro.sourceView = controller.view
            riquadro.sourceRect = CGRect(x: controller.view.bounds.midX, y: controller.view.bounds.midY,
                                         width: 0, height: 0)
        }
        controller.present(condividi, animated: true)
    }

    func download(_ download: WKDownload, didFailWithError error: Error, resumeData: Data?) {
        destinazioni.removeValue(forKey: ObjectIdentifier(download))
    }

    private static func eUnAllegato(_ risposta: URLResponse) -> Bool {
        guard let http = risposta as? HTTPURLResponse,
              let disposizione = http.value(forHTTPHeaderField: "Content-Disposition") else {
            return false
        }
        return disposizione.trimmingCharacters(in: .whitespaces).lowercased().hasPrefix("attachment")
    }
}
