import SwiftUI

/// What the menu and the suggestion row of a program open, always about one meta-plan.
struct IOSProgramSheet: Identifiable, Equatable {
    enum Kind { case trainingMaxes, changeWeek, suggestions }

    let kind: Kind
    let metaPlanID: Int64

    var id: String { "\(kind)-\(metaPlanID)" }
}

struct IOSProgramSheetContent: View {
    let sheet: IOSProgramSheet
    let unitSystem: String

    @Environment(IOSTrainingStore.self) private var store

    var body: some View {
        let entries = store.planOverview.metaPlans.filter { $0.id == sheet.metaPlanID }
        let program = store.programs(of: entries)[sheet.metaPlanID]
        switch sheet.kind {
        case .trainingMaxes:
            IOSProgramTrainingMaxes(trainingMaxes: program?.trainingMaxes ?? [], unitSystem: unitSystem)
        case .changeWeek:
            if let week = program?.week {
                IOSChangeWeekSheet(metaPlanID: sheet.metaPlanID, weekCount: week.count, currentWeek: week.number)
            }
        case .suggestions:
            IOSProgramSuggestions(metaPlanID: sheet.metaPlanID, unitSystem: unitSystem)
        }
    }
}

/// The training maxes of a program: current value, a change and the latest values.
private struct IOSProgramTrainingMaxes: View {
    private static let shownHistory = 5

    let trainingMaxes: [IOSMetaPlanProgram.TrainingMax]
    let unitSystem: String

    @Environment(IOSTrainingStore.self) private var store
    @Environment(\.dismiss) private var dismiss
    @State private var edited: IOSMetaPlanProgram.TrainingMax?

    var body: some View {
        NavigationStack {
            ScrollView {
                VStack(alignment: .leading, spacing: 16) {
                    if trainingMaxes.allSatisfy({ $0.currentKg == nil }) {
                        VStack(alignment: .leading, spacing: 4) {
                            Text("Noch keine Trainingsmaxima").font(.geist(.headline))
                            Text("Thrym fragt danach, wenn du das erste Training startest.")
                                .font(.geist(.subheadline))
                                .thrymSecondaryText()
                        }
                    }
                    ForEach(trainingMaxes) { card($0) }
                    VStack(alignment: .leading, spacing: 8) {
                        Text("Das Trainingsmaximum ist das Gewicht, mit dem dein Programm rechnet. Es liegt etwas unter deinem Maximum für eine Wiederholung.")
                        Text("Ein Trainingsmaximum gilt für alle Programme mit dieser Übung.")
                    }
                    .font(.geist(.footnote))
                    .thrymSecondaryText()
                }
                .frame(maxWidth: .infinity, alignment: .leading)
                .padding(16)
            }
            .thrymScreenBackground()
            .navigationTitle("Trainingsmaxima")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .confirmationAction) { Button("Fertig") { dismiss() } }
            }
        }
        .sheet(item: $edited) { item in
            IOSTrainingMaxSheet(
                exerciseID: item.exerciseID,
                name: item.name,
                dependents: item.dependents,
                startKg: item.currentKg,
                offers: item.currentKg == nil ? store.firstTrainingMaxes(exerciseID: item.exerciseID) : [:],
                unitSystem: unitSystem
            ) {
                AccessibilityNotification.Announcement(String(localized: "Trainingsmaximum gespeichert")).post()
            }
        }
    }

    private func card(_ item: IOSMetaPlanProgram.TrainingMax) -> some View {
        ThrymCard {
            VStack(alignment: .leading, spacing: 12) {
                HStack(alignment: .top, spacing: 12) {
                    VStack(alignment: .leading, spacing: 4) {
                        IOSWholeWords(item.name)
                            .font(.geist(.headline))
                            .accessibilityAddTraits(.isHeader)
                        Text(item.currentKg.map { IOSTrainingMaxText.weight($0, unitSystem: unitSystem) }
                            ?? String(localized: "Noch nicht gesetzt"))
                            .font(.geist(.title3, weight: .bold).monospacedDigit())
                        ForEach(item.dependents, id: \.self) { dependent in
                            Text("\(dependent) rechnet mit \(item.name)")
                                .font(.geist(.footnote))
                                .thrymSecondaryText()
                        }
                    }
                    Spacer(minLength: 0)
                    Button { edited = item } label: {
                        Image(systemName: "pencil")
                            .font(.title3)
                            .thrymAccentText()
                            .frame(width: 44, height: 44)
                            .contentShape(Rectangle())
                    }
                    .buttonStyle(.plain)
                    .accessibilityLabel(String(localized: "Trainingsmaximum für \(item.name) ändern"))
                }
                if !item.history.isEmpty { history(item) }
            }
        }
    }

    private func history(_ item: IOSMetaPlanProgram.TrainingMax) -> some View {
        VStack(alignment: .leading, spacing: 6) {
            Divider()
            Text("Verlauf").font(.geist(.caption, weight: .semibold)).thrymSecondaryText()
            ForEach(item.history.prefix(Self.shownHistory)) { value in
                let date = value.recordedDate.formatted(date: .abbreviated, time: .omitted)
                let weight = IOSTrainingMaxText.weight(value.valueKg, unitSystem: unitSystem)
                // The weight moves below the date when large text leaves no room beside it.
                ViewThatFits(in: .horizontal) {
                    HStack { Text(date); Spacer(minLength: 12); Text(weight) }
                    VStack(alignment: .leading) { Text(date); Text(weight) }
                }
                .font(.geist(.footnote).monospacedDigit())
                .accessibilityElement(children: .ignore)
                .accessibilityLabel("\(date): \(weight)")
            }
        }
    }
}

/// Chooses the week a program goes on with. Nothing changes before the button is tapped.
private struct IOSChangeWeekSheet: View {
    let metaPlanID: Int64
    let weekCount: Int

    @Environment(IOSTrainingStore.self) private var store
    @Environment(\.dismiss) private var dismiss
    @State private var selected: Int
    @State private var isWorking = false
    @State private var error: String?
    @FocusState private var focus: IOSTrainingMaxFields.Field?

    init(metaPlanID: Int64, weekCount: Int, currentWeek: Int) {
        self.metaPlanID = metaPlanID
        self.weekCount = weekCount
        _selected = State(initialValue: currentWeek)
    }

    var body: some View {
        IOSTrainingMaxSheetFrame(
            title: String(localized: "Woche ändern"),
            actionTitle: String(localized: "Woche ändern"),
            isWorking: isWorking,
            error: error,
            focus: $focus,
            onCancel: { dismiss() },
            onConfirm: { Task { await change() } }
        ) {
            Text("Die gewählte Woche beginnt von vorn, alle Workouts sind wieder offen. Der Zyklus bleibt derselbe, und deine Trainings bleiben gespeichert.")
                .font(.geist(.subheadline))
            ForEach(1...weekCount, id: \.self) { week in
                IOSChoiceRow(title: String(localized: "Woche \(week)"), detail: nil, isSelected: selected == week) {
                    selected = week
                }
            }
        }
    }

    private func change() async {
        guard !isWorking else { return }
        error = nil
        isWorking = true
        defer { isWorking = false }
        if await store.setProgramWeek(selected, metaPlanID: metaPlanID) {
            dismiss()
        } else {
            error = String(localized: "Die Woche konnte nicht geändert werden.")
            store.errorMessage = nil
        }
    }
}

/// The suggestions that were left for later, on the same card as after a workout.
private struct IOSProgramSuggestions: View {
    let metaPlanID: Int64
    let unitSystem: String

    @Environment(\.dismiss) private var dismiss
    @State private var review = IOSTrainingMaxReview()

    var body: some View {
        NavigationStack {
            ScrollView {
                VStack(alignment: .leading, spacing: 16) {
                    if !review.isEmpty {
                        IOSTrainingMaxReviewCard(model: $review, scope: .program(metaPlanID), unitSystem: unitSystem)
                    }
                }
                .frame(maxWidth: .infinity, alignment: .leading)
                .padding(16)
            }
            .thrymScreenBackground()
            .navigationTitle("Trainingsmaximum")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .confirmationAction) { Button("Fertig") { dismiss() } }
            }
        }
        .trainingMaxReview($review, scope: .program(metaPlanID), unitSystem: unitSystem)
    }
}
