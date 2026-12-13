import SwiftUI
import UniformTypeIdentifiers

struct SettingsScreen: View {
    @EnvironmentObject private var viewModel: IOSSettingsViewModel
    @StateObject private var foreignImport = IOSForeignImportViewModel()

    var body: some View {
        NavigationStack {
            Form {
                Group {
                    Section("Anzeige") {
                        // "Maßeinheiten" keeps the unit system apart from "Einheiten" (sessions);
                        // German still reads "Einheiten".
                        Picker("Maßeinheiten", selection: Binding(
                            get: { viewModel.state.unitSystem },
                            set: viewModel.updateUnitSystem
                        )) {
                            ForEach(viewModel.unitSystemOptions, id: \.self) { option in
                                Text(viewModel.label(for: option)).tag(option)
                            }
                        }

                        Picker("Wochenstart", selection: Binding(
                            get: { viewModel.state.weekStart },
                            set: viewModel.updateWeekStart
                        )) {
                            ForEach(viewModel.weekStartOptions, id: \.self) { option in
                                Text(viewModel.label(for: option)).tag(option)
                            }
                        }

                        Picker("Darstellung", selection: Binding(
                            get: { viewModel.state.appearanceStyle },
                            set: viewModel.updateAppearanceStyle
                        )) {
                            ForEach(viewModel.appearanceStyleOptions, id: \.self) { option in
                                Text(viewModel.label(for: option)).tag(option)
                            }
                        }

                        Picker("Theme-Modus", selection: Binding(
                            get: { viewModel.state.themeMode },
                            set: viewModel.updateThemeMode
                        )) {
                            ForEach(viewModel.themeModeOptions, id: \.self) { option in
                                Text(viewModel.label(for: option)).tag(option)
                            }
                        }

                        Picker("Akzent", selection: Binding(
                            get: { viewModel.state.themeScheme },
                            set: viewModel.updateThemeScheme
                        )) {
                            ForEach(viewModel.themeSchemeOptions, id: \.self) { option in
                                Text(viewModel.label(for: option)).tag(option)
                            }
                        }

                        Toggle("Reduzierte Bewegung", isOn: Binding(
                            get: { viewModel.state.reducedMotion },
                            set: viewModel.updateReducedMotion
                        ))
                    }

                    Section("Training") {
                        Picker("Trainingsansicht", selection: Binding(
                            get: { viewModel.state.workoutLoggingStyle },
                            set: viewModel.updateWorkoutLoggingStyle
                        )) {
                            ForEach(viewModel.workoutLoggingStyleOptions, id: \.self) { option in
                                Text(viewModel.label(for: option)).tag(option)
                            }
                        }

                        Text("„Einfach“ zeigt nur Satz, Gewicht und Wiederholungen. Ohne RPE- oder RIR-Angaben entfallen die Gewichtsvorschläge im Training.")
                            .font(.geist(.footnote))
                            .thrymSecondaryText()

                        Picker("Intensität", selection: Binding(
                            get: { viewModel.state.intensitySystem },
                            set: viewModel.updateIntensitySystem
                        )) {
                            ForEach(viewModel.intensitySystemOptions, id: \.self) { option in
                                Text(viewModel.label(for: option)).tag(option)
                            }
                        }

                        Picker("Deload", selection: Binding(
                            get: { viewModel.state.deloadMode },
                            set: viewModel.updateDeloadMode
                        )) {
                            ForEach(viewModel.deloadModeOptions, id: \.self) { option in
                                Text(viewModel.label(for: option)).tag(option)
                            }
                        }

                        Toggle("Warmup standardmäßig markieren", isOn: Binding(
                            get: { viewModel.state.defaultWarmupFlag },
                            set: viewModel.updateDefaultWarmupFlag
                        ))

                        VStack(alignment: .leading, spacing: 4) {
                            Toggle("Bildschirm im Training anlassen", isOn: Binding(
                                get: { viewModel.state.keepScreenOnDuringWorkout },
                                set: viewModel.updateKeepScreenOnDuringWorkout
                            ))
                            Text("Solange ein Training läuft, geht der Bildschirm nicht aus.")
                                .font(.geist(.footnote))
                                .thrymSecondaryText()
                        }

                        Toggle("Gewichtshistorie über Kontexte teilen", isOn: Binding(
                            get: { viewModel.state.shareWeightHistoryAcrossContexts },
                            set: viewModel.updateShareWeightHistoryAcrossContexts
                        ))

                        VStack(alignment: .leading, spacing: 4) {
                            Toggle("Steigerungen automatisch übernehmen", isOn: Binding(
                                get: { viewModel.state.autoApplyProgression },
                                set: viewModel.updateAutoApplyProgression
                            ))
                            Text("Nach dem Training landen mehr Gewicht oder mehr Wiederholungen vom Coach direkt im Plan. Ein Backoff wartet weiter auf deine Bestätigung.")
                                .font(.geist(.footnote))
                                .thrymSecondaryText()
                        }
                    }

                    Section("Erfolge") {
                        VStack(alignment: .leading, spacing: 4) {
                            Toggle("Spielelemente anzeigen", isOn: Binding(
                                get: { viewModel.state.gamificationEnabled },
                                set: viewModel.updateGamificationEnabled
                            ))
                            Text("Level, XP und die Feier nach dem Training. Die Rekord-Marker an deinen Sätzen bleiben.")
                                .font(.geist(.footnote))
                                .thrymSecondaryText()
                        }
                    }

                    Section("Wochenziel") {
                        Toggle("Wochenziel anzeigen", isOn: Binding(
                            get: { viewModel.state.weeklyGoalEnabled },
                            set: viewModel.updateWeeklyGoalEnabled
                        ))

                        Picker("Ziel", selection: Binding(
                            get: { IOSRecognition.currentGoal(history: viewModel.state.weeklyGoalHistory, weekStart: viewModel.state.weekStart) },
                            set: viewModel.updateWeeklyGoal
                        )) {
                            ForEach(2...7, id: \.self) { goal in
                                Text("\(goal) Trainings pro Woche").tag(goal)
                            }
                        }
                        .disabled(!viewModel.state.weeklyGoalEnabled)

                        Text("Zählt abgeschlossene Trainings pro Woche. Eine Deload-Woche hält die Serie, und je vier gehaltene Wochen bringen eine Woche Puffer.")
                            .font(.geist(.footnote))
                            .thrymSecondaryText()
                    }

                    Section("Rest-Timer") {
                        Toggle("Automatischer Rest-Timer", isOn: Binding(
                            get: { viewModel.state.autoRestTimerEnabled },
                            set: viewModel.updateAutoRestTimerEnabled
                        ))

                        Picker("Feste Dauer", selection: Binding(
                            get: { viewModel.state.defaultRestTimeSeconds },
                            set: viewModel.updateDefaultRestTimeSeconds
                        )) {
                            ForEach([30, 60, 90, 120, 180, 300, 600], id: \.self) { seconds in
                                Text(viewModel.restTimeLabel(seconds)).tag(seconds)
                            }
                        }
                        .disabled(!viewModel.state.autoRestTimerEnabled)

                        Text(
                            viewModel.state.autoRestTimerEnabled
                                ? String(localized: "Nach passenden Arbeitssätzen läuft ein Countdown.")
                                : String(localized: "Deaktiviert: Nach dem Satz läuft die Zeit aufwärts.")
                        )
                        .font(.geist(.footnote))
                        .thrymSecondaryText()

                        Text("Eine eigene Pause pro Übung legst du im Trainingsplan fest. Sie zählt immer herunter.")
                            .font(.geist(.footnote))
                            .thrymSecondaryText()

                        Toggle("Pausentimer auf dem Sperrbildschirm", isOn: Binding(
                            get: { viewModel.state.lockScreenRestTimerEnabled },
                            set: viewModel.updateLockScreenRestTimerEnabled
                        ))

                        Text("Zeigt die laufende Pause auf dem Sperrbildschirm und in der Dynamic Island. Am Ende der Pause ertönt ein Signal.")
                            .font(.geist(.footnote))
                            .thrymSecondaryText()
                    }

                    Section("Hantel und Platten") {
                        Toggle("Plattenrechner aktiv", isOn: Binding(
                            get: { viewModel.state.plateCalculatorEnabled },
                            set: viewModel.updatePlateCalculatorEnabled
                        ))

                        if viewModel.state.plateCalculatorEnabled {
                            Picker("Hantelstange", selection: Binding(
                                get: { viewModel.state.barbellWeightKg },
                                set: viewModel.updateBarbellWeightKg
                            )) {
                                ForEach([20.0, 15.0, 10.0, 8.0, 2.5], id: \.self) { weight in
                                    Text(viewModel.weightLabel(weight)).tag(weight)
                                }
                            }

                            Text("Verfügbare Platten")
                                .font(.geist(.subheadline, weight: .semibold))

                            ForEach([25.0, 20.0, 15.0, 10.0, 5.0, 2.5, 1.25, 0.5], id: \.self) { plate in
                                Toggle(viewModel.weightLabel(plate), isOn: Binding(
                                    get: { viewModel.state.availablePlates.contains(plate) },
                                    set: { enabled in
                                        var plates = viewModel.state.availablePlates
                                        if enabled {
                                            plates.append(plate)
                                        } else {
                                            plates.removeAll { $0 == plate }
                                        }
                                        viewModel.updateAvailablePlates(plates)
                                    }
                                ))
                            }
                        }
                    }

                    Section("Reminder") {
                        Toggle("Training-Erinnerung", isOn: Binding(
                            get: { viewModel.state.reminderEnabled },
                            set: viewModel.setReminderEnabled
                        ))

                        if viewModel.state.reminderEnabled {
                            DatePicker(
                                "Uhrzeit",
                                selection: Binding(
                                    get: { viewModel.reminderDate },
                                    set: viewModel.updateReminderTime
                                ),
                                displayedComponents: .hourAndMinute
                            )

                            ForEach(viewModel.weekdayOptions, id: \.self) { day in
                                Toggle(viewModel.label(for: day), isOn: Binding(
                                    get: { viewModel.state.reminderDays.contains(day) },
                                    set: { viewModel.setReminderDay(day, enabled: $0) }
                                ))
                            }
                        }
                    }

                    Section("Backup") {
                        Button("Backup exportieren") {
                            viewModel.startBackupExport()
                        }

                        Button("Backup importieren") {
                            viewModel.isImportingBackup = true
                        }

                        // Its own presentations hang off this row: a second fileImporter or alert
                        // on the Form would replace the backup ones.
                        VStack(alignment: .leading, spacing: 4) {
                            Button("Aus anderer App importieren") {
                                foreignImport.isPickingFile = true
                            }
                            .disabled(viewModel.isBusy || foreignImport.isBusy)
                            .accessibilityIdentifier("foreignImportEntry")
                            Text("Liftin, Alpha Progression oder Boostcamp. Ergänzt deine Daten um die Trainings oder Pläne und ersetzt nichts.")
                                .font(.geist(.footnote))
                                .thrymSecondaryText()
                        }
                        .fileImporter(
                            isPresented: $foreignImport.isPickingFile,
                            allowedContentTypes: [.commaSeparatedText, .plainText, .text, .json],
                            allowsMultipleSelection: false
                        ) { result in
                            foreignImport.prepare(from: result)
                        }
                        .alert(item: $foreignImport.alert) { alert in
                            Alert(title: Text(alert.title), message: Text(alert.message), dismissButton: .default(Text("OK")))
                        }
                        .onAppear {
                            let settings = viewModel
                            foreignImport.onImported = { settings.refreshRecoveryBackup() }
                        }

                        Button("Lokale Trainingsdaten zurücksetzen", role: .destructive) {
                            viewModel.isConfirmingReset = true
                        }

                        if let date = viewModel.recoveryDate {
                            Text("Wiederherstellungspunkt: \(date.formatted(date: .abbreviated, time: .shortened))")
                                .font(.geist(.footnote, weight: .semibold))

                            if let summary = viewModel.recoverySummary {
                                Text(summary)
                                    .font(.geist(.footnote))
                                    .thrymSecondaryText()
                            }

                            Button("Vorherige Trainingsdaten wiederherstellen") {
                                viewModel.requestRestoreLatestRecovery()
                            }
                        } else {
                            Text("Kein Wiederherstellungspunkt verfügbar")
                                .font(.geist(.footnote))
                                .thrymSecondaryText()
                        }

                        if let date = viewModel.lastSuccessfulExportDate {
                            Text("Letzter erfolgreicher Export: \(date.formatted(date: .abbreviated, time: .shortened))")
                                .font(.geist(.footnote))
                                .thrymSecondaryText()
                        } else {
                            Text("Noch kein erfolgreicher Export")
                                .font(.geist(.footnote))
                                .thrymSecondaryText()
                        }

                        Toggle("An Backup erinnern", isOn: Binding(
                            get: { viewModel.state.backupReminderEnabled },
                            set: viewModel.updateBackupReminderEnabled
                        ))

                        if viewModel.state.backupReminderDue {
                            Text("Ein neuer Export ist fällig.")
                                .font(.geist(.footnote, weight: .semibold))
                                .foregroundStyle(.orange)
                        }
                    }

                    Section("Diagnostics") {
                        Toggle("Diagnostik in Reports beilegen", isOn: Binding(
                            get: { viewModel.state.betaDiagnosticsOptIn },
                            set: viewModel.updateBetaDiagnosticsOptIn
                        ))

                        TextField("Kurzbeschreibung", text: $viewModel.incidentSummary, axis: .vertical)
                            .textInputAutocapitalization(.sentences)

                        VStack(alignment: .leading, spacing: 8) {
                            Text("Details")
                                .font(.geist(.footnote, weight: .semibold))
                                .thrymSecondaryText()

                            TextEditor(text: $viewModel.incidentDetails)
                                .frame(minHeight: 120)
                        }

                        Button("Incident-Report erstellen") {
                            viewModel.createIncidentReport()
                        }
                    }

                    Section("Build") {
                        LabeledContent("Shared-Status", value: SharedBootstrap.statusLine)
                        LabeledContent("Version", value: "\(viewModel.state.versionName) (\(viewModel.state.versionCode))")
                    }

                    Section("Über die App") {
                        NavigationLink("Open-Source-Lizenzen") {
                            IOSOpenSourceLicensesScreen()
                        }
                    }
                }
                .thrymListRows()
            }
            .thrymScreenBackground()
            .navigationTitle("Einstellungen")
            .overlay {
                if viewModel.isBusy || (foreignImport.isBusy && !foreignImport.isShowingAnyReview) {
                    ProgressView("Bitte warten …")
                        .padding(20)
                        .background(.ultraThinMaterial, in: RoundedRectangle(cornerRadius: 16))
                }
            }
        }
        .fileImporter(
            isPresented: $viewModel.isImportingBackup,
            allowedContentTypes: [.json],
            allowsMultipleSelection: false
        ) { result in
            viewModel.prepareBackupImport(from: result)
        }
        .fileExporter(
            isPresented: $viewModel.isExportingBackup,
            document: viewModel.exportDocument,
            contentType: .json,
            defaultFilename: viewModel.exportDocument.fileName
        ) { result in
            switch result {
            case .success:
                viewModel.recordSuccessfulBackupExport()
            case .failure(let error):
                viewModel.activeAlert = SettingsAlert(
                    title: String(localized: "Export fehlgeschlagen"),
                    message: error.localizedDescription
                )
            }
        }
        .sheet(item: $viewModel.shareItem) { item in
            ShareSheet(items: [item.url])
        }
        // The review sits outside the lazy Form: presented from a Form row, it lost its state
        // (scroll position, open dialog, picker) whenever it presented something itself.
        .background {
            Color.clear
                .sheet(isPresented: $foreignImport.isShowingAnyReview, onDismiss: foreignImport.reviewDismissed) {
                    IOSForeignImportReviewScreen(viewModel: foreignImport)
                }
        }
        .alert(item: $viewModel.activeAlert) { alert in
            Alert(
                title: Text(alert.title),
                message: Text(alert.message),
                dismissButton: .default(Text("OK"))
            )
        }
        .confirmationDialog(
            "Lokale Trainingsdaten zurücksetzen?",
            isPresented: $viewModel.isConfirmingReset,
            titleVisibility: .visible
        ) {
            Button("Trainingsdaten zurücksetzen", role: .destructive) {
                viewModel.resetUserData()
            }
            Button("Abbrechen", role: .cancel) { }
        } message: {
            Text("Übungen, Pläne und Trainings werden aus dem lokalen iOS-Speicher gelöscht.")
        }
        .confirmationDialog(
            "Backup importieren?",
            isPresented: $viewModel.isConfirmingBackupImport,
            titleVisibility: .visible
        ) {
            Button("Backup importieren", role: .destructive) {
                viewModel.confirmBackupImport()
            }
            Button("Abbrechen", role: .cancel) {
                viewModel.cancelBackupImport()
            }
        } message: {
            Text(viewModel.pendingImportSummary ?? String(localized: "Die Backup-Datei wurde geprüft."))
        }
        .confirmationDialog(
            "Vorherige Trainingsdaten wiederherstellen?",
            isPresented: $viewModel.isConfirmingRecoveryRestore,
            titleVisibility: .visible
        ) {
            Button("Wiederherstellung durchführen", role: .destructive) {
                viewModel.confirmRestoreLatestRecovery()
            }
            Button("Abbrechen", role: .cancel) {
                viewModel.cancelRecoveryRestore()
            }
        } message: {
            Text("Der aktuelle Trainingsstand wird zuvor wieder als neuer Wiederherstellungspunkt gesichert.")
        }
    }
}
