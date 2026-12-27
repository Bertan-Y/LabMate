import SwiftUI

// MARK: - Color (port of Android Color.kt)

extension Color {
    init(hex: UInt) {
        let red = Double((hex >> 16) & 0xFF) / 255.0
        let green = Double((hex >> 8) & 0xFF) / 255.0
        let blue = Double(hex & 0xFF) / 255.0
        let opacity = Double((hex >> 24) & 0xFF) / 255.0
        self.init(.sRGB, red: red, green: green, blue: blue, opacity: opacity)
    }
}

/// Tüm Android `Color.kt` token'ları (Dark/Light + Technical Noir) taşır.
public struct LabMatePalette: Sendable {
    public let background: Color
    public let background2: Color
    public let background3: Color
    public let background4: Color
    public let border: Color
    public let border2: Color
    public let accent: Color
    public let accentDim: Color
    public let text: Color
    public let text2: Color
    public let text3: Color
    public let danger: Color
    public let warning: Color
    public let ok: Color

    // Technical Noir token'ları
    public let surface: Color
    public let surfaceDim: Color
    public let surfaceBright: Color
    public let surfaceContainerLowest: Color
    public let surfaceContainerLow: Color
    public let surfaceContainer: Color
    public let surfaceContainerHigh: Color
    public let surfaceContainerHighest: Color
    public let onSurface: Color
    public let onSurfaceVariant: Color
    public let outline: Color
    public let outlineVariant: Color
    public let primary: Color
    public let primaryContainer: Color
    public let primaryFixedDim: Color
    public let onPrimary: Color
    public let onPrimaryContainer: Color
    public let secondary: Color
    public let secondaryContainer: Color
    public let onSecondary: Color
    public let error: Color
    public let errorContainer: Color
    public let onBackground: Color
    public let contentRed: Color
    public let contentBrown: Color
    public let contentBlue: Color
    public let surfaceTint: Color
}

/// Android `LabMateColors` eşi: dark ve light paletler.
public enum LabMateColors {
    public static let dark: LabMatePalette = LabMatePalette(
        background: Color(hex: 0xFF070C14),
        background2: Color(hex: 0xFF0C1422),
        background3: Color(hex: 0xFF101D2E),
        background4: Color(hex: 0xFF162438),
        border: Color(hex: 0xFF1C2E44),
        border2: Color(hex: 0xFF243D58),
        accent: Color(hex: 0xFF00C896),
        accentDim: Color(hex: 0x1800C896),
        text: Color(hex: 0xFFCCE4F7),
        text2: Color(hex: 0xFF6A8FAD),
        text3: Color(hex: 0xFF304D65),
        danger: Color(hex: 0xFFFF5252),
        warning: Color(hex: 0xFFF5A623),
        ok: Color(hex: 0xFF3DDC84),
        surface: Color(hex: 0xFF0e141c),
        surfaceDim: Color(hex: 0xFF0e141c),
        surfaceBright: Color(hex: 0xFF343a43),
        surfaceContainerLowest: Color(hex: 0xFF090f16),
        surfaceContainerLow: Color(hex: 0xFF161c24),
        surfaceContainer: Color(hex: 0xFF1b2028),
        surfaceContainerHigh: Color(hex: 0xFF242a33),
        surfaceContainerHighest: Color(hex: 0xFF2f353e),
        onSurface: Color(hex: 0xFFdee2ee),
        onSurfaceVariant: Color(hex: 0xFFbacac1),
        outline: Color(hex: 0xFF85948c),
        outlineVariant: Color(hex: 0xFF3c4a43),
        primary: Color(hex: 0xFF82ffcf),
        primaryContainer: Color(hex: 0xFF42e5b0),
        primaryFixedDim: Color(hex: 0xFF39dfab),
        onPrimary: Color(hex: 0xFF003828),
        onPrimaryContainer: Color(hex: 0xFF006348),
        secondary: Color(hex: 0xFF9ecaff),
        secondaryContainer: Color(hex: 0xFF144977),
        onSecondary: Color(hex: 0xFF003258),
        error: Color(hex: 0xFFffb4ab),
        errorContainer: Color(hex: 0xFF93000a),
        onBackground: Color(hex: 0xFFdde3ee),
        contentRed: Color(hex: 0xFFffb4ab),
        contentBrown: Color(hex: 0xFFd7c0ae),
        contentBlue: Color(hex: 0xFF9ecaff),
        surfaceTint: Color(hex: 0xFF39dfab)
    )

    public static let light: LabMatePalette = LabMatePalette(
        background: Color(hex: 0xFFEEF4FA),
        background2: Color(hex: 0xFFFFFFFF),
        background3: Color(hex: 0xFFE5EDF5),
        background4: Color(hex: 0xFFDCE6F0),
        border: Color(hex: 0xFFC8D9E8),
        border2: Color(hex: 0xFFB5C9D9),
        accent: Color(hex: 0xFF007A5E),
        accentDim: Color(hex: 0x12007A5E),
        text: Color(hex: 0xFF0B1928),
        text2: Color(hex: 0xFF4C6E87),
        text3: Color(hex: 0xFF6388A5),
        danger: Color(hex: 0xFFD63333),
        warning: Color(hex: 0xFFC47A00),
        ok: Color(hex: 0xFF1A7A3A),
        surface: Color(hex: 0xFF0e141c),
        surfaceDim: Color(hex: 0xFF0e141c),
        surfaceBright: Color(hex: 0xFF343a43),
        surfaceContainerLowest: Color(hex: 0xFF090f16),
        surfaceContainerLow: Color(hex: 0xFF161c24),
        surfaceContainer: Color(hex: 0xFF1b2028),
        surfaceContainerHigh: Color(hex: 0xFF242a33),
        surfaceContainerHighest: Color(hex: 0xFF2f353e),
        onSurface: Color(hex: 0xFFdee2ee),
        onSurfaceVariant: Color(hex: 0xFFbacac1),
        outline: Color(hex: 0xFF85948c),
        outlineVariant: Color(hex: 0xFF3c4a43),
        primary: Color(hex: 0xFF82ffcf),
        primaryContainer: Color(hex: 0xFF42e5b0),
        primaryFixedDim: Color(hex: 0xFF39dfab),
        onPrimary: Color(hex: 0xFF003828),
        onPrimaryContainer: Color(hex: 0xFF006348),
        secondary: Color(hex: 0xFF9ecaff),
        secondaryContainer: Color(hex: 0xFF144977),
        onSecondary: Color(hex: 0xFF003258),
        error: Color(hex: 0xFFffb4ab),
        errorContainer: Color(hex: 0xFF93000a),
        onBackground: Color(hex: 0xFFdde3ee),
        contentRed: Color(hex: 0xFFffb4ab),
        contentBrown: Color(hex: 0xFFd7c0ae),
        contentBlue: Color(hex: 0xFF9ecaff),
        surfaceTint: Color(hex: 0xFF39dfab)
    )
}

// MARK: - Typography (port of Android Type.kt)

public struct LabMateTextStyle: Sendable {
    public let font: Font
    public let size: CGFloat
    public let lineHeight: CGFloat
    public let letterSpacing: CGFloat?
}

public struct LabMateTypography: Sendable {
    public let headlineLarge: LabMateTextStyle
    public let headlineMedium: LabMateTextStyle
    public let titleLarge: LabMateTextStyle
    public let bodyLarge: LabMateTextStyle
    public let bodyMedium: LabMateTextStyle
    public let labelMedium: LabMateTextStyle
    public let labelSmall: LabMateTextStyle

    public init(
        headlineLarge: LabMateTextStyle,
        headlineMedium: LabMateTextStyle,
        titleLarge: LabMateTextStyle,
        bodyLarge: LabMateTextStyle,
        bodyMedium: LabMateTextStyle,
        labelMedium: LabMateTextStyle,
        labelSmall: LabMateTextStyle
    ) {
        self.headlineLarge = headlineLarge
        self.headlineMedium = headlineMedium
        self.titleLarge = titleLarge
        self.bodyLarge = bodyLarge
        self.bodyMedium = bodyMedium
        self.labelMedium = labelMedium
        self.labelSmall = labelSmall
    }

    public static let technicalNoir = LabMateTypography(
        headlineLarge: LabMateTextStyle(
            font: Font.system(size: 32, weight: .semibold),
            size: 32,
            lineHeight: 40,
            letterSpacing: nil
        ),
        headlineMedium: LabMateTextStyle(
            font: Font.system(size: 24, weight: .semibold),
            size: 24,
            lineHeight: 32,
            letterSpacing: nil
        ),
        titleLarge: LabMateTextStyle(
            font: Font.system(size: 22, weight: .bold),
            size: 22,
            lineHeight: 28,
            letterSpacing: 0
        ),
        bodyLarge: LabMateTextStyle(
            font: Font.system(size: 16, weight: .regular),
            size: 16,
            lineHeight: 24,
            letterSpacing: 0.5
        ),
        bodyMedium: LabMateTextStyle(
            font: Font.system(size: 14, weight: .regular),
            size: 14,
            lineHeight: 20,
            letterSpacing: nil
        ),
        labelMedium: LabMateTextStyle(
            font: Font.system(size: 12, design: .monospaced),
            size: 12,
            lineHeight: 16,
            letterSpacing: 0.5
        ),
        labelSmall: LabMateTextStyle(
            font: Font.system(size: 10, design: .monospaced),
            size: 10,
            lineHeight: 16,
            letterSpacing: 0.5
        )
    )

    public static let standard = LabMateTypography(
        headlineLarge: LabMateTextStyle(
            font: Font.system(size: 32, weight: .semibold),
            size: 32,
            lineHeight: 40,
            letterSpacing: nil
        ),
        headlineMedium: LabMateTextStyle(
            font: Font.system(size: 24, weight: .semibold),
            size: 24,
            lineHeight: 32,
            letterSpacing: nil
        ),
        titleLarge: LabMateTextStyle(
            font: Font.system(size: 22, weight: .bold),
            size: 22,
            lineHeight: 28,
            letterSpacing: 0
        ),
        bodyLarge: LabMateTextStyle(
            font: Font.system(size: 16, weight: .regular),
            size: 16,
            lineHeight: 24,
            letterSpacing: 0.5
        ),
        bodyMedium: LabMateTextStyle(
            font: Font.system(size: 14, weight: .regular),
            size: 14,
            lineHeight: 20,
            letterSpacing: nil
        ),
        labelMedium: LabMateTextStyle(
            font: Font.system(size: 12, design: .monospaced),
            size: 12,
            lineHeight: 16,
            letterSpacing: 0.5
        ),
        labelSmall: LabMateTextStyle(
            font: Font.system(size: 11, weight: .medium),
            size: 11,
            lineHeight: 16,
            letterSpacing: 0.5
        )
    )
}

// MARK: - LabMateTheme environment

public struct LabMateThemeValues: Sendable {
    public let palette: LabMatePalette
    public let typography: LabMateTypography

    public init(palette: LabMatePalette, typography: LabMateTypography) {
        self.palette = palette
        self.typography = typography
    }
}

private struct LabMateThemeEnvironmentKey: EnvironmentKey {
    static let defaultValue: LabMateThemeValues = LabMateThemeValues(
        palette: LabMateColors.dark,
        typography: LabMateTypography.technicalNoir
    )
}

extension EnvironmentValues {
    public var labMateThemeValues: LabMateThemeValues {
        get { self[LabMateThemeEnvironmentKey.self] }
        set { self[LabMateThemeEnvironmentKey.self] = newValue }
    }

    public var labMateColors: LabMatePalette {
        labMateThemeValues.palette
    }
}

// MARK: - LabMateTheme modifier

public struct LabMateThemeModifier: ViewModifier {
    private let palette: LabMatePalette?
    private let typography: LabMateTypography?

    public init(palette: LabMatePalette? = nil, typography: LabMateTypography? = nil) {
        self.palette = palette
        self.typography = typography
    }

    public func body(content: Content) -> some View {
        let values: LabMateThemeValues
        if let palette = palette {
            values = LabMateThemeValues(
                palette: palette,
                typography: typography ?? LabMateTypography.technicalNoir
            )
        } else {
            values = LabMateThemeValues(
                palette: LabMateColors.dark,
                typography: LabMateTypography.technicalNoir
            )
        }
        return content.environment(\.labMateThemeValues, values)
    }
}

extension View {
    public func labMateTheme(palette: LabMatePalette? = nil, typography: LabMateTypography? = nil) -> some View {
        modifier(LabMateThemeModifier(palette: palette, typography: typography))
    }
}

// MARK: - Kart / Badge / Button stilleri

public struct LabMateCardStyle {
    public let cornerRadius: CGFloat
    public let padding: CGFloat

    public static let standard = LabMateCardStyle(cornerRadius: 16, padding: 16)
}

public struct LabMateBadgeStyle {
    public let background: Color
    public let textColor: Color

    public static let accent = LabMateBadgeStyle(
        background: LabMateColors.dark.accentDim,
        textColor: LabMateColors.dark.accent
    )
}

public struct LabMateButtonStyle {
    public let background: Color
    public let textColor: Color

    public static let accent = LabMateButtonStyle(
        background: LabMateColors.dark.accent,
        textColor: LabMateColors.dark.onPrimary
    )
}

extension View {
    public func labMateCard(cornerRadius: CGFloat = 16) -> some View {
        self.background(
            RoundedRectangle(cornerRadius: cornerRadius)
                .fill(LabMateColors.dark.background2)
        )
        .clipShape(RoundedRectangle(cornerRadius: cornerRadius))
    }

    public func labMateBadge(_ text: String) -> some View {
        Text(text)
            .font(.system(size: 11, weight: .medium))
            .foregroundColor(LabMateColors.dark.accent)
            .padding(.horizontal, 10)
            .padding(.vertical, 4)
            .background(LabMateColors.dark.accentDim)
            .clipShape(Capsule())
    }

    public func labMateButton(_ title: String) -> some View {
        Text(title)
            .font(.system(size: 16, weight: .semibold))
            .foregroundColor(LabMateColors.dark.onPrimary)
            .padding(.horizontal, 16)
            .padding(.vertical, 10)
            .background(LabMateColors.dark.accent)
            .clipShape(RoundedRectangle(cornerRadius: 12))
    }
}
