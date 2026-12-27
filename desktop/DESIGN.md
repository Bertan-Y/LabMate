---
name: Cyber-Glass LaTeX System
colors:
  surface: '#10141a'
  surface-dim: '#10141a'
  surface-bright: '#353940'
  surface-container-lowest: '#0a0e14'
  surface-container-low: '#181c22'
  surface-container: '#1c2026'
  surface-container-high: '#262a31'
  surface-container-highest: '#31353c'
  on-surface: '#dfe2eb'
  on-surface-variant: '#b9cacb'
  inverse-surface: '#dfe2eb'
  inverse-on-surface: '#2d3137'
  outline: '#849495'
  outline-variant: '#3b494b'
  surface-tint: '#00dbe9'
  primary: '#dbfcff'
  on-primary: '#00363a'
  primary-container: '#00f0ff'
  on-primary-container: '#006970'
  inverse-primary: '#006970'
  secondary: '#fface8'
  on-secondary: '#5e0053'
  secondary-container: '#ff24e4'
  on-secondary-container: '#520049'
  tertiary: '#faf3ff'
  on-tertiary: '#3c0090'
  tertiary-container: '#e1d2ff'
  on-tertiary-container: '#7213ff'
  error: '#ffb4ab'
  on-error: '#690005'
  error-container: '#93000a'
  on-error-container: '#ffdad6'
  primary-fixed: '#7df4ff'
  primary-fixed-dim: '#00dbe9'
  on-primary-fixed: '#002022'
  on-primary-fixed-variant: '#004f54'
  secondary-fixed: '#ffd7f0'
  secondary-fixed-dim: '#fface8'
  on-secondary-fixed: '#3a0033'
  on-secondary-fixed-variant: '#840076'
  tertiary-fixed: '#e9ddff'
  tertiary-fixed-dim: '#d1bcff'
  on-tertiary-fixed: '#23005b'
  on-tertiary-fixed-variant: '#5700c9'
  background: '#10141a'
  on-background: '#dfe2eb'
  surface-variant: '#31353c'
typography:
  display-lg:
    fontFamily: Inter
    fontSize: 32px
    fontWeight: '700'
    lineHeight: 40px
    letterSpacing: -0.02em
  headline-md:
    fontFamily: Inter
    fontSize: 24px
    fontWeight: '600'
    lineHeight: 32px
  body-md:
    fontFamily: Inter
    fontSize: 14px
    fontWeight: '400'
    lineHeight: 20px
  code-sm:
    fontFamily: JetBrains Mono
    fontSize: 13px
    fontWeight: '400'
    lineHeight: 18px
  label-xs:
    fontFamily: JetBrains Mono
    fontSize: 11px
    fontWeight: '500'
    lineHeight: 14px
rounded:
  sm: 0.25rem
  DEFAULT: 0.5rem
  md: 0.75rem
  lg: 1rem
  xl: 1.5rem
  full: 9999px
spacing:
  unit: 4px
  container-margin: 16px
  gutter: 8px
  editor-padding: 24px
  toolbar-height: 48px
---

## Brand & Style

This design system blends the technical precision of a high-end LaTeX editor with a "Cyber-Glassmorphism" aesthetic. The goal is to create a high-density, professional environment that feels futuristic yet highly functional. It targets academic researchers, engineers, and power users who spend long hours in code environments. 

The visual language relies on translucent layers, soft background blurs, and luminous accents that provide depth without visual clutter. The interface should feel like a sophisticated heads-up display (HUD)—organized, responsive, and tactile. It balances three distinct environmental modes (Dark Cyber, Low Blue Light, and Clean White) to cater to varying lighting conditions and user focus needs.

## Colors

The palette is anchored by the **Dark Cyber** mode, utilizing deep obsidian tones and neon cyan highlights for a high-contrast coding experience. 

- **Primary (Cyan/Neon):** Reserved for interactive states, cursor placement, and successful compilations.
- **Secondary (Magenta/Purple):** Used for LaTeX commands and syntax highlighting.
- **Low Blue Light (Sepia):** Shifts the entire UI into a warm parchment spectrum to reduce eye strain during late-night sessions.
- **Clean White:** Provides a high-clarity alternative for daylight environments, using soft grays instead of harsh blacks for text.

Glassmorphism is achieved through `backdrop-filter: blur(12px)` combined with semi-transparent versions of the surface colors defined above.

## Typography

The typography system prioritizes legibility in tool-dense layouts. **Inter** serves as the primary sans-serif for UI elements, menus, and headings, providing a modern and neutral feel. 

**JetBrains Mono** is utilized for the primary editor area and all technical labels (line numbers, status bars, and console output). This monospaced choice ensures that complex LaTeX syntax remains perfectly aligned. 

- **Editor Font:** Always monospaced, 13px or 14px for optimal density.
- **UI Labels:** Small, often uppercase with slight tracking to maintain readability in cramped sidebars.

## Layout & Spacing

This design system uses a **fluid, panel-based grid** optimized for multitasking. The layout is divided into collapsible functional zones:
1. **Navigation Sidebar:** Left-aligned, fixed width (240px).
2. **Editor Core:** Fluid center, max-width constrained for reading comfort.
3. **Live Preview:** Right-aligned fluid panel with sync-scroll.
4. **Utility Bottom Bar:** Status and logs.

The spacing rhythm is based on a **4px grid** to allow for the extreme density required by a professional LaTeX tool. Gutters are kept tight (8px) to maximize screen real estate, while the editor itself uses generous internal padding (24px) to focus the user's eye on the document content.

## Elevation & Depth

Depth is established through layered translucency rather than traditional shadows.
- **Level 0 (Base):** The primary background color (Mode-specific).
- **Level 1 (Panels):** Glass surfaces with a 1px inner border (white at 10% opacity) and a subtle backdrop blur.
- **Level 2 (Modals/Popovers):** Higher blur intensity (20px) and a faint outer glow matching the primary accent color.
- **Glow Effects:** Critical UI elements (like the "Compile" button) feature a soft peripheral glow (`box-shadow: 0 0 15px rgba(0, 240, 255, 0.3)`) to indicate focus or active state.

## Shapes

The shape language is consistently "Soft-Tech." Standard components use a **0.5rem (8px)** corner radius to feel approachable yet modern. 

- **Input Fields & Buttons:** 8px radius.
- **Floating Tooltips:** 4px radius for a sharper, precise look.
- **Outer Container Panes:** 12px-16px radius to frame the entire application window.
- **Status Indicators:** Fully circular (pill-shaped) to distinguish from structural elements.

## Components

### Buttons
Primary buttons use a glass-filled background with a vibrant 1px border. On hover, the border glow intensifies. Secondary buttons are ghost-style (outline only) until hovered.

### Input Fields (Editor-Specific)
Inputs should have no background until focused. Upon focus, a subtle glass frost effect fills the background, and the bottom border illuminates with the primary accent color.

### Chips & Tags
Used for LaTeX packages or document labels. These are pill-shaped with low-opacity fills and monospaced labels.

### Cards & Panels
Panels in the sidebar use "Divideless" design—separation is achieved through slight variations in backdrop-blur intensity or thin 1px horizontal lines at 5% opacity.

### Navigation (Tabs)
Active tabs feature a "glow-bar" beneath the text, while inactive tabs remain semi-transparent JetBrains Mono text.