import { parseMixed } from '@lezer/common';
import { tags } from '@lezer/highlight';
import { parser as yamlParser } from '@lezer/yaml';

const FENCE = /^---[ \t]*$/;
const CLOSE = /^(---|\.\.\.)[ \t]*$/;
// Only this much of the document is scanned for the closing fence.
const MAX_SCAN = 64 * 1024;

/** True when the document starts with `---` and a matching closing fence follows. */
function hasClosingFence(input) {
  const lines = input.read(0, Math.min(input.length, MAX_SCAN)).split('\n');
  return lines.slice(1).some((l) => CLOSE.test(l));
}

/**
 * Lezer-markdown extension parsing a YAML frontmatter block at the very start of the document
 * (instead of it being read as a horizontal rule plus a setext heading). The content is parsed as YAML.
 */
export const frontmatter = {
  defineNodes: [
    { name: 'Frontmatter', block: true },
    { name: 'FrontmatterMark', style: tags.processingInstruction },
    { name: 'FrontmatterContent' },
  ],
  parseBlock: [
    {
      name: 'Frontmatter',
      before: 'HorizontalRule',
      parse(cx, line) {
        if (cx.lineStart !== 0 || cx.depth !== 1 || !FENCE.test(line.text) || !hasClosingFence(cx.input)) return false;
        const children = [cx.elt('FrontmatterMark', 0, line.text.length)];
        let contentFrom = -1;
        let contentTo = -1;
        let end = line.text.length;
        while (cx.nextLine()) {
          const lineEnd = cx.lineStart + line.text.length;
          if (CLOSE.test(line.text)) {
            if (contentFrom >= 0) children.push(cx.elt('FrontmatterContent', contentFrom, contentTo));
            children.push(cx.elt('FrontmatterMark', cx.lineStart, lineEnd));
            end = lineEnd;
            cx.nextLine();
            break;
          }
          if (contentFrom < 0) contentFrom = cx.lineStart;
          contentTo = end = lineEnd;
        }
        cx.addElement(cx.elt('Frontmatter', 0, end, children));
        return true;
      },
    },
  ],
  wrap: parseMixed((node) => (node.name === 'FrontmatterContent' ? { parser: yamlParser } : null)),
};
