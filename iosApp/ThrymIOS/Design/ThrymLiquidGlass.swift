import SwiftUI

/// Overall look, mirrors the shared `AppearanceStyle` preference.
enum ThrymAppearance: String {
    case ember = "EMBER"
    case liquidGlass = "LIQUID_GLASS"

    init(rawPreference: String) {
        self = ThrymAppearance(rawValue: rawPreference) ?? .liquidGlass
    }
}

private struct ThrymAppearanceKey: EnvironmentKey {
    static let defaultValue: ThrymAppearance = .liquidGlass
}

extension EnvironmentValues {
    var thrymAppearance: ThrymAppearance {
        get { self[ThrymAppearanceKey.self] }
        set { self[ThrymAppearanceKey.self] = newValue }
    }
}

/// Glass strength, same levels as Android's `GlassLevel`.
/// Only `strong` uses a system material (real blur); `standard` and `tint` stay
/// translucent so long lists remain cheap to scroll.
enum ThrymGlassLevel {
    case standard
    case strong
    case tint
}

/// Colored backdrop of the Liquid Glass look. Radial gradients instead of
/// blurred shapes: identical look, no blur cost. The main blob follows the
/// active accent.
struct ThrymLiquidBackground: View {
    @Environment(\.colorScheme) private var colorScheme
    @Environment(\.thrymTheme) private var theme

    var body: some View {
        let dark = colorScheme == .dark
        let base = dark ? Color(red: 7 / 255, green: 8 / 255, blue: 12 / 255) : Color(red: 238 / 255, green: 240 / 255, blue: 246 / 255)
        let strength = dark ? 1.0 : 0.55
        let accent = theme.palette(for: colorScheme).primary
        let teal = Color(red: 46 / 255, green: 196 / 255, blue: 182 / 255)
        let violet = Color(red: 109 / 255, green: 91 / 255, blue: 255 / 255)

        Canvas { context, size in
            context.fill(Path(CGRect(origin: .zero, size: size)), with: .color(base))
            func blob(_ color: Color, x: Double, y: Double, radius: Double, alpha: Double) {
                let center = CGPoint(x: size.width * x, y: size.height * y)
                let r = size.width * radius
                let rect = CGRect(x: center.x - r, y: center.y - r, width: r * 2, height: r * 2)
                context.fill(
                    Path(ellipseIn: rect),
                    with: .radialGradient(
                        Gradient(stops: [
                            .init(color: color.opacity(alpha * strength), location: 0),
                            .init(color: color.opacity(alpha * strength * 0.45), location: 0.55),
                            .init(color: color.opacity(0), location: 1)
                        ]),
                        center: center,
                        startRadius: 0,
                        endRadius: r
                    )
                )
            }
            blob(accent, x: 0.25, y: 0.06, radius: 1.0, alpha: 0.85)
            blob(teal, x: 0.98, y: 0.48, radius: 0.9, alpha: 0.5)
            blob(violet, x: 0.12, y: 0.96, radius: 0.95, alpha: 0.5)
            // Soft veil at the bottom keeps text on lower surfaces readable.
            context.fill(
                Path(CGRect(origin: .zero, size: size)),
                with: .linearGradient(
                    Gradient(stops: [
                        .init(color: base.opacity(0), location: 0.55),
                        .init(color: base.opacity(0.6), location: 1)
                    ]),
                    startPoint: .zero,
                    endPoint: CGPoint(x: 0, y: size.height)
                )
            )
        }
        .ignoresSafeArea()
        .accessibilityHidden(true)
    }
}

private struct ThrymLiquidGlassModifier<S: InsettableShape>: ViewModifier {
    let level: ThrymGlassLevel
    let shape: S
    let tint: Color?

    @Environment(\.colorScheme) private var colorScheme
    @Environment(\.thrymTheme) private var theme
    @Environment(\.accessibilityReduceTransparency) private var reduceTransparency

    func body(content: Content) -> some View {
        let dark = colorScheme == .dark
        content
            .background { surface(dark: dark) }
            .clipShape(shape)
            .overlay {
                shape.strokeBorder(
                    LinearGradient(colors: edge(dark: dark), startPoint: .top, endPoint: .bottom),
                    lineWidth: 1
                )
            }
    }

    @ViewBuilder
    private func surface(dark: Bool) -> some View {
        let accent = tint ?? theme.palette(for: colorScheme).primary
        ZStack {
            if reduceTransparency || theme.reducedMotion {
                shape.fill(opaque(dark: dark, accent: accent))
            } else {
                switch level {
                case .strong:
                    shape.fill(.ultraThinMaterial)
                    shape.fill(dark ? Color(red: 16 / 255, green: 18 / 255, blue: 26 / 255).opacity(0.18) : Color.white.opacity(0.5))
                case .standard:
                    shape.fill(dark ? Color(red: 16 / 255, green: 18 / 255, blue: 26 / 255).opacity(0.28) : Color.white.opacity(0.35))
                case .tint:
                    shape.fill(accent.opacity(dark ? 0.30 : 0.22))
                }
            }
            // The saturated backdrop can otherwise bleed through so strongly that
            // secondary and accent text fall below WCAG AA. Keep the color visible
            // around the surface while giving text a stable neutral glass layer.
            if dark {
                shape.fill(Color.black.opacity(0.84))
            } else if level == .tint {
                shape.fill(Color.white.opacity(0.50))
            }
            shape.fill(
                LinearGradient(colors: sheen(dark: dark), startPoint: .topLeading, endPoint: .bottomTrailing)
            )
        }
    }

    private func opaque(dark: Bool, accent: Color) -> Color {
        switch level {
        case .standard:
            return dark ? Color(red: 26 / 255, green: 28 / 255, blue: 38 / 255) : Color.white
        case .strong:
            return dark ? Color(red: 34 / 255, green: 36 / 255, blue: 48 / 255) : Color.white
        case .tint:
            return accent.opacity(dark ? 0.45 : 0.30)
        }
    }

    private func sheen(dark: Bool) -> [Color] {
        dark
            ? [Color.white.opacity(0.20), Color.white.opacity(0.05), Color.white.opacity(0.03)]
            : [Color.white.opacity(0.70), Color.white.opacity(0.30), Color.white.opacity(0.20)]
    }

    private func edge(dark: Bool) -> [Color] {
        dark
            ? [Color.white.opacity(0.42), Color.white.opacity(0.10), Color.black.opacity(0.30)]
            : [Color.white, Color.white.opacity(0.6), Color.black.opacity(0.06)]
    }
}

extension View {
    /// Liquid Glass surface: translucent tint, sheen from the top leading corner,
    /// bright top edge and dark bottom edge. Falls back to an opaque tint with
    /// "Reduce Transparency" or reduced motion.
    func liquidGlass<S: InsettableShape>(
        _ level: ThrymGlassLevel = .standard,
        in shape: S,
        tint: Color? = nil
    ) -> some View {
        modifier(ThrymLiquidGlassModifier(level: level, shape: shape, tint: tint))
    }
}

/// Screen backdrop per appearance. Liquid Glass hides the system list/form
/// backgrounds (environment-wide), draws the colored backdrop and turns the
/// navigation and tab bars into material; Ember keeps `ember` and
/// `emberNavigationBar` (or nothing).
private struct ThrymScreenBackgroundModifier: ViewModifier {
    let ember: Color?
    let emberNavigationBar: Color?
    @Environment(\.thrymAppearance) private var appearance

    func body(content: Content) -> some View {
        switch appearance {
        case .liquidGlass:
            content
                .scrollContentBackground(.hidden)
                .background { ThrymLiquidBackground() }
                .toolbarBackground(.ultraThinMaterial, for: .navigationBar, .tabBar)
                .toolbarBackground(.visible, for: .tabBar)
        case .ember:
            if let emberNavigationBar {
                content
                    .background { ember?.ignoresSafeArea() }
                    .toolbarBackground(emberNavigationBar, for: .navigationBar)
            } else {
                content.background { ember?.ignoresSafeArea() }
            }
        }
    }
}

extension View {
    /// Applies the screen backdrop of the active appearance; `ember` and
    /// `emberNavigationBar` are the backgrounds the screen used before Liquid
    /// Glass existed.
    func thrymScreenBackground(ember: Color? = nil, emberNavigationBar: Color? = nil) -> some View {
        modifier(ThrymScreenBackgroundModifier(ember: ember, emberNavigationBar: emberNavigationBar))
    }
}

/// Row background of lists and forms: the system cell color in Ember, translucent
/// glass tint in Liquid Glass so the backdrop shows through like on the glass cards.
private struct ThrymListRowsModifier: ViewModifier {
    /// Laid over the row background, e.g. to mark a row that needs attention.
    var tint: Color?
    @Environment(\.thrymAppearance) private var appearance
    @Environment(\.colorScheme) private var colorScheme

    @ViewBuilder
    func body(content: Content) -> some View {
        switch appearance {
        case .liquidGlass:
            content.listRowBackground(
                ZStack {
                    colorScheme == .dark
                        ? Color(red: 0.06, green: 0.07, blue: 0.10).opacity(0.42)
                        : Color.white.opacity(0.55)
                    if let tint { tint }
                }
            )
        case .ember:
            if let tint {
                content.listRowBackground(
                    ZStack {
                        Color(uiColor: .secondarySystemGroupedBackground)
                        tint
                    }
                )
            } else {
                content
            }
        }
    }
}

extension View {
    /// Applies the list row background of the active appearance to every row
    /// inside (sections, groups or single rows). A [tint] is laid over it; set
    /// on a single row, it marks that row without leaving the appearance.
    func thrymListRows(tint: Color? = nil) -> some View {
        modifier(ThrymListRowsModifier(tint: tint))
    }
}

/// Text of the close and cancel buttons in a navigation bar. The bar's glass takes on the
/// backdrop behind it, which is brightest in the accent color at the top leading corner, so
/// accent-colored text disappears there. Liquid Glass uses the neutral label color instead.
private struct ThrymToolbarDismissModifier: ViewModifier {
    @Environment(\.thrymAppearance) private var appearance

    @ViewBuilder
    func body(content: Content) -> some View {
        switch appearance {
        case .liquidGlass:
            content.tint(.primary)
        case .ember:
            content
        }
    }
}

extension View {
    /// Keeps a close or cancel button readable on the navigation bar's glass.
    func thrymToolbarDismiss() -> some View {
        modifier(ThrymToolbarDismissModifier())
    }
}
