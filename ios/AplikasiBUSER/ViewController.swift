import UIKit
import WebKit

class ViewController: UIViewController, WKNavigationDelegate, WKUIDelegate, WKScriptMessageHandler {
    private var webView: WKWebView!
    private var backBar: UIView!
    private var backBarHeightConstraint: NSLayoutConstraint!

    override func viewDidLoad() {
        super.viewDidLoad()
        view.backgroundColor = UIColor(red: 15/255, green: 36/255, blue: 64/255, alpha: 1.0)

        let config = WKWebViewConfiguration()
        config.allowsInlineMediaPlayback = true
        config.preferences.setValue(true, forKey: "allowFileAccessFromFileURLs")
        config.websiteDataStore = WKWebsiteDataStore.default()
        config.userContentController.add(self, name: "iosBridge")

        // Safety back bar (shown only if webView ever navigates away from index.html)
        backBar = UIView()
        backBar.translatesAutoresizingMaskIntoConstraints = false
        backBar.backgroundColor = UIColor(red: 15/255, green: 36/255, blue: 64/255, alpha: 1.0)
        backBar.clipsToBounds = true

        let backBtn = UIButton(type: .system)
        backBtn.translatesAutoresizingMaskIntoConstraints = false
        backBtn.setTitle("← Kembali ke Aplikasi", for: .normal)
        backBtn.setTitleColor(.white, for: .normal)
        backBtn.titleLabel?.font = UIFont.boldSystemFont(ofSize: 15)
        backBtn.addTarget(self, action: #selector(handleBackHome), for: .touchUpInside)
        backBar.addSubview(backBtn)

        webView = WKWebView(frame: .zero, configuration: config)
        webView.translatesAutoresizingMaskIntoConstraints = false
        webView.navigationDelegate = self
        webView.uiDelegate = self
        webView.scrollView.bounces = true
        webView.allowsBackForwardNavigationGestures = true
        webView.backgroundColor = UIColor(red: 241/255, green: 244/255, blue: 248/255, alpha: 1.0)

        view.addSubview(backBar)
        view.addSubview(webView)

        backBarHeightConstraint = backBar.heightAnchor.constraint(equalToConstant: 0)
        NSLayoutConstraint.activate([
            backBar.topAnchor.constraint(equalTo: view.safeAreaLayoutGuide.topAnchor),
            backBar.leadingAnchor.constraint(equalTo: view.leadingAnchor),
            backBar.trailingAnchor.constraint(equalTo: view.trailingAnchor),
            backBarHeightConstraint,

            backBtn.leadingAnchor.constraint(equalTo: backBar.leadingAnchor, constant: 14),
            backBtn.centerYAnchor.constraint(equalTo: backBar.centerYAnchor),

            webView.topAnchor.constraint(equalTo: backBar.bottomAnchor),
            webView.bottomAnchor.constraint(equalTo: view.bottomAnchor),
            webView.leadingAnchor.constraint(equalTo: view.leadingAnchor),
            webView.trailingAnchor.constraint(equalTo: view.trailingAnchor)
        ])

        loadHomePage()
    }

    private func loadHomePage() {
        if let htmlURL = Bundle.main.url(forResource: "index", withExtension: "html") {
            webView.loadFileURL(htmlURL, allowingReadAccessTo: htmlURL.deletingLastPathComponent())
        }
        backBarHeightConstraint.constant = 0
    }

    @objc private func handleBackHome() {
        if webView.canGoBack {
            webView.goBack()
        } else {
            loadHomePage()
        }
    }

    override var preferredStatusBarStyle: UIStatusBarStyle {
        return .lightContent
    }

    // Native Bridge: Save to Files / Share Sheet (.DOCX, .PDF, .TXT) & AirPrint
    func userContentController(_ userContentController: WKUserContentController, didReceive message: WKScriptMessage) {
        guard message.name == "iosBridge",
              let body = message.body as? [String: Any],
              let action = body["action"] as? String else { return }

        if action == "saveFile",
           let fileNameRaw = body["fileName"] as? String,
           let base64Str = body["base64"] as? String,
           let data = Data(base64Encoded: base64Str, options: .ignoreUnknownCharacters) {
            let safeFileName = (fileNameRaw as NSString).lastPathComponent
            let tempURL = FileManager.default.temporaryDirectory.appendingPathComponent(safeFileName)
            do {
                try data.write(to: tempURL, options: .atomic)
                DispatchQueue.main.async {
                    let activityVC = UIActivityViewController(activityItems: [tempURL], applicationActivities: nil)
                    if let pop = activityVC.popoverPresentationController {
                        pop.sourceView = self.view
                        pop.sourceRect = CGRect(x: self.view.bounds.midX, y: self.view.bounds.midY, width: 0, height: 0)
                        pop.permittedArrowDirections = []
                    }
                    self.present(activityVC, animated: true, completion: nil)
                }
            } catch {
                DispatchQueue.main.async {
                    let alert = UIAlertController(title: "Gagal Menyimpan", message: error.localizedDescription, preferredStyle: .alert)
                    alert.addAction(UIAlertAction(title: "OK", style: .default))
                    self.present(alert, animated: true)
                }
            }
        } else if action == "print" {
            DispatchQueue.main.async {
                let printController = UIPrintInteractionController.shared
                let printInfo = UIPrintInfo(dictionary: nil)
                printInfo.outputType = .general
                printInfo.jobName = "LP_Model_A"
                printController.printInfo = printInfo
                printController.printFormatter = self.webView.viewPrintFormatter()
                printController.present(animated: true, completionHandler: nil)
            }
        }
    }

    func webView(_ webView: WKWebView, didFinish navigation: WKNavigation!) {
        let isLocalHome = (webView.url?.isFileURL == true) && (webView.url?.lastPathComponent == "index.html")
        backBarHeightConstraint.constant = isLocalHome ? 0 : 44
    }

    func webView(_ webView: WKWebView, decidePolicyFor navigationAction: WKNavigationAction, decisionHandler: @escaping (WKNavigationActionPolicy) -> Void) {
        if let url = navigationAction.request.url {
            let s = url.absoluteString
            if s.hasPrefix("https://wa.me/") || s.hasPrefix("whatsapp://") {
                UIApplication.shared.open(url, options: [:], completionHandler: nil)
                decisionHandler(.cancel)
                return
            }
            // Never trap user on a blob: fullscreen view with no back button!
            if s.hasPrefix("blob:") {
                backBarHeightConstraint.constant = 44
                decisionHandler(.allow)
                return
            }
            if navigationAction.targetFrame == nil && (url.scheme == "http" || url.scheme == "https") {
                UIApplication.shared.open(url, options: [:], completionHandler: nil)
                decisionHandler(.cancel)
                return
            }
        }
        decisionHandler(.allow)
    }

    func webView(_ webView: WKWebView, createWebViewWith configuration: WKWebViewConfiguration, for navigationAction: WKNavigationAction, windowFeatures: WKWindowFeatures) -> WKWebView? {
        if let url = navigationAction.request.url {
            UIApplication.shared.open(url, options: [:], completionHandler: nil)
        }
        return nil
    }
}
