import SwiftUI
import Shared

/// Thrym's own license with a link to the source code, the open-source components that ship in
/// the iOS app (`OpenSourceLicenses.forIos()` from `:shared`) and the full text of each license
/// they use. The license texts are legal text and stay untranslated.
struct IOSOpenSourceLicensesScreen: View {
    private let components: [OpenSourceComponent] = OpenSourceLicenses.shared.forIos()

    private var licenses: [OpenSourceLicense] {
        OpenSourceLicenses.shared.licensesOf(components: components)
    }

    private static var appName: String {
        Bundle.main.object(forInfoDictionaryKey: "CFBundleDisplayName") as? String ?? "Thrym"
    }

    var body: some View {
        Form {
            Group {
                Section {
                    Text("\(Self.appName) ist Open Source. Der Quellcode steht unter der \(OpenSourceLicenses.shared.appLicense.title). Außerdem nutzt die App die Open-Source-Komponenten unten. Danke an alle, die sie entwickeln.")
                    if let url = URL(string: OpenSourceLicenses.shared.SOURCE_CODE_URL) {
                        Link("Quellcode auf GitHub", destination: url)
                    }
                }

                Section("Komponenten") {
                    ForEach(components, id: \.name) { component in
                        VStack(alignment: .leading, spacing: 2) {
                            Text(verbatim: component.name)
                                .font(.geist(.body, weight: .semibold))
                            Text(verbatim: "© \(component.copyright)")
                                .font(.geist(.footnote))
                                .thrymSecondaryText()
                            Text(verbatim: component.license.title)
                                .font(.geist(.footnote))
                                .thrymSecondaryText()
                            Text(verbatim: component.url)
                                .font(.geist(.footnote))
                                .thrymSecondaryText()
                        }
                        .accessibilityElement(children: .combine)
                    }
                }

                Section("Lizenztexte") {
                    ForEach(licenses, id: \.spdxId) { license in
                        DisclosureGroup {
                            Text(verbatim: license.text)
                                .font(.system(.caption2, design: .monospaced))
                                .textSelection(.enabled)
                        } label: {
                            Text(verbatim: license.title)
                        }
                    }
                }
            }
            .thrymListRows()
        }
        .thrymScreenBackground()
        .navigationTitle("Open-Source-Lizenzen")
        .navigationBarTitleDisplayMode(.inline)
    }
}
