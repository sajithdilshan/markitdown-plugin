import { test } from 'node:test';
import assert from 'node:assert/strict';
import { EditorState } from '@codemirror/state';
import { ensureSyntaxTree } from '@codemirror/language';
import { markdown, markdownLanguage } from '@codemirror/lang-markdown';
import { frontmatter } from '../src/frontmatter.js';
import {
  boxPosition,
  buildReviewDecorations,
  commentsOverlapping,
  reviewComments,
  setReviewComments,
} from '../src/reviewComments.js';

/** A fully parsed markdown state, as in Markit (with front matter support). */
function stateOf(doc, extensions = []) {
  const state = EditorState.create({
    doc,
    extensions: [markdown({ base: markdownLanguage, extensions: [frontmatter] }), ...extensions],
  });
  ensureSyntaxTree(state, state.doc.length, 5000);
  return state;
}

/** A found comment on the first occurrence of `snippet`. */
function commentOn(doc, snippet, id = 'c1', text = 'note') {
  const from = doc.indexOf(snippet);
  assert.ok(from >= 0, `"${snippet}" not in the document`);
  return { id, text, from, to: from + snippet.length, orphaned: false };
}

/** Decorations as plain objects: { from, to, kind } with kind 'mark', 'line' or 'box'. */
function decorationsOf(state, comments) {
  const out = [];
  buildReviewDecorations(state, comments, () => {}).between(0, state.doc.length, (from, to, value) => {
    const kind = value.spec.widget ? 'box' : value.spec.class === 'cm-review-highlight' ? 'mark' : 'line';
    out.push({ from, to, kind, className: value.spec.class });
  });
  return out;
}

const PARAGRAPHS = 'First line here.\nSecond line.\n\nThird paragraph.';

test('a found comment gets a highlight, a line marker on its first line and a box after its last line', () => {
  const state = stateOf(PARAGRAPHS);
  const comment = commentOn(PARAGRAPHS, 'line here.\nSecond');
  const decorations = decorationsOf(state, [comment]);
  assert.deepEqual(decorations.map((d) => d.kind).sort(), ['box', 'line', 'mark']);
  assert.deepEqual(decorations.find((d) => d.kind === 'mark'), { from: comment.from, to: comment.to, kind: 'mark', className: 'cm-review-highlight' });
  assert.equal(decorations.find((d) => d.kind === 'line').from, 0);
  assert.equal(decorations.find((d) => d.kind === 'box').from, PARAGRAPHS.indexOf('Second line.') + 'Second line.'.length);
});

test('an orphaned comment has no highlight and a muted marker', () => {
  const state = stateOf(PARAGRAPHS);
  const start = PARAGRAPHS.indexOf('Third');
  const decorations = decorationsOf(state, [{ id: 'c1', text: 'gone', from: start, to: start, orphaned: true }]);
  assert.deepEqual(decorations.map((d) => d.kind).sort(), ['box', 'line']);
  assert.match(decorations.find((d) => d.kind === 'line').className, /cm-review-line-orphaned/);
});

test('comments outside the text are skipped instead of throwing', () => {
  const state = stateOf('short');
  assert.deepEqual(decorationsOf(state, [{ id: 'c1', text: 'x', from: 2, to: 99, orphaned: false }]), []);
});

test('the box goes after the last line of the comment', () => {
  const state = stateOf(PARAGRAPHS);
  assert.equal(boxPosition(state, commentOn(PARAGRAPHS, 'line here')), 'First line here.'.length);
});

test('a whole-line selection ending at the next line start belongs to the line above', () => {
  const state = stateOf(PARAGRAPHS);
  const comment = { id: 'c1', text: 'x', from: 0, to: 'First line here.\n'.length, orphaned: false };
  assert.equal(boxPosition(state, comment), 'First line here.'.length);
});

test('inside a table, a code fence or front matter the box goes below the whole block', () => {
  const table = 'Intro\n\n| A | B |\n|---|---|\n| x | y |\n| z | w |\n\nAfter';
  assert.equal(boxPosition(stateOf(table), commentOn(table, 'x')), table.indexOf('| z | w |') + '| z | w |'.length);

  const fence = 'Intro\n\n```kotlin\nval a = 1\nval b = 2\n```\n\nAfter';
  assert.equal(boxPosition(stateOf(fence), commentOn(fence, 'val a')), fence.indexOf('```\n\nAfter') + 3);

  const front = '---\ntitle: x\nowner: y\n---\n\n# Heading';
  assert.equal(boxPosition(stateOf(front), commentOn(front, 'title')), front.indexOf('---\n\n#') + 3);
});

test('comments move with local edits; typing at either edge stays outside the comment', () => {
  const doc = 'alpha beta gamma';
  let state = stateOf(doc, [reviewComments]);
  state = state.update({ effects: setReviewComments.of([commentOn(doc, 'beta')]) }).state;

  state = state.update({ changes: { from: 0, insert: 'Hi ' } }).state; // before the comment
  assert.deepEqual(pick(state), { from: 9, to: 13 });

  state = state.update({ changes: { from: 9, insert: '>' } }).state; // at its start
  state = state.update({ changes: { from: 14, insert: '<' } }).state; // at its end
  assert.equal(state.sliceDoc(pick(state).from, pick(state).to), 'beta');

  state = state.update({ changes: { from: 12, to: 13, insert: 'XX' } }).state; // inside it
  assert.equal(state.sliceDoc(pick(state).from, pick(state).to), 'beXXa');
});

test('deleting all commented text collapses the comment instead of inverting it', () => {
  const doc = 'alpha beta gamma';
  let state = stateOf(doc, [reviewComments]);
  state = state.update({ effects: setReviewComments.of([commentOn(doc, 'beta')]) }).state;
  state = state.update({ changes: { from: 4, to: 12 } }).state;
  const { from, to } = pick(state);
  assert.equal(from, to);
});

test('new comments from the IDE replace the mapped ones', () => {
  let state = stateOf('one two', [reviewComments]);
  state = state.update({ effects: setReviewComments.of([{ id: 'a', text: 'x', from: 0, to: 3, orphaned: false }]) }).state;
  state = state.update({ effects: setReviewComments.of([]) }).state;
  assert.deepEqual(state.field(reviewComments), []);
});

test('only found comments overlapping a range are reported to widgets', () => {
  const comments = [
    { id: 'in', text: '', from: 5, to: 8, orphaned: false },
    { id: 'edge', text: '', from: 0, to: 5, orphaned: false },
    { id: 'orphan', text: '', from: 6, to: 6, orphaned: true },
    { id: 'empty', text: '', from: 7, to: 7, orphaned: false },
  ];
  let state = stateOf('0123456789', [reviewComments]);
  state = state.update({ effects: setReviewComments.of(comments) }).state;
  assert.deepEqual(commentsOverlapping(state, 5, 10).map((c) => c.id), ['in']);
});

function pick(state) {
  const [comment] = state.field(reviewComments);
  return { from: comment.from, to: comment.to };
}
