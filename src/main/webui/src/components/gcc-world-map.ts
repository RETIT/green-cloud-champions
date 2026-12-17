import { LitElement, css, html, nothing, type PropertyValues } from "lit";
import { customElement, property, query, state } from "lit/decorators.js";
import type { MapSelection } from "../types.ts";

/** The key of the selection shown when no entry of the list is open, see MapView. */
const ALL_TEAMS = "all";
/** Between the pointer and the tooltip, in px. */
const TOOLTIP_OFFSET = 12;
/** In the session storage. Per page, as the demo's team IDs are also those of real teams. */
const SELECTION_KEY = `gcc-map-selection:${window.location.pathname}`;

/**
 * The prerendered map of all teams and the team list next to it. Shows the team whose
 * entry is open on the map, adds tooltips to the dots, and highlights the dot of the
 * location that is hovered or focused in the list. The selected team is kept when the page
 * is reloaded or shows another period.
 */
@customElement("gcc-world-map")
export class GccWorldMap extends LitElement {
  /** By the `data-selection` of the list's entries. */
  @property({ type: Object }) selections: Record<string, MapSelection> = {};
  @state() private _selection = ALL_TEAMS;
  @state() private _hoveredDot: SVGCircleElement | null = null;
  /** In the list. */
  @state() private _hoveredLocation?: string;
  @state() private _focusedLocation?: string;
  @query(".tooltip") private _tooltip!: HTMLElement;
  private _pointer = { x: 0, y: 0 };
  /**
   * Its first toggle event doesn't scroll the map into view: it either comes from
   * `_restoreSelection`, or closes an entry opened before this script was loaded.
   */
  private _openOnLoad: HTMLDetailsElement | null = null;

  constructor() {
    super();
    // Captured, as toggle events don't bubble
    this.addEventListener("toggle", this._onToggle, { capture: true });
    this.addEventListener("pointermove", this._onPointerMove);
    // A tap doesn't move the pointer, and its click follows the pointerleave
    this.addEventListener("click", this._onPointerMove);
    this.addEventListener("pointerleave", this._onPointerLeave);
    this.addEventListener("focusin", this._onFocusIn);
    this.addEventListener("focusout", this._onFocusOut);
  }

  override connectedCallback() {
    super.connectedCallback();
    this._restoreSelection();
    this._openOnLoad = this._openEntry();
    this._selection = this._openOnLoad?.dataset.selection ?? ALL_TEAMS;
    // Replaced by the tooltip
    this.querySelectorAll(".map-dot > title").forEach((title) => title.remove());
    this.querySelectorAll<HTMLElement>("tbody[data-location]").forEach(
      (group) => (group.tabIndex = 0),
    );
    document.addEventListener("pointerdown", this._onDocumentPointerDown);
    window.addEventListener("pageshow", this._onPageShow);
  }

  override disconnectedCallback() {
    super.disconnectedCallback();
    document.removeEventListener("pointerdown", this._onDocumentPointerDown);
    window.removeEventListener("pageshow", this._onPageShow);
  }

  /** Not for all teams, as their selection is also stored when no entry is open. */
  private _restoreSelection() {
    const stored = storedSelection();
    if (stored === ALL_TEAMS) return;
    const entries = this.querySelectorAll<HTMLDetailsElement>(".team-entry");
    const entry = [...entries].find((e) => e.dataset.selection === stored);
    if (entry) entry.open = true;
  }

  private _storeSelection() {
    try {
      sessionStorage.setItem(SELECTION_KEY, this._selection);
    } catch {
      // The browser denies access to the storage, so the selection isn't kept
    }
  }

  /** The back button may restore the page with another selection than the one stored since. */
  private _onPageShow = (e: PageTransitionEvent) => {
    if (e.persisted) this._storeSelection();
  };

  private _openEntry() {
    return this.querySelector<HTMLDetailsElement>("details.team-entry[open]");
  }

  private _dots() {
    return [...this.querySelectorAll<SVGCircleElement>(".map-dot")];
  }

  private _onToggle(e: Event) {
    const entry = e.target;
    if (!(entry instanceof HTMLDetailsElement) || !entry.matches(".team-entry"))
      return;
    this._selection = this._openEntry()?.dataset.selection ?? ALL_TEAMS;
    this._storeSelection();
    // They were in the entry that was open before
    this._hoveredLocation = this._focusedLocation = undefined;
    if (entry === this._openOnLoad) {
      this._openOnLoad = null;
    } else if (entry.open) {
      this._scrollMapIntoView();
    }
  }

  /** Only where the list is below the map, on narrow screens. */
  private _scrollMapIntoView() {
    const map = this.querySelector(".map-panel");
    const list = this.querySelector(".team-list");
    if (
      map &&
      list &&
      list.getBoundingClientRect().top >= map.getBoundingClientRect().bottom
    ) {
      map.scrollIntoView({ block: "nearest" });
    }
  }

  private _onPointerMove(e: MouseEvent) {
    const target = e.target instanceof Element ? e.target : null;
    this._pointer = { x: e.clientX, y: e.clientY };
    this._hoveredDot = target?.closest<SVGCircleElement>(".map-dot") ?? null;
    this._hoveredLocation = locationOf(target);
    this._placeTooltip();
  }

  private _onPointerLeave() {
    this._hoveredDot = null;
    this._hoveredLocation = undefined;
  }

  /** Closes the tooltip of a tapped dot, which no pointerleave follows. */
  private _onDocumentPointerDown = (e: PointerEvent) => {
    if (!(e.target instanceof Node && this.contains(e.target))) {
      this._onPointerLeave();
    }
  };

  private _onFocusIn(e: FocusEvent) {
    this._focusedLocation = locationOf(e.target);
  }

  private _onFocusOut() {
    this._focusedLocation = undefined;
  }

  override updated(changed: PropertyValues) {
    if (changed.has("selections") || changed.has("_selection")) {
      this._showSelection();
    }
    if (changed.has("_hoveredLocation") || changed.has("_focusedLocation")) {
      this._highlight(this._hoveredLocation ?? this._focusedLocation);
    }
    // A popover in the top layer, so that the map's panel doesn't clip it
    const tooltip = this._tooltip;
    if (!this._hoveredValues()) {
      if (tooltip.matches(":popover-open")) tooltip.hidePopover();
      return;
    }
    if (!tooltip.matches(":popover-open")) tooltip.showPopover();
    this._placeTooltip();
  }

  /** Resizes the prerendered dots of all teams to the selection. */
  private _showSelection() {
    const selection = this.selections[this._selection];
    if (!selection) return;
    const dots = new Map(this._dots().map((dot) => [dot.dataset.location, dot]));
    for (const [location, dot] of dots) {
      const values = location ? selection.dots[location] : undefined;
      dot.style.display = values ? "" : "none";
      if (values) dot.setAttribute("r", String(values.r));
    }
    // SVG has no z-index: largest first, so that smaller dots are drawn on top
    for (const location of Object.keys(selection.dots)) {
      const dot = dots.get(location);
      dot?.parentNode?.appendChild(dot);
    }
    const caption = this.querySelector(".map-caption");
    if (caption) caption.textContent = selection.caption;
    const notShown = this.querySelector(".map-not-shown");
    if (notShown) notShown.textContent = selection.notShown ?? "";
  }

  private _highlight(location: string | undefined) {
    for (const dot of this._dots()) {
      dot.classList.toggle(
        "highlighted",
        location !== undefined && dot.dataset.location === location,
      );
    }
  }

  private _hoveredValues() {
    const location = this._hoveredDot?.dataset.location;
    return location ? this.selections[this._selection]?.dots[location] : undefined;
  }

  /** Next to the pointer, on the side where it fits into the viewport. */
  private _placeTooltip() {
    const tooltip = this._tooltip;
    if (!tooltip.matches(":popover-open")) return;
    const { width, height } = tooltip.getBoundingClientRect();
    const { clientWidth, clientHeight } = document.documentElement;
    const { x, y } = this._pointer;
    const left =
      x + TOOLTIP_OFFSET + width <= clientWidth
        ? x + TOOLTIP_OFFSET
        : x - TOOLTIP_OFFSET - width;
    const top =
      y + TOOLTIP_OFFSET + height <= clientHeight
        ? y + TOOLTIP_OFFSET
        : y - TOOLTIP_OFFSET - height;
    tooltip.style.left = `${Math.max(left, 0)}px`;
    tooltip.style.top = `${Math.max(top, 0)}px`;
  }

  override render() {
    const dot = this._hoveredDot;
    const values = this._hoveredValues();
    return html`
      <slot></slot>
      <div class="tooltip" popover="manual">
        ${
          dot && values
            ? html`<div class="name">${dot.dataset.name}</div>
                <code>${values.regions}</code>
                <dl>
                  <dt>CO₂e</dt>
                  <dd>${values.co2}</dd>
                  <dt>Share</dt>
                  <dd>${values.share}</dd>
                </dl>
                <dl class="providers">
                  ${values.providers.map(
                    (provider) =>
                      html`<dt>${provider.name}</dt>
                        <dd>${provider.total}</dd>`,
                  )}
                </dl>`
            : nothing
        }
      </div>
    `;
  }

  /** The map and the list are styled by map.css. */
  static override styles = css`
    .tooltip {
      position: fixed;
      inset: auto;
      margin: 0;
      /* Rather than narrower near the viewport's edge, so it can be measured */
      width: max-content;
      max-width: 22em;
      pointer-events: none;
      background: var(--retit-surface);
      color: var(--retit-text);
      border: 1px solid var(--retit-border);
      border-radius: 3px;
      box-shadow: var(--retit-shadow-raised);
      padding: 0.6em 0.8em;
      font-size: 0.8rem;
      line-height: 1.4;
    }

    .name {
      font-weight: 600;
    }

    code {
      color: var(--retit-text-light);
    }

    dl {
      display: grid;
      grid-template-columns: 1fr auto;
      column-gap: 1.5em;
      margin: 0.4em 0 0;
    }

    dt {
      color: var(--retit-text-light);
    }

    dd {
      margin: 0;
      text-align: right;
      font-weight: 600;
      font-variant-numeric: tabular-nums;
    }

    .providers {
      padding-top: 0.4em;
      border-top: 1px solid var(--retit-border);
    }
  `;
}

/** Null as well if the browser denies access to the storage. */
function storedSelection() {
  try {
    return sessionStorage.getItem(SELECTION_KEY);
  } catch {
    return null;
  }
}

/** Of the group in the list's breakdown the target is in. */
function locationOf(target: EventTarget | null) {
  return target instanceof Element
    ? target.closest<HTMLElement>("tbody[data-location]")?.dataset.location
    : undefined;
}

declare global {
  interface HTMLElementTagNameMap {
    "gcc-world-map": GccWorldMap;
  }
}
