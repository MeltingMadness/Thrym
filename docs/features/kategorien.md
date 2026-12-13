# Kategorien für Pläne und Meta-Pläne

Pläne und Meta-Pläne lassen sich in eigene, frei benannte Kategorien ordnen, etwa „Kraft“ und „Reha“. Pläne und Meta-Pläne haben getrennte Kategorien; ein Eintrag steht in höchstens einer.

## Verhalten

- **Ohne Kategorien** sieht die Planseite aus wie vorher: keine Überschriften, kein „Ohne Kategorie“.
- **Überschriften** erscheinen, sobald ein Eintrag der Liste eine Kategorie hat. Sie stehen alphabetisch nach der Gerätesprache, „Ohne Kategorie“ zuletzt. Innerhalb einer Überschrift bleibt die Reihenfolge der Liste.
- **Zuweisen:** „Kategorie“ im Menü des Plans oder Meta-Plans speichert nur die Kategorie. Im Editor gibt es dasselbe als Feld, gespeichert wird dort mit dem Formular. Zur Wahl stehen „Keine“, die vorhandenen Kategorien und „Neue Kategorie“.
- **Name:** 1 bis 40 Zeichen, Leerzeichen am Rand fallen weg. Groß- und Kleinschreibung unterscheidet keine Kategorien; es gilt die vorhandene Schreibweise.
- **Umbenennen** an der Überschrift gilt für alle Einträge der Kategorie. Gibt es den neuen Namen schon, werden beide zusammengelegt; der Dialog sagt das vorher.
- Eine Kategorie besteht nur, solange ein Eintrag sie trägt. Löschen gibt es deshalb nicht.
- **Pläne in einem Meta-Plan** stehen nur dort. Sie zählen nicht für die Überschriften; weder ihr Menü noch der Editor bietet eine Kategorie an. Eine gespeicherte bleibt erhalten.
- Namen sind Eingaben der Nutzer und werden nie übersetzt.

## Umsetzung

| | Ort |
|---|---|
| Regeln (Schreibweise, Gruppen, Umbenennen) | `PlanCategories` in `shared/src/commonMain/kotlin/com/thrym/shared/plans/`, Länge und Trimmen in `PlanCategory` (`shared/backup`) |
| Android | `PlanCategoryUi.kt` und `TrainingPlanListScreen.kt` in `feature/plans`; `setCategory` und `renameCategory` in beiden Plan-Repositories |
| iOS | `iosApp/ThrymIOS/Plans/IOSPlanCategories.swift`; Befehle `plan.setCategory`, `plan.renameCategory`, `metaplan.setCategory`, `metaplan.renameCategory` |

Auf Android öffnet langes Drücken auf eine Plankarte das Menü mit „Training starten“, „Bearbeiten“, „Kategorie“ und „Löschen“. Wischen löscht wie bisher nach Rückfrage.
