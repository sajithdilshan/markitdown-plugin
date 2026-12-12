import { StateEffect, StateField } from '@codemirror/state';
import { EditorView, ViewPlugin } from '@codemirror/view';

/** Sets (or clears, with null) the selection snapshot used for revealing syntax during a mouse drag. */
export const setFrozen = StateEffect.define();

const setFocused = StateEffect.define();

/** Editor focus mirrored into state, so StateField-based decorations (block widgets) can react to it. */
const editorFocused = StateField.define({
  create: () => false,
  update(value, tr) {
    for (const effect of tr.effects) if (effect.is(setFocused)) value = effect.value;
    return value;
  },
  provide: () => EditorView.focusChangeEffect.of((state, focusing) => setFocused.of(focusing)),
});

/** True when the transaction changes what should be revealed beyond selection/doc changes. */
export function revealInputsChanged(tr) {
  return tr.effects.some(
    (effect) => effect.is(setFrozen) || effect.is(setFocused) || effect.is(setRevealHold) || effect.is(setRevealRange),
  );
}

/**
 * While a review comment popup is open, focus is in the IDE popup rather than the page. Holding the
 * reveal state keeps revealing as if the editor were focused, so the layout doesn't shift under the
 * popup. Set by reviewComments.js (`review:hold`); cleared when the editor regains focus.
 */
export const setRevealHold = StateEffect.define();
const revealHold = StateField.define({
  create: () => false,
  update(value, tr) {
    for (const effect of tr.effects) if (effect.is(setRevealHold)) value = effect.value;
    return value;
  },
});

/**
 * Selection + focus captured on mousedown. While set, reveal decisions use it instead of the live
 * selection, so markup doesn't appear/disappear (and shift the layout) mid-drag.
 */
export const frozenSelection = StateField.define({
  create: () => null,
  update(value, tr) {
    if (value && tr.docChanged) value = { selection: value.selection.map(tr.changes), focused: value.focused };
    for (const effect of tr.effects) if (effect.is(setFrozen)) value = effect.value;
    return value;
  },
});

const freezeOnMouseDown = ViewPlugin.fromClass(
  class {
    constructor(view) {
      this.view = view;
      this.thaw = () => {
        if (this.view.state.field(frozenSelection) !== null) {
          this.view.dispatch({ effects: setFrozen.of(null) });
        }
      };
      for (const type of ['mouseup', 'dragend', 'blur']) window.addEventListener(type, this.thaw);
    }

    destroy() {
      for (const type of ['mouseup', 'dragend', 'blur']) window.removeEventListener(type, this.thaw);
    }
  },
  {
    eventHandlers: {
      mousedown(event, view) {
        if (event.button !== 0) return;
        view.dispatch({ effects: setFrozen.of({ selection: view.state.selection, focused: view.hasFocus }) });
      },
    },
  },
);

/**
 * Builds the reveal predicates for one decoration pass.
 * `touches` checks exact range overlap (inline syntax); `touchesLines` expands to whole lines (block syntax).
 * Nothing is revealed while the editor is unfocused. Inline syntax is only revealed by carets; a range
 * selection also reveals a block it lies entirely inside, so selecting text in a revealed code block or
 * table keeps its source showing instead of snapping back to the rendered widget.
 */
export function revealContext(state) {
  const frozen = state.field(frozenSelection, false);
  const focused = state.field(revealHold, false) || (frozen ? frozen.focused : state.field(editorFocused, false));
  const allRanges = (frozen ? frozen.selection : state.selection).ranges;
  const carets = allRanges.filter((range) => range.empty);
  const selections = allRanges.filter((range) => !range.empty);

  const forced = state.field(revealRange, false);
  const inForced = (from, to) => Boolean(forced) && from <= forced.to && to >= forced.from;

  const touches = (from, to) => inForced(from, to) || (focused && carets.some((range) => from <= range.to && to >= range.from));
  const touchesLines = (from, to) => {
    const start = state.doc.lineAt(from).from;
    const end = state.doc.lineAt(Math.min(to, state.doc.length)).to;
    return touches(start, end) || (focused && selections.some((range) => range.from >= start && range.to <= end));
  };

  return { touches, touchesLines };
}

/**
 * A source range ({from, to}, or null) shown as markdown source as if the caret were in it, focus
 * or not. Set while a review comment's popup is open, so a comment inside a rendered table,
 * diagram, image or hidden syntax shows its exact text and the popup can sit right below it.
 */
export const setRevealRange = StateEffect.define();
const revealRange = StateField.define({
  create: () => null,
  update(value, tr) {
    if (value && tr.docChanged) value = { from: tr.changes.mapPos(value.from, 1), to: tr.changes.mapPos(value.to, -1) };
    for (const effect of tr.effects) if (effect.is(setRevealRange)) value = effect.value;
    return value;
  },
});

/** The range set with setRevealRange, or null. */
export function revealedRange(state) {
  return state.field(revealRange, false) || null;
}

/** True while a review popup holds the reveal state (see setRevealHold). */
export function isRevealHeld(state) {
  return state.field(revealHold, false) === true;
}

export const reveal = [editorFocused, frozenSelection, freezeOnMouseDown, revealHold, revealRange];
