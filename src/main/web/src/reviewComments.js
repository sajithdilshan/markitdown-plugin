import { StateEffect, StateField } from '@codemirror/state';
import { Decoration, EditorView, ViewPlugin, WidgetType } from '@codemirror/view';
import { syntaxTree } from '@codemirror/language';
import { isRevealHeld, setRevealHold, setRevealRange } from './reveal.js';

/**
 * Agent CLI review comments in the page (Agent CLI docs/review_comments_markit_plan.md §5.4).
 * Draws a highlight on the text, a marker in the left margin and a comment box below the block;
 * rendered widgets (tables, diagrams, images) highlight themselves via commentsOverlapping().
 * Agent CLI owns the comments: the page only draws what the IDE sends (`review:comments`) and
 * reports selections, clicks and positions back. Inactive until the IDE sends `review:enabled`.
 */

/** Replaces all comments ([{id, text, from, to, orphaned}]), as sent by the IDE. */
export const setReviewComments = StateEffect.define();
const setReviewEnabled = StateEffect.define();

/** Comments, mapped through local edits until the IDE sends the confirmed positions. */
export const reviewComments = StateField.define({
  create: () => [],
  update(comments, tr) {
    for (const effect of tr.effects) if (effect.is(setReviewComments)) return effect.value;
    if (!tr.docChanged) return comments;
    // Like an IntelliJ RangeMarker: typing at either edge stays outside the comment.
    return comments.map((c) => {
      const from = tr.changes.mapPos(c.from, 1);
      return { ...c, from, to: Math.max(from, tr.changes.mapPos(c.to, -1)) };
    });
  },
});

const reviewEnabled = StateField.define({
  create: () => false,
  update(value, tr) {
    for (const effect of tr.effects) if (effect.is(setReviewEnabled)) value = effect.value;
    return value;
  },
});

/** True if the transaction replaced the comments (other extensions rebuild their widgets then). */
export function reviewCommentsChanged(tr) {
  return tr.effects.some((effect) => effect.is(setReviewComments));
}

/** Found (not orphaned) comments overlapping [from, to); used by table, diagram and image widgets. */
export function commentsOverlapping(state, from, to) {
  const comments = state.field(reviewComments, false) || [];
  return comments.filter((c) => !c.orphaned && c.to > c.from && c.from < to && c.to > from);
}

// Blocks whose rendering replaces their source; a comment box inside one would be hidden with it.
const blockNodes = new Set(['Table', 'FencedCode', 'Frontmatter']);

/**
 * Where a popup for text ending at `offset` belongs, as {left, top, bottom} in viewport pixels, or
 * null when that text isn't rendered (scrolled far away). Followed comments are revealed as source
 * (setRevealRange), so this is the text position even inside tables, diagrams and code blocks.
 */
function anchorCoords(view, offset) {
  const pos = Math.min(offset, view.state.doc.length);
  return view.coordsAtPos(pos, -1) || view.coordsAtPos(pos, 1);
}

/**
 * Where a comment's box goes: the end of the comment's last line, or the end of the enclosing
 * table / code block / front matter, so the box sits below the block whether it is rendered or
 * revealed (it doesn't jump when the caret enters the block).
 */
export function boxPosition(state, comment) {
  const { doc } = state;
  // A selection of whole lines ends at the start of the next line; the comment belongs above that.
  const last = comment.to > comment.from && doc.lineAt(comment.to).from === comment.to ? comment.to - 1 : comment.to;
  let anchor = doc.lineAt(last).to;
  for (let node = syntaxTree(state).resolveInner(last, 1); node; node = node.parent) {
    if (blockNodes.has(node.name) && doc.lineAt(node.from).from === node.from) anchor = doc.lineAt(node.to).to;
  }
  return anchor;
}

class CommentBoxWidget extends WidgetType {
  constructor(comment, onOpen) {
    super();
    this.comment = comment;
    this.onOpen = onOpen;
  }

  eq(other) {
    const a = this.comment;
    const b = other.comment;
    return a.id === b.id && a.text === b.text && a.orphaned === b.orphaned;
  }

  toDOM() {
    // Block widgets space themselves with padding (CodeMirror's height map ignores margins).
    const box = document.createElement('div');
    box.className = this.comment.orphaned ? 'cm-review-box cm-review-orphaned' : 'cm-review-box';
    const card = box.appendChild(document.createElement('div'));
    card.className = 'cm-review-card';
    const label = card.appendChild(document.createElement('div'));
    label.className = 'cm-review-label';
    label.textContent = this.comment.orphaned ? 'Agent comment (not found)' : 'Agent comment';
    const text = card.appendChild(document.createElement('div'));
    text.className = 'cm-review-text';
    text.textContent = this.comment.text;
    card.addEventListener('mousedown', (event) => {
      event.preventDefault();
      this.onOpen(this.comment.id, event.clientX, event.clientY);
    });
    return box;
  }

  ignoreEvent() {
    return true;
  }
}

/** Builds highlight, margin marker and box decorations for all comments. Pure over the state. */
export function buildReviewDecorations(state, comments, onOpen) {
  const { doc } = state;
  const out = [];
  for (const c of comments) {
    if (c.from > doc.length || c.to > doc.length) continue;
    if (!c.orphaned && c.to > c.from) {
      out.push(Decoration.mark({ class: 'cm-review-highlight' }).range(c.from, c.to));
    }
    const lineClass = c.orphaned ? 'cm-review-line cm-review-line-orphaned' : 'cm-review-line';
    out.push(Decoration.line({ class: lineClass, attributes: { 'data-review-id': c.id } }).range(doc.lineAt(c.from).from));
    // side 2: after other block widgets at the same place (e.g. the live diagram below revealed mermaid source).
    out.push(Decoration.widget({ widget: new CommentBoxWidget(c, onOpen), block: true, side: 2 }).range(boxPosition(state, c)));
  }
  return Decoration.set(out, true);
}


/**
 * The review comments extension, talking to the IDE through [channel] (hostChannel.js).
 * Inactive until the IDE sends `review:enabled` (Agent CLI installed and the file commentable).
 */
export function reviewCommentsExtension(channel) {
  let activeView = null;
  /**
   * Asks the IDE to open the edit popup. It is placed below the end of the comment's text (like in
   * the code editor, and where review:anchor keeps it while scrolling), falling back to the click.
   */
  const open = (id, clickX, clickY) => {
    const comment = activeView && activeView.state.field(reviewComments).find((c) => c.id === id);
    // Show the commented text as source first, so the popup is placed below the text itself.
    if (comment) activeView.dispatch({ effects: setRevealRange.of({ from: comment.from, to: comment.to }) });
    const coords = comment && anchorCoords(activeView, comment.to);
    const x = coords ? coords.left : clickX;
    const y = coords ? coords.bottom : clickY;
    channel.post('review:open', { id, x: Math.round(x), y: Math.round(y) });
  };

  const decorations = StateField.define({
    create: () => Decoration.none,
    update(value, tr) {
      if (!tr.docChanged && !reviewCommentsChanged(tr)) return value;
      return buildReviewDecorations(tr.state, tr.state.field(reviewComments), open);
    },
    provide: (field) => EditorView.decorations.from(field),
  });

  const bridge = ViewPlugin.fromClass(
    class {
      constructor(view) {
        this.view = view;
        activeView = view;
        this.selectionFrame = 0;
        channel.on('review:enabled', () => view.dispatch({ effects: setReviewEnabled.of(true) }));
        channel.on('review:comments', (comments) => view.dispatch({ effects: setReviewComments.of(comments) }));
        channel.on('review:hold', ({ hold }) => view.dispatch({ effects: setRevealHold.of(Boolean(hold)) }));
        // While an IDE popup is open, report where its text is so the popup can follow it.
        this.anchor = null;
        this.anchorFrame = 0;
        // `id` is set for edit popups: that comment's text is revealed as source while it is followed.
        channel.on('review:follow', ({ offset, id }) => {
          this.anchor = typeof offset === 'number' ? Math.min(offset, view.state.doc.length) : null;
          this.anchorId = typeof id === 'string' ? id : null;
          this.revealFollowed();
          this.scheduleAnchor();
        });
        this.onScroll = () => this.scheduleAnchor();
        view.scrollDOM.addEventListener('scroll', this.onScroll);
        // Margin markers are drawn with ::before, so clicks on them land on the line (or widget) left of its box.
        this.onMouseDown = (event) => {
          this.releaseHold();
          const target = event.target.closest('.cm-review-line, .lm-commented');
          if (!target || event.clientX >= target.getBoundingClientRect().left) return;
          const id = (target.dataset.reviewId || target.dataset.reviewIds || '').split(' ')[0];
          if (!id) return;
          event.preventDefault();
          event.stopPropagation();
          open(id, event.clientX, event.clientY);
        };
        view.dom.addEventListener('mousedown', this.onMouseDown, true);
      }

      update(update) {
        if (!update.state.field(reviewEnabled)) return;
        // The popup closed and IntelliJ gave focus back to the page: stop holding the reveal state.
        if (update.focusChanged && update.view.hasFocus) setTimeout(() => this.releaseHold());
        if (this.anchor !== null && update.docChanged) this.anchor = update.changes.mapPos(this.anchor, -1);
        if (this.anchor !== null && (update.docChanged || update.geometryChanged)) this.scheduleAnchor();
        if (update.selectionSet || update.docChanged || update.geometryChanged) this.scheduleSelection();
      }

      /** Reports the selection once per frame, so the IDE never acts on a stale one (e.g. a fast shortcut). */
      scheduleSelection() {
        if (this.selectionFrame) return;
        this.selectionFrame = requestAnimationFrame(() => this.reportSelection());
      }

      /** Sends the selection now (also right before a context menu, so the IDE never sees a stale one). */
      reportSelection() {
        cancelAnimationFrame(this.selectionFrame);
        this.selectionFrame = 0;
        const { from, to } = this.view.state.selection.main;
        const coords = this.view.coordsAtPos(to, -1) || this.view.coordsAtPos(to, 1);
        const x = coords ? coords.left : 0;
        const y = coords ? coords.bottom : 0;
        channel.post('review:selection', { from, to, x: Math.round(x), y: Math.round(y) });
      }

      /**
       * While an edit popup is open its comment's text is shown as source, whatever it is in (table,
       * diagram, image, code block, hidden syntax), so the popup sits right below that text.
       */
      revealFollowed() {
        const comment = this.anchorId && this.view.state.field(reviewComments).find((c) => c.id === this.anchorId);
        this.view.dispatch({ effects: setRevealRange.of(comment ? { from: comment.from, to: comment.to } : null) });
      }

      releaseHold() {
        if (isRevealHeld(this.view.state)) this.view.dispatch({ effects: setRevealHold.of(false) });
      }

      /** Posts review:anchor {x, y, visible} once per frame: the bottom-left of the followed position. */
      scheduleAnchor() {
        if (this.anchor === null || this.anchorFrame) return;
        this.anchorFrame = requestAnimationFrame(() => {
          this.anchorFrame = 0;
          if (this.anchor === null) return;
          const coords = anchorCoords(this.view, this.anchor);
          const box = this.view.scrollDOM.getBoundingClientRect();
          // coordsAtPos is null for text outside the rendered viewport: that counts as out of view.
          const visible = Boolean(coords) && coords.bottom > box.top && coords.top < box.bottom;
          const x = coords ? Math.round(coords.left) : 0;
          const y = coords ? Math.round(coords.bottom) : 0;
          channel.post('review:anchor', { x, y, visible });
        });
      }

      destroy() {
        cancelAnimationFrame(this.anchorFrame);
        this.view.scrollDOM.removeEventListener('scroll', this.onScroll);
        cancelAnimationFrame(this.selectionFrame);
        this.view.dom.removeEventListener('mousedown', this.onMouseDown, true);
      }
    },
    {
      eventHandlers: {
        contextmenu(event, view) {
          if (!view.state.field(reviewEnabled)) return false;
          event.preventDefault();
          view.plugin(bridge)?.reportSelection();
          channel.post('review:contextmenu', { x: event.clientX, y: event.clientY });
          return true;
        },
      },
    },
  );

  return [reviewComments, reviewEnabled, decorations, bridge, reviewTheme];
}

// A speech bubble, used as a CSS mask so it takes the theme colour.
const ICON = "url(\"data:image/svg+xml,%3Csvg xmlns='http://www.w3.org/2000/svg' viewBox='0 0 16 16'%3E%3Cpath d='M3 2h10a2 2 0 0 1 2 2v6a2 2 0 0 1-2 2H8l-3.5 3v-3H3a2 2 0 0 1-2-2V4a2 2 0 0 1 2-2z'/%3E%3C/svg%3E\")";
const accent = 'var(--md-accent, #2f7fd1)';
const soft = (percent) => `color-mix(in srgb, ${accent} ${percent}%, transparent)`;
const muted = 'var(--md-rule, #888)';

const marker = (color) => ({
  content: '""',
  position: 'absolute',
  left: '-30px',
  top: '0.35em',
  width: '16px',
  height: '16px',
  background: color,
  mask: `${ICON} center / contain no-repeat`,
  cursor: 'pointer',
});

const reviewTheme = EditorView.baseTheme({
  '.cm-review-highlight': { background: soft(16), borderBottom: `2px solid ${soft(55)}` },
  '.cm-review-line': { position: 'relative' },
  '.cm-review-line::before': marker(accent),
  '.cm-review-line-orphaned::before': marker(muted),
  // Rendered tables, diagrams and images can't contain marks; they outline themselves instead.
  '.lm-commented': { position: 'relative', boxShadow: `0 0 0 2px ${soft(45)}`, borderRadius: '6px' },
  '.lm-commented::before': marker(accent),
  // Images are inline: the line already has a margin marker, so only the picture is outlined.
  'span.lm-commented': { boxShadow: 'none' },
  'span.lm-commented::before': { display: 'none' },
  'span.lm-commented img': { outline: `2px solid ${soft(45)}`, outlineOffset: '2px' },
  '.lm-review-cell': { background: soft(16) },
  '.cm-review-box': { padding: '4px 0 8px', cursor: 'default' },
  '.cm-review-card': {
    borderLeft: `3px solid ${accent}`,
    background: soft(9),
    borderRadius: '6px',
    padding: '6px 12px',
    fontFamily: 'system-ui, -apple-system, "Segoe UI", sans-serif',
    fontSize: '13px',
    lineHeight: '1.45',
    cursor: 'pointer',
    whiteSpace: 'pre-wrap',
  },
  '.cm-review-card:hover': { background: soft(14) },
  '.cm-review-label': { fontSize: '11px', fontWeight: '600', opacity: '0.7', marginBottom: '2px' },
  '.cm-review-orphaned .cm-review-card': { borderLeftColor: muted, background: 'color-mix(in srgb, var(--md-rule, #888) 12%, transparent)' },
});
