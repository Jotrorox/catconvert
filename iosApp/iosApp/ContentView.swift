import Shared
import SwiftUI

struct ComposeView: UIViewControllerRepresentable {
    let inbox: Inbox

    func makeUIViewController(context: Context) -> UIViewController {
        MainViewControllerKt.MainViewController(inbox: inbox, longWork: ContinuedWork.shared)
    }

    func updateUIViewController(_ uiViewController: UIViewController, context: Context) {}
}

struct ContentView: View {
    @State private var inbox = Inbox()
    @Environment(\.scenePhase) private var scenePhase

    var body: some View {
        ComposeView(inbox: inbox)
            .ignoresSafeArea()
            .onChange(of: scenePhase) { phase in
                if phase == .active { inbox.receiveShared() }
            }
            // The share extension opens this URL. The photos may have arrived after the app became active.
            .onOpenURL { _ in inbox.receiveShared() }
    }
}
