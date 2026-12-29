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
/// file .ics e il fondo sotto la barra di stato. Lo scorrimento dal bordo sinistro non torna indietro come in
/// Safari: apre il menu laterale del sito.
///
/// La WebView parte sotto la barra di stato e arriva fino al bordo basso dello schermo (App.swift), dietro la
/// barretta per tornare alla Home, come nelle app di sistema: la barra delle sezioni resta sospesa sopra la barretta
/// (margine-app.js) e il contenuto le scorre sotto. Lo spazio in alto lo lascia la disposizione della vista, non un
/// margine dello scorrimento: così una pagina che entra nello schermo è alta quanto la WebView e non scorre.
final class PicusViewController: CAPBridgeViewController {
    private var scaricamenti: Scaricamenti?
    private var coloreDellaPagina: NSKeyValueObservation?

    override func capacitorDidLoad() {
        super.capacitorDidLoad()
        guard let webView = webView else {
            return
        }
        // La WebView tiene il delegato con un riferimento debole: lo conserva questo controller.
        let scaricamenti = Scaricamenti(originale: webView.navigationDelegate, controller: self)
        webView.navigationDelegate = scaricamenti
        self.scaricamenti = scaricamenti
        // Nessun margine aggiunto allo scorrimento, e una pagina che entra tutta nello schermo non rimbalza quando
        // la si tira: si muove solo quella che ha davvero qualcosa da scorrere.
        webView.scrollView.contentInsetAdjustmentBehavior = .never
        webView.scrollView.alwaysBounceVertical = false
        webView.scrollView.alwaysBounceHorizontal = false
        seguiColoreDellaPagina(webView)
        // Da iOS 26 il sistema può sfumare in grigio il contenuto che arriva al bordo alto dello scorrimento: la
        // testata di PICUS è piena e sotto di lei resterebbe solo la sfumatura.
        #if compiler(>=6.2)
        if #available(iOS 26.0, *) {
            webView.scrollView.topEdgeEffect.isHidden = true
        }
        #endif
    }

    override func viewDidAppear(_ animated: Bool) {
        super.viewDidAppear(animated)
        coloraDietroLaWebView(webView?.underPageBackgroundColor)
    }

    private func seguiColoreDellaPagina(_ webView: WKWebView) {
        // WebKit ricava il colore dallo sfondo di <html> e <body> della pagina aperta. Lo prendono anche la WebView e
        // il suo scorrimento: Capacitor, senza un colore configurato, usa quello di sistema, nero con l'iPhone in
        // modalità scura, che si vede sotto la pagina quando rimbalza.
        coloreDellaPagina = webView.observe(\.underPageBackgroundColor, options: [.initial, .new]) { [weak self] vista, _ in
            let colore = vista.underPageBackgroundColor
            vista.backgroundColor = colore
            vista.scrollView.backgroundColor = colore
            self?.coloraDietroLaWebView(colore)
        }
    }

    /// La barra di stato sta fuori dalla WebView, sopra la finestra: prende lo stesso colore della pagina, che segue
    /// il tema scelto.
    private func coloraDietroLaWebView(_ colore: UIColor?) {
        guard let colore = colore, let finestra = view.window else {
            return
        }
        finestra.backgroundColor = colore
        finestra.rootViewController?.view.backgroundColor = colore
    }
}

/// Riceve i file che PICUS invia come allegato e li apre nel foglio Condividi, da cui si possono
/// aprire, salvare in File o aggiungere al Calendario. Ogni file sta in una cartella temporanea sua, che si
/// elimina quando il foglio si chiude o se il download non riesce. Ogni altro evento di navigazione passa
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
        guard let file = destinazioni.removeValue(forKey: ObjectIdentifier(download)) else {
            return
        }
        guard let controller = controller else {
            Scaricamenti.elimina(file)
            return
        }
        let condividi = UIActivityViewController(activityItems: [file], applicationActivities: nil)
        condividi.completionWithItemsHandler = { attivita, completata, _, _ in
            // Rinunciare a un'attività riporta al foglio ancora aperto: il file serve fino alla scelta o alla chiusura.
            if completata || attivita == nil {
                Scaricamenti.elimina(file)
            }
        }
        if let riquadro = condividi.popoverPresentationController {
            riquadro.sourceView = controller.view
            riquadro.sourceRect = CGRect(x: controller.view.bounds.midX, y: controller.view.bounds.midY,
                                         width: 0, height: 0)
        }
        controller.present(condividi, animated: true)
    }

    func download(_ download: WKDownload, didFailWithError error: Error, resumeData: Data?) {
        if let file = destinazioni.removeValue(forKey: ObjectIdentifier(download)) {
            Scaricamenti.elimina(file)
        }
        let avviso = UIAlertController(title: nil, message: "Il file non è stato scaricato. Riprova.",
                                       preferredStyle: .alert)
        avviso.addAction(UIAlertAction(title: "OK", style: .default))
        controller?.present(avviso, animated: true)
    }

    /// Elimina il file scaricato con la sua cartella temporanea.
    private static func elimina(_ file: URL) {
        try? FileManager.default.removeItem(at: file.deletingLastPathComponent())
    }

    private static func eUnAllegato(_ risposta: URLResponse) -> Bool {
        guard let http = risposta as? HTTPURLResponse,
              let disposizione = http.value(forHTTPHeaderField: "Content-Disposition") else {
            return false
        }
        return disposizione.trimmingCharacters(in: .whitespaces).lowercased().hasPrefix("attachment")
    }
}
