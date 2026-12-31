import SwiftUI
import ComposeApp

@main
struct StageMicApp: App {
    var body: some Scene {
        WindowGroup {
            ComposeStageMicView()
                .ignoresSafeArea()
                .preferredColorScheme(.dark)
        }
    }
}

struct ComposeStageMicView: UIViewControllerRepresentable {
    func makeUIViewController(context: Context) -> UIViewController {
        MainViewControllerKt.MainViewController()
    }

    func updateUIViewController(_ uiViewController: UIViewController, context: Context) {}
}
