import SwiftUI

/// "Löschen" behind a swiped row whose action asks before it deletes.
///
/// Without `role: .destructive` on purpose: with that role the list takes the row out as soon as
/// the button is tapped. The row is still in the data until the user confirms, so it would jump
/// back in and leave a second time.
struct ThrymSwipeDeleteButton: View {
    let action: () -> Void

    var body: some View {
        Button(action: action) {
            Label("Löschen", systemImage: "trash")
        }
        .tint(.red)
    }
}
