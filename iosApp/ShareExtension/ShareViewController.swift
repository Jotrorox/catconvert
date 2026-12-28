import UIKit
import UniformTypeIdentifiers

/// Copies shared photos to the App Group and opens CatConvert, which takes them from there
/// (Inbox.receiveShared in Platform.ios.kt). Converting them here would exceed an extension's memory limit.
final class ShareViewController: UIViewController {
    override func viewDidLoad() {
        super.viewDidLoad()
        let spinner = UIActivityIndicatorView(style: .large)
        spinner.startAnimating()
        spinner.center = CGPoint(x: view.bounds.midX, y: view.bounds.midY)
        spinner.autoresizingMask = [
            .flexibleTopMargin, .flexibleBottomMargin, .flexibleLeftMargin, .flexibleRightMargin,
        ]
        view.backgroundColor = .systemBackground
        view.addSubview(spinner)

        let photos = (extensionContext?.inputItems as? [NSExtensionItem] ?? [])
            .flatMap { $0.attachments ?? [] }
            .filter { $0.hasItemConformingToTypeIdentifier(UTType.image.identifier) }
        Task {
            do {
                try await handOver(photos)
                openApp()
                extensionContext?.completeRequest(returningItems: nil)
            } catch {
                extensionContext?.cancelRequest(withError: error)
            }
        }
    }

    private func handOver(_ photos: [NSItemProvider]) async throws {
        let files = FileManager.default
        guard let group = files.containerURL(forSecurityApplicationGroupIdentifier: infoValue("AppGroup")) else {
            throw CocoaError(.fileNoSuchFile)
        }
        // Whatever is in here was left by a share that never finished.
        let unfinished = group.appendingPathComponent("Unfinished")
        try? files.removeItem(at: unfinished)

        let name = UUID().uuidString
        let share = unfinished.appendingPathComponent(name)
        for (index, photo) in photos.enumerated() {
            // The app reports a folder that stays empty as a photo that can't be opened.
            let folder = share.appendingPathComponent(String(index))
            try files.createDirectory(at: folder, withIntermediateDirectories: true)
            await copy(photo, to: folder)
        }

        let shared = group.appendingPathComponent("Shared")
        try files.createDirectory(at: shared, withIntermediateDirectories: true)
        try files.moveItem(at: share, to: shared.appendingPathComponent(name))
    }

    private func copy(_ photo: NSItemProvider, to folder: URL) async {
        await withCheckedContinuation { continuation in
            _ = photo.loadFileRepresentation(forTypeIdentifier: UTType.image.identifier) { file, _ in
                // The file is gone when this block returns.
                if let file {
                    try? FileManager.default.copyItem(at: file, to: folder.appendingPathComponent(file.lastPathComponent))
                }
                continuation.resume()
            }
        }
    }

    /// iOS has no official way for a share extension to open its app. This finds the application object instead,
    /// whose method to open URLs can't be called directly in an extension. If it ever stops working, the photos
    /// are still there the next time the app is opened.
    private func openApp() {
        guard let url = URL(string: infoValue("AppURLScheme") + "://shared") else { return }
        let selector = NSSelectorFromString("openURL:options:completionHandler:")
        typealias OpenURL = @convention(c) (UIApplication, Selector, NSURL, NSDictionary, AnyObject?) -> Void
        var responder: UIResponder? = self
        while let current = responder {
            if let application = current as? UIApplication, let method = application.method(for: selector) {
                unsafeBitCast(method, to: OpenURL.self)(application, selector, url as NSURL, [:], nil)
                return
            }
            responder = current.next
        }
    }

    private func infoValue(_ key: String) -> String {
        Bundle.main.object(forInfoDictionaryKey: key) as? String ?? ""
    }
}
