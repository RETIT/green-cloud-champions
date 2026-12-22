import { LitElement, css, html } from "lit";
import { customElement } from "lit/decorators.js";

/** In the session storage, so that the order is kept when another period is shown. */
const ORDER_KEY = "gcc-leaderboard-order";
/** The ranks with a medal, see TeamCard.rankClass. */
const MEDALS = 3;

/**
 * The prerendered leaderboard, sorted in the order picked in its select. Each card has its
 * rank in every order as a `data-rank-<order>` attribute.
 */
@customElement("gcc-leaderboard")
export class GccLeaderboard extends LitElement {
  constructor() {
    super();
    this.addEventListener("change", this._onChange);
  }

  override connectedCallback() {
    super.connectedCallback();
    this._restoreOrder();
    window.addEventListener("pageshow", this._onPageShow);
  }

  override disconnectedCallback() {
    super.disconnectedCallback();
    window.removeEventListener("pageshow", this._onPageShow);
  }

  private _select() {
    return this.querySelector<HTMLSelectElement>(".sort-control select");
  }

  private _onChange(e: Event) {
    if (e.target !== this._select()) return;
    this._sort();
    this._storeOrder();
  }

  /**
   * The select may already have another order than the cards: picked before this script was
   * loaded, or restored by Safari, which ignores `autocomplete="off"` outside of a form.
   */
  private _restoreOrder() {
    const select = this._select();
    if (!select) return;
    if (select.selectedOptions[0]?.defaultSelected) {
      const stored = storedOrder();
      const option = [...select.options].find((o) => o.value === stored);
      if (option) option.selected = true;
    } else {
      this._storeOrder();
    }
    this._sort();
  }

  private _storeOrder() {
    const order = this._select()?.value;
    if (!order) return;
    try {
      sessionStorage.setItem(ORDER_KEY, order);
    } catch {
      // The browser denies access to the storage, so the order isn't kept
    }
  }

  /** The back button may restore the page with another order than the one stored since. */
  private _onPageShow = (e: PageTransitionEvent) => {
    if (e.persisted) this._storeOrder();
  };

  /** Moves the cards rather than changing their CSS order, so that they are read and focused in order. */
  private _sort() {
    const order = this._select()?.value;
    const grid = this.querySelector(".leaderboard-grid");
    if (!order || !grid) return;
    const rankOf = (card: HTMLElement) =>
      Number(card.getAttribute(`data-rank-${order}`));
    const current = [...grid.querySelectorAll<HTMLElement>(":scope > .card")];
    const cards = current.toSorted((a, b) => rankOf(a) - rankOf(b));
    if (cards.some((card, i) => card !== current[i])) {
      // A moved card loses its focus, so the others are moved around the focused one
      const focused = cards.findIndex((card) =>
        card.contains(document.activeElement),
      );
      const fixed = Math.max(focused, 0);
      grid.prepend(...cards.slice(0, fixed));
      grid.append(...cards.slice(fixed + 1));
    }
    for (const card of cards) {
      const rank = rankOf(card);
      const badge = card.querySelector(".rank-badge");
      if (badge) badge.textContent = String(rank);
      for (let medal = 1; medal <= MEDALS; medal++) {
        card.classList.toggle(`rank-${medal}`, rank === medal);
      }
    }
  }

  override render() {
    return html`<slot></slot>`;
  }

  static override styles = css`
    :host {
      display: block;
    }
  `;
}

/** Null as well if the browser denies access to the storage. */
function storedOrder() {
  try {
    return sessionStorage.getItem(ORDER_KEY);
  } catch {
    return null;
  }
}

declare global {
  interface HTMLElementTagNameMap {
    "gcc-leaderboard": GccLeaderboard;
  }
}
