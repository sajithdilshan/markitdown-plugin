import { test } from 'node:test';
import assert from 'node:assert/strict';
import { EditorState } from '@codemirror/state';
import { reveal, revealContext, revealedRange, revealInputsChanged, setRevealRange } from '../src/reveal.js';

const DOC = '# Title\n\n| a | b |\n|---|---|\n| one | two |\n\nafter\n';

function stateOf(doc = DOC) {
  return EditorState.create({ doc, extensions: [reveal] });
}

test('nothing is revealed in an unfocused editor without a reveal range', () => {
  const { touches, touchesLines } = revealContext(stateOf());
  assert.equal(touches(10, 20), false);
  assert.equal(touchesLines(10, 20), false);
});

test('a reveal range reveals what overlaps it even when the editor is unfocused', () => {
  const state = stateOf().update({ effects: setRevealRange.of({ from: 31, to: 34 }) }).state;
  const { touches, touchesLines } = revealContext(state);
  assert.equal(touches(9, 42), true, 'the table containing the range');
  assert.equal(touchesLines(32, 32), true);
  assert.equal(touches(0, 7), false, 'the heading before it');
  assert.equal(touches(44, 49), false, 'the paragraph after it');
});

test('the reveal range moves with edits and is cleared with null', () => {
  let state = stateOf().update({ effects: setRevealRange.of({ from: 31, to: 34 }) }).state;
  state = state.update({ changes: { from: 0, insert: 'xx' } }).state;
  assert.deepEqual(revealedRange(state), { from: 33, to: 36 });
  state = state.update({ effects: setRevealRange.of(null) }).state;
  assert.equal(revealedRange(state), null);
});

test('setting the reveal range counts as a reveal input change', () => {
  const tr = stateOf().update({ effects: setRevealRange.of({ from: 1, to: 2 }) });
  assert.equal(revealInputsChanged(tr), true);
  assert.equal(revealInputsChanged(stateOf().update({ changes: { from: 0, insert: 'x' } })), false);
});
