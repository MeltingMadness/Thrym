import SwiftUI
import UIKit

extension View {
    /// The way out of an editor in a sheet without saving: "Abbrechen", and swiping the sheet
    /// down. With `hasChanges` both ask first, as on Android; without changes the sheet just
    /// closes. While `isBusy` nothing closes it.
    func editorDismissal(hasChanges: Bool, isBusy: Bool = false, onDismiss: @escaping () -> Void) -> some View {
        modifier(ThrymEditorDismissal(hasChanges: hasChanges, isBusy: isBusy, onDismiss: onDismiss))
    }
}

private struct ThrymEditorDismissal: ViewModifier {
    let hasChanges: Bool
    let isBusy: Bool
    let onDismiss: () -> Void
    @State private var isAsking = false

    func body(content: Content) -> some View {
        content
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("Abbrechen") {
                        if hasChanges { isAsking = true } else { onDismiss() }
                    }
                    .thrymToolbarDismiss()
                    .disabled(isBusy)
                }
            }
            .interactiveDismissDisabled(hasChanges || isBusy)
            .background {
                ThrymDismissAttemptReader { if hasChanges, !isBusy { isAsking = true } }
                    .accessibilityHidden(true)
            }
            .alert("Änderungen verwerfen?", isPresented: $isAsking) {
                Button("Verwerfen", role: .destructive, action: onDismiss)
                Button("Weiter bearbeiten", role: .cancel) {}
            } message: {
                Text("Deine Änderungen gehen verloren, wenn du den Editor verlässt.")
            }
    }
}

/// Reports a swipe on a sheet that `interactiveDismissDisabled` keeps open. SwiftUI has no
/// callback for it, UIKit tells the delegate of the presentation. SwiftUI's own delegate stays in
/// place behind `Delegate`. Without the callback the sheet would still stay open, only silently.
private struct ThrymDismissAttemptReader: UIViewControllerRepresentable {
    let onAttempt: () -> Void

    func makeUIViewController(context: Context) -> Controller { Controller() }

    func updateUIViewController(_ controller: Controller, context: Context) {
        controller.delegate.onAttempt = onAttempt
    }

    static func dismantleUIViewController(_ controller: Controller, coordinator: ()) {
        controller.detach()
    }

    final class Controller: UIViewController {
        let delegate = Delegate()
        private weak var observed: UIPresentationController?

        override func viewDidAppear(_ animated: Bool) {
            super.viewDidAppear(animated)
            // The sheet belongs to the outermost controller; asked itself, a child returns its own.
            var sheet: UIViewController = self
            while let parent = sheet.parent { sheet = parent }
            guard sheet.presentingViewController != nil, let presentation = sheet.presentationController,
                  presentation.delegate !== delegate else { return }
            delegate.original = presentation.delegate
            presentation.delegate = delegate
            observed = presentation
        }

        func detach() {
            if observed?.delegate === delegate { observed?.delegate = delegate.original }
        }
    }

    final class Delegate: NSObject, UIAdaptivePresentationControllerDelegate {
        weak var original: UIAdaptivePresentationControllerDelegate?
        var onAttempt: () -> Void = {}

        func presentationControllerDidAttemptToDismiss(_ presentationController: UIPresentationController) {
            original?.presentationControllerDidAttemptToDismiss?(presentationController)
            onAttempt()
        }

        // Everything else goes to SwiftUI.
        override func responds(to selector: Selector!) -> Bool {
            super.responds(to: selector) || original?.responds(to: selector) == true
        }

        override func forwardingTarget(for selector: Selector!) -> Any? {
            original?.responds(to: selector) == true ? original : super.forwardingTarget(for: selector)
        }
    }
}
