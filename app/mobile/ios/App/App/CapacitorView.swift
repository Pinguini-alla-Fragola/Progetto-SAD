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
final class PicusViewController: CAPBridgeViewController {
    private var scaricamenti: Scaricamenti?
    /// Con il margine in alto la pagina parte sotto la barra di stato e la testata fissa di PICUS resta lì,
    /// ma il contenuto che scorre passa dietro l'ora e la batteria, sopra la testata. Questa striscia lo copre
    /// con il colore di fondo della pagina, che segue il tema scelto.
    private let fondoBarraDiStato = UIView()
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
        copriBarraDiStato(webView)
        arrivaAlBordoBasso(webView)
    }

    /// La pagina scende fino al bordo basso dello schermo, dietro la barretta per tornare alla Home, come nelle app
    /// di sistema: la barra delle sezioni resta sospesa sopra la barretta (margine-app.js) e il contenuto le scorre
    /// sotto. Il margine automatico toglierebbe alla pagina anche la striscia della barretta, che resterebbe vuota
    /// sotto la barra; qui resta solo quello in alto, sotto la barra di stato. Una pagina che entra tutta nello
    /// schermo non rimbalza quando la si tira: si muove solo quella che ha davvero qualcosa da scorrere.
    private func arrivaAlBordoBasso(_ webView: WKWebView) {
        webView.scrollView.contentInsetAdjustmentBehavior = .never
        webView.scrollView.alwaysBounceVertical = false
        webView.scrollView.alwaysBounceHorizontal = false
        allineaMargini()
    }

    override func viewSafeAreaInsetsDidChange() {
        super.viewSafeAreaInsetsDidChange()
        allineaMargini()
    }

    private func allineaMargini() {
        guard let scrollView = webView?.scrollView else {
            return
        }
        let sicura = view.safeAreaInsets
        let margini = UIEdgeInsets(top: sicura.top, left: 0, bottom: 0, right: 0)
        guard scrollView.contentInset != margini else {
            return
        }
        let inCima = scrollView.contentOffset.y <= -scrollView.contentInset.top
        scrollView.contentInset = margini
        scrollView.verticalScrollIndicatorInsets = UIEdgeInsets(
            top: sicura.top, left: 0, bottom: sicura.bottom, right: 0)
        if inCima {
            scrollView.contentOffset = CGPoint(x: scrollView.contentOffset.x, y: -sicura.top)
        }
    }

    private func copriBarraDiStato(_ webView: WKWebView) {
        fondoBarraDiStato.isUserInteractionEnabled = false
        fondoBarraDiStato.translatesAutoresizingMaskIntoConstraints = false
        webView.addSubview(fondoBarraDiStato)
        NSLayoutConstraint.activate([
            fondoBarraDiStato.topAnchor.constraint(equalTo: webView.topAnchor),
            fondoBarraDiStato.leadingAnchor.constraint(equalTo: webView.leadingAnchor),
            fondoBarraDiStato.trailingAnchor.constraint(equalTo: webView.trailingAnchor),
            fondoBarraDiStato.bottomAnchor.constraint(equalTo: webView.safeAreaLayoutGuide.topAnchor)
        ])
        // WebKit ricava il colore dallo sfondo di <html> e <body> della pagina aperta. Lo prendono anche la WebView e
        // il suo scorrimento: Capacitor, senza un colore configurato, usa quello di sistema, nero con l'iPhone in
        // modalità scura, che si vede sotto la pagina quando rimbalza e nel margine della barretta della Home.
        coloreDellaPagina = webView.observe(\.underPageBackgroundColor, options: [.initial, .new]) { [weak self] vista, _ in
            let colore = vista.underPageBackgroundColor
            self?.fondoBarraDiStato.backgroundColor = colore
            vista.backgroundColor = colore
            vista.scrollView.backgroundColor = colore
        }
        // Da iOS 26 il sistema sfuma in grigio il contenuto che scorre sotto la barra di stato: con la striscia
        // piena non serve, e sopra di lei resterebbe una sfumatura grigia.
        #if compiler(>=6.2)
        if #available(iOS 26.0, *) {
            webView.scrollView.topEdgeEffect.isHidden = true
        }
        #endif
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
