import Shared
import SwiftUI

/// Plans and meta-plans have categories of their own; the sheets below work for both.
enum IOSPlanCategoryKind {
    case plan
    case metaPlan

    fileprivate var setCommand: String { self == .plan ? "plan.setCategory" : "metaplan.setCategory" }
    fileprivate var renameCommand: String { self == .plan ? "plan.renameCategory" : "metaplan.renameCategory" }
    fileprivate var renameHint: String {
        self == .plan
            ? String(localized: "Gilt für alle Pläne in dieser Kategorie.")
            : String(localized: "Gilt für alle Meta-Pläne in dieser Kategorie.")
    }
}

/// The entries below one heading; `name` is nil for those without a category.
struct IOSPlanCategoryGroup<Entry> {
    let name: String?
    let entries: [Entry]
}

enum IOSPlanCategories {
    static var maxLength: Int { Int(PlanCategory.shared.MAX_LENGTH) }

    /// The categories in use, in the order of the language.
    static func names(_ categories: [String?]) -> [String] {
        PlanCategories.shared.names(categories: categories.compactMap { $0 })
            .sorted { $0.localizedStandardCompare($1) == .orderedAscending }
    }

    /// `entries` below their headings. Without any category there is a single group without a name,
    /// and the list shows no heading at all.
    static func groups<Entry>(_ entries: [Entry], category: (Entry) -> String?) -> [IOSPlanCategoryGroup<Entry>] {
        // Kotlin's list of optional names arrives in Swift as one that may hold NSNull. A blank
        // name means "no category" there as well.
        let categories = entries.map { category($0) ?? "" }
        return PlanCategories.shared.groups(categories: categories, sortedNames: names(categories)).map { group in
            IOSPlanCategoryGroup(name: group.name, entries: group.indices.map { entries[$0.intValue] })
        }
    }

    /// Without any category the list looks as if there were none.
    static func showsHeadings<Entry>(_ groups: [IOSPlanCategoryGroup<Entry>]) -> Bool { groups.contains { $0.name != nil } }

    static func isSame(_ first: String?, _ second: String?) -> Bool {
        PlanCategories.shared.isSame(first: first, second: second)
    }

    /// Why `input` is no name for a category; nil if it is one.
    static func problem(_ input: String) -> String? {
        guard let name = PlanCategory.shared.normalized(category: input) else { return String(localized: "Gib einen Namen ein.") }
        return PlanCategory.shared.isValid(category: name) ? nil : String(localized: "Höchstens \(maxLength) Zeichen.")
    }

    /// `input` as it is stored: without space at the ends and in the spelling of an existing
    /// category. Only for a name without a `problem`.
    static func resolved(_ input: String, existing: [String]) -> String? {
        problem(input) == nil ? PlanCategories.shared.resolve(input: input, others: existing) : nil
    }
}

extension IOSTrainingStore {
    /// Stores the category alone, nil removes it; nothing else of the plan changes.
    func setCategory(_ category: String?, of kind: IOSPlanCategoryKind, id: Int64) async -> Bool {
        var fields: [String: Any] = ["id": id]
        if let category { fields["category"] = category }
        return await categoryCommand(kind.setCommand, fields: fields)
    }

    func renameCategory(_ name: String, to newName: String, of kind: IOSPlanCategoryKind) async -> Bool {
        await categoryCommand(kind.renameCommand, fields: ["from": name, "to": newName])
    }

    /// The sheets say themselves that it failed.
    private func categoryCommand(_ operation: String, fields: [String: Any]) async -> Bool {
        if await command(operation, fields: fields) { return true }
        errorMessage = nil
        return false
    }
}

/// Heading of a category in the plans tab, with the way to its new name.
struct IOSPlanCategoryHeading: View {
    let name: String?
    let onRename: (String) -> Void

    var body: some View {
        HStack(alignment: .firstTextBaseline, spacing: 12) {
            Text(name ?? String(localized: "Ohne Kategorie"))
                .font(.geist(.headline))
                .foregroundStyle(Color.primary) // .primary would take the dimmed style of a header
                .fixedSize(horizontal: false, vertical: true)
                .accessibilityAddTraits(.isHeader)
            Spacer(minLength: 0)
            if let name {
                Button { onRename(name) } label: {
                    Image(systemName: "pencil")
                        .font(.body.weight(.semibold))
                        .thrymAccentText()
                        .frame(width: 44, height: 44)
                        .contentShape(Rectangle())
                }
                .buttonStyle(.plain)
                .accessibilityLabel("Kategorie \(name) umbenennen")
            }
        }
        .textCase(nil)
        .frame(minHeight: 44)
    }
}

/// What the category sheet is opened for.
struct IOSPlanCategoryRequest: Identifiable {
    let kind: IOSPlanCategoryKind
    let entryID: Int64
    let entryName: String
    let current: String?
    /// The categories of this kind that are in use.
    let existing: [String]

    var id: String { "\(kind)-\(entryID)" }
}

/// Chooses a category: an existing one, none or a new one. The choice closes the sheet.
struct IOSPlanCategorySheet: View {
    let request: IOSPlanCategoryRequest
    /// The button next to a new name: "Speichern", or "Übernehmen" where the form saves later.
    var confirmTitle = String(localized: "Speichern")
    /// Returns whether the choice was taken over.
    let onSelect: (String?) async -> Bool

    @Environment(\.dismiss) private var dismiss
    @State private var newName = ""
    @State private var problem: String?
    @State private var error: String?
    @State private var isWorking = false
    @FocusState private var isNaming: Bool

    /// The current category may not be stored yet, then no plan carries it.
    private var names: [String] { IOSPlanCategories.names(request.existing + [request.current]) }

    var body: some View {
        NavigationStack {
            Form {
                Group {
                    Section {
                        option(String(localized: "Keine"), isSelected: request.current == nil) { select(nil) }
                        ForEach(names, id: \.self) { name in
                            option(name, isSelected: IOSPlanCategories.isSame(name, request.current)) { select(name) }
                        }
                    } header: {
                        if !request.entryName.isEmpty {
                            Text("Kategorie für \(request.entryName)").textCase(nil)
                        }
                    } footer: {
                        if let error { problemLabel(error) }
                    }
                    Section {
                        TextField("Name der Kategorie", text: $newName, prompt: Text("Name der Kategorie"))
                            .textInputAutocapitalization(.sentences)
                            .submitLabel(.done)
                            .focused($isNaming)
                            .onSubmit(create)
                            .accessibilityIdentifier("category-name")
                        Button(confirmTitle, action: create)
                            .accessibilityIdentifier("category-create")
                    } header: {
                        Text("Neue Kategorie")
                    } footer: {
                        if let problem { problemLabel(problem) } else { Text("Zum Beispiel Kraft oder Reha") }
                    }
                }
                .thrymListRows()
            }
            .disabled(isWorking)
            .scrollDismissesKeyboard(.interactively)
            .thrymScreenBackground()
            .navigationTitle("Kategorie")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) { Button("Abbrechen") { dismiss() }.thrymToolbarDismiss() }
            }
        }
        .presentationDetents([.medium, .large])
        .onChange(of: newName) { _, name in
            // Too long is worth saying at once, empty only after an attempt.
            problem = IOSPlanCategories.problem(name).flatMap { name.isEmpty ? nil : $0 }
        }
    }

    private func option(_ title: String, isSelected: Bool, action: @escaping () -> Void) -> some View {
        Button(action: action) {
            HStack(spacing: 12) {
                Image(systemName: isSelected ? "largecircle.fill.circle" : "circle")
                    .thrymAccentText()
                    .accessibilityHidden(true)
                Text(title).foregroundStyle(.primary).multilineTextAlignment(.leading)
                Spacer(minLength: 0)
            }
            .frame(minHeight: 28)
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .accessibilityAddTraits(isSelected ? .isSelected : [])
    }

    private func problemLabel(_ message: String) -> some View {
        Label(message, systemImage: "exclamationmark.triangle.fill").foregroundStyle(.red)
    }

    private func create() {
        if let found = IOSPlanCategories.problem(newName) {
            problem = found
            isNaming = true
            AccessibilityNotification.Announcement(found).post()
            return
        }
        select(IOSPlanCategories.resolved(newName, existing: names))
    }

    private func select(_ category: String?) {
        guard !isWorking else { return }
        isWorking = true
        error = nil
        Task {
            if await onSelect(category) {
                dismiss()
            } else {
                let message = String(localized: "Die Kategorie konnte nicht gespeichert werden.")
                error = message
                AccessibilityNotification.Announcement(message).post()
            }
            isWorking = false
        }
    }
}

struct IOSPlanCategoryRenameRequest: Identifiable {
    let kind: IOSPlanCategoryKind
    let name: String
    /// The categories of this kind that are in use.
    let existing: [String]

    var id: String { "\(kind)-\(name)" }
}

/// Renames a category for everything that has it, or joins it with another one.
struct IOSPlanCategoryRenameSheet: View {
    let request: IOSPlanCategoryRenameRequest

    @Environment(IOSTrainingStore.self) private var store
    @Environment(\.dismiss) private var dismiss
    @State private var name: String
    @State private var problem: String?
    @State private var isWorking = false
    @FocusState private var isNaming: Bool

    init(request: IOSPlanCategoryRenameRequest) {
        self.request = request
        _name = State(initialValue: request.name)
    }

    /// Another category that has the new name already.
    private var merged: String? {
        request.existing.first { !IOSPlanCategories.isSame($0, request.name) && IOSPlanCategories.isSame($0, name) }
    }

    var body: some View {
        NavigationStack {
            Form {
                Section {
                    TextField("Name der Kategorie", text: $name)
                        .textInputAutocapitalization(.sentences)
                        .submitLabel(.done)
                        .focused($isNaming)
                        .onSubmit { Task { await save() } }
                        .accessibilityIdentifier("category-name")
                } header: {
                    Text("Kategorie umbenennen").textCase(nil)
                } footer: {
                    VStack(alignment: .leading, spacing: 6) {
                        if let problem {
                            Label(problem, systemImage: "exclamationmark.triangle.fill").foregroundStyle(.red)
                        }
                        if let merged {
                            Text("\(merged) gibt es schon. Beide Kategorien werden zusammengelegt.")
                        }
                        Text(request.kind.renameHint)
                    }
                }
                .thrymListRows()
            }
            .disabled(isWorking)
            .thrymScreenBackground()
            .navigationTitle("Kategorie")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) { Button("Abbrechen") { dismiss() }.thrymToolbarDismiss() }
                ToolbarItem(placement: .confirmationAction) {
                    Button("Speichern") { Task { await save() } }.disabled(isWorking)
                }
            }
        }
        .presentationDetents([.medium, .large])
        .onAppear { isNaming = true }
        .onChange(of: name) { _, name in
            problem = IOSPlanCategories.problem(name).flatMap { name.isEmpty ? nil : $0 }
        }
    }

    private func save() async {
        guard !isWorking else { return }
        if let found = IOSPlanCategories.problem(name) {
            report(found)
            return
        }
        isWorking = true
        defer { isWorking = false }
        if await store.renameCategory(request.name, to: name, of: request.kind) {
            dismiss()
        } else {
            report(String(localized: "Die Kategorie konnte nicht gespeichert werden."))
        }
    }

    private func report(_ message: String) {
        problem = message
        isNaming = true
        AccessibilityNotification.Announcement(message).post()
    }
}

/// The category as a field of the plan and the meta-plan editor. It is stored with the form.
struct IOSPlanCategoryField: View {
    let kind: IOSPlanCategoryKind
    let entryID: Int64?
    let entryName: String
    @Binding var category: String?
    let existing: [String]

    @State private var isChoosing = false

    var body: some View {
        Button { isChoosing = true } label: {
            HStack(spacing: 12) {
                ViewThatFits(in: .horizontal) {
                    HStack(spacing: 12) { title; Spacer(minLength: 0); value.lineLimit(1) }
                    VStack(alignment: .leading, spacing: 4) { title; value }
                }
                Spacer(minLength: 0)
                Image(systemName: "chevron.right")
                    .font(.caption.weight(.semibold))
                    .thrymSecondaryText()
                    .accessibilityHidden(true)
            }
            .frame(minHeight: 28)
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .accessibilityLabel("Kategorie")
        .accessibilityValue(category ?? String(localized: "Keine"))
        .accessibilityIdentifier("category-field")
        .sheet(isPresented: $isChoosing) {
            IOSPlanCategorySheet(
                request: IOSPlanCategoryRequest(
                    kind: kind, entryID: entryID ?? 0, entryName: entryName.trimmingCharacters(in: .whitespacesAndNewlines),
                    current: category, existing: existing
                ),
                confirmTitle: String(localized: "Übernehmen")
            ) { chosen in
                category = chosen
                return true
            }
        }
    }

    private var title: some View { Text("Kategorie").foregroundStyle(.primary) }
    private var value: some View { Text(category ?? String(localized: "Keine")).thrymSecondaryText() }
}
