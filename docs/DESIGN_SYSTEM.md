# Lume Design System & Stylebook

A single reference for visual style, shared UI components, and interaction patterns across Lume. Every new screen and UI update should follow these rules so the app feels cohesive across Dark, Light, AMOLED, and Material You (Dynamic Color) themes.

---

## 1. Visual Principles

1. **Surface hierarchy over heavy borders** — separate content using tonal elevation (`background` → `surface` → `card` → `cardHigh`) instead of harsh outlined boxes.
2. **Thumb-first menus** — prefer bottom sheets (`LumeActionSheet` / `LumeBottomSheet`) over floating `DropdownMenu` popups, especially for multi-item menus or anything triggered near the bottom of the screen.
3. **Self-explanatory actions** — multi-select bars and action sheets always show clear text labels alongside icons; never place two visually similar icon-only buttons side by side.
4. **No clipped labels** — use scrollable tabs (`PrimaryScrollableTabRow`) and compact count badges when 4+ tabs or localized strings (e.g. Russian) would otherwise truncate.
5. **Safe destructive actions** — destructive operations (delete entry, clear indexing, delete downloads/translations) are separated visually at the bottom of sheets in `AppColors.danger` and require `ConfirmDialog` confirmation.
6. **Theme-agnostic tokens** — always read colors from `AppColors` (`core/ui/src/main/java/com/lume/app/ui/theme/AppColors.kt`), never hardcoded hex colors. Motion specs come from `Motion` (`ui/theme/Motion.kt`).

---

## 2. Color Tokens (`AppColors`)

| Token | Role |
|---|---|
| `AppColors.background` | Screen canvas, `TopAppBar`, tab bar background. |
| `AppColors.surface` | List cards, bottom sheets (`LumeBottomSheet`, `LumeActionSheet`), banners. |
| `AppColors.card` | Nested containers inside sheets (icon badges, fact cards, summary blocks, unselected chips). |
| `AppColors.cardHigh` | Elevated floating chrome (`LumeFloatingActionBar`, jump-to-current pill, fast-scroll label). |
| `AppColors.search` | Search input fill (`LumeSearchField`, `QuickSearchBar`). |
| `AppColors.accent` / `AppColors.onAccent` | Primary buttons, FABs, active switches/sliders, progress bars. |
| `AppColors.accentText` | Accent text and icons on `background`/`surface` (contrast-safe in Light theme). |
| `AppColors.selection` | Selected rows, active `LumePillChip`, pinned icon badges, AI suggestion highlights. |
| `AppColors.danger` | Destructive labels/icons; use `AppColors.danger.copy(alpha = 0.14f)` for danger icon containers. |
| `AppColors.textPrimary` / `textSecondary` / `textTertiary` | Primary titles, body/hints, metadata/timestamps. |
| `AppColors.divider` | Subtle 1dp dividers and floating bar hairline border. |

All theme palettes are contrast-checked by `core/ui/.../ThemeContrastTest.kt`.

---

## 3. Shape, Spacing & Typography Scale

### Corner Radii
- **6.dp**: Mini badges (`LumeBadge`: `AI`, `IDX`, counts, entity kind).
- **10–12.dp**: Icon containers (`34–40.dp` squircles), `LumePillChip`, `ChoiceChip`, form inputs, primary buttons.
- **14.dp**: List cards, search fields (`LumeSearchField`), nested detail cards, `ActionSheetRow` ripple.
- **16–18.dp**: FABs, `LumeEmptyState` icon container.
- **20.dp**: Floating bottom bars (`LumeFloatingActionBar`), floating pills.

### Spacing
- Screen horizontal padding: **16.dp** (list cards use **12.dp** outer horizontal padding with **12–14.dp** inner padding).
- Vertical rhythm between cards: **3–4.dp** per side (6–8.dp gap).
- Bottom sheet content padding: **16.dp** horizontal, **24.dp** bottom.
- Right-edge clearance on fast-scrollable lists: at least **12.dp** trailing padding so row actions do not touch the scrollbar thumb.

### Typography
- Screen / Sheet title: `18–20.sp`, `FontWeight.Bold`, `AppColors.textPrimary`.
- Card / Row primary title: `15.sp`, `FontWeight.SemiBold` or `Medium`, `AppColors.textPrimary`.
- Body text (notes, summaries, facts): `14.sp`, `lineHeight = 20.sp`, `AppColors.textPrimary`.
- Secondary text / hints / subtitles: `12–13.sp`, `AppColors.textSecondary`.
- Badges & pills: `11.sp`, `FontWeight.SemiBold`.
- Floating bar labels: `10.sp`, `FontWeight.Medium`, `maxLines = 1`.

---

## 4. Shared Component Catalog (`core/ui`)

All shared primitives live in `core/ui/src/main/java/com/lume/app/ui/components/`.

| Component | File | Use for | Avoid |
|---|---|---|---|
| `LumeBottomSheet` | `SheetStates.kt` | **Every** bottom sheet in the app (enforced by `BottomSheetRuleTest`). | Direct `ModalBottomSheet` calls. |
| `LumeActionSheet`, `ActionSheetRow`, `ActionSheetDivider` | `LumeActionSheet.kt` | Action menus from top bars, overflow (`⋮`), or bottom selection bars. | Plain `DropdownMenu` for action lists or bottom-bar submenus. |
| `LumeFloatingActionBar`, `LumeFloatingBarItem` | `LumeSurfaceComponents.kt` | Multi-select bottom action bars (Chapters, Library, Downloads). | Flat full-width bottom bars with unlabeled icons. |
| `LumeSearchField` | `LumeSurfaceComponents.kt` | In-screen search bars (Codex, Chapters top-bar search, Lookup, Filters). | Raw `OutlinedTextField` or bare `BasicTextField` for search. |
| `LumePillChip` | `LumeSurfaceComponents.kt` | Filter toggles, sort selectors, inline detail-sheet action pills. | Default Material `FilterChip` or ad-hoc styled `Text` chips. |
| `ChoiceChip` | `SettingsControls.kt` | Single-choice option grids inside forms and settings sheets. | Ad-hoc radio rows when options fit as chips. |
| `LumeBadge` | `LumeSurfaceComponents.kt` | `AI` / `IDX` tags, tab counts, chapter counts, entity kinds. | Inline custom `Box` + `Text` pills with inconsistent radii. |
| `LumeEmptyState` | `LumeSurfaceComponents.kt` | Empty lists and zero-result search/filter states (with optional CTA). | Plain left-aligned text in an empty screen. |
| `SheetHeader` | `Widgets.kt` | Top title + optional close button in form and filter sheets. | Custom header rows with different font sizes. |
| `ConfirmDialog` | `Widgets.kt` | Confirmation before any destructive delete/clear action. | Immediate deletion on a single icon tap. |

---

## 5. Layout Patterns

### TopAppBar
- Keep at most **3–4** action icons on the right; group secondary actions into a single `MoreVert` → `LumeActionSheet`.
- Never duplicate the same control in both `TopAppBar` and the content area below (e.g., sort button in both bar and filter row).
- Keep `TopAppBar` actions stable across tabs when possible; put tab-specific bulk actions inside the `MoreVert` `LumeActionSheet`.

### Tabs
- Use `PrimaryScrollableTabRow(edgePadding = 12.dp)` whenever there are 4+ tabs or localized labels can exceed 90.dp.
- Always explicitly pass `selectedContentColor = AppColors.accentText` and `unselectedContentColor = AppColors.textSecondary`.
- Render counts as a `LumeBadge` next to the label rather than `Label (12)` text.

### Forms & Editors
- Prefer `LumeBottomSheet` with `SheetHeader`, `RoundedCornerShape(12.dp)` `OutlinedTextField`s, and a bottom action row (`Delete` on the left if editing, `Cancel` + filled accent `Save` on the right) over cramped `AlertDialog`s for multi-field forms.

---

## 6. Screen Unification Roadmap

Status of screens adopting this design system:

- [x] **Chapters list** (`core/ui/.../ChaptersScreen.kt`) — `LumeFloatingActionBar`, `LumeActionSheet`, `LumeSearchField`, `LumeBadge`, `LumePillChip`, `LumeEmptyState`.
- [x] **Glossary & Codex hub** (`feature/novel/.../CodexScreen.kt`) — `PrimaryScrollableTabRow`, `LumeSearchField`, `LumePillChip`, `LumeActionSheet`, `LumeEmptyState`, `LumeBottomSheet` forms, delete confirmation.
- [x] **Reader Lookup sheet** (`feature/novel/.../LookupSheet.kt`) — `LumeSearchField`, `LumeBadge`, `LumeActionSheet`, unified `CodexCard`.
- [x] **Library** (`core/ui/.../LibraryScreen.kt`) — `LumeFloatingActionBar`, `LumeActionSheet`, `LumeSearchField`, `LumeBadge`, `LumeEmptyState`, unified `CategoryChip` & `FilterChipRow`.
- [x] **Saved words** (`feature/novel/.../WordsScreen.kt`) — `LumeActionSheet` for export, `LumeEmptyState`, `LumePillChip` scope toggle, rounded `AppColors.surface` cards.
- [x] **Title details** (`core/ui/.../TitleScreen.kt`) — tonal `AppColors.surface` action cards (`TitleActionCard`), `LumePillChip` genre pills, rounded primary Read CTA.
- [x] **Downloads / History / Updates / Sources** (`core/ui/.../`) — `LumeEmptyState`, `LumeActionSheet` for queue/row/source menus, `LumeBadge`, and rounded `AppColors.surface` cards.
- [x] **Readers, AI setup & shared empty states** (`ReaderChrome.kt`, `NovelReaderChrome.kt`, `TitleSourcesDialog.kt`, `LlmSetup.kt`, `Widgets.kt`) — migrated all remaining `DropdownMenu`s to `LumeActionSheet` (with easy-dismiss in readers), replaced raw `FilterChip`s with `LumePillChip`, and upgraded `EmptyBox` to `LumeEmptyState`.
