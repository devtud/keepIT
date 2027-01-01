import { createElement } from 'react';
import { renderToStaticMarkup } from 'react-dom/server';
import { describe, expect, it } from 'vitest';
import { Markdown } from './Markdown';
import { applyMarkdown } from './markdownEdit';

/**
 * Indent and outdent, held to what the renderer makes of the result: whatever the list, each item
 * shows at the level it was moved to, and every other item where it was. The single cases are in
 * `markdownEdit.json`.
 */

/** A small random generator with a seed, so that a failure comes back. */
function seeded(seed: number) {
  let a = seed;
  return (below: number) => {
    a = (a * 1103515245 + 12345) % 2147483648;
    return Math.floor((a / 2147483648) * below);
  };
}

/** A list of up to eight items, nested at random, in the styles people write. */
function randomList(pick: (below: number) => number): string {
  const open: { content: number; marker: string; number: number }[] = [];
  const lines: string[] = [];
  const count = 2 + pick(7);
  for (let i = 0; i < count; i++) {
    const level = pick(Math.min(open.length, 3) + 1);
    const before = open[level];
    open.length = level;
    const base = level === 0 ? 0 : open[level - 1].content;
    const indent = before && base > 0 ? before.content - before.marker.length - 1 : base + (level > 0 ? pick(2) : 0);
    const number = before && before.number > 0 ? before.number + 1 : before ? 0 : pick(2) * (level === 0 ? 1 + pick(10) : 1);
    const marker = number > 0 ? `${number}.` : '-';
    open.push({ content: indent + marker.length + 1, marker, number });
    lines.push(`${' '.repeat(indent)}${marker} w${i}`);
    if (pick(6) === 0) lines.push(`${' '.repeat(indent + marker.length + 1)}more${i}`);
  }
  return lines.join('\n');
}

/** How deep each word is nested once rendered: w0 → 1, and so on; 0 for text outside a list. */
function depths(source: string): Map<string, number> {
  const html = renderToStaticMarkup(createElement(Markdown, { text: source }));
  const out = new Map<string, number>();
  let depth = 0;
  for (const [token] of html.matchAll(/<li[ >]|<\/li>|(?:w|more)\d+/g)) {
    if (token === '</li>') depth--;
    else if (token.startsWith('<li')) depth++;
    else out.set(token, depth);
  }
  return out;
}

describe('indent and outdent', () => {
  it('move the items they should, and only those, as rendered', () => {
    const pick = seeded(7);
    for (let round = 0; round < 500; round++) {
      const source = randomList(pick);
      const lines = source.split('\n');
      const before = depths(source);
      const first = pick(lines.length);
      const last = Math.min(first + pick(3), lines.length - 1);
      const startOf = (line: number) => lines.slice(0, line).reduce((sum, l) => sum + l.length + 1, 0);
      const by = pick(2) === 0 ? 1 : -1;

      const names = [...before.keys()].filter((name) => name.startsWith('w'));
      const level = (i: number) => before.get(names[i])!;
      const isSelected = (i: number) => {
        const at = lines.findIndex((l) => l.endsWith(` ${names[i]}`));
        return at >= first && at <= last;
      };
      // Every selected item, and what is nested under one, moves once — if its topmost can.
      const expected = new Map(before);
      let under = 0;
      names.forEach((name, i) => {
        if (under > 0 && level(i) > under) {
          expected.set(name, level(i) + by);
        } else {
          under = 0;
          let can = isSelected(i) && (by === 1 || level(i) > 1);
          if (can && by === 1) {
            can = false;
            for (let j = i - 1; j >= 0 && level(j) >= level(i); j--) {
              if (level(j) === level(i) && !isSelected(j)) can = true;
            }
          }
          if (can) {
            under = level(i);
            expected.set(name, level(i) + by);
          }
        }
        const more = name.replace('w', 'more');
        if (expected.has(more)) expected.set(more, expected.get(name)!);
      });

      const edit = applyMarkdown(source, startOf(first) + lines[first].length, startOf(last) + lines[last].length, by === 1 ? 'indent' : 'outdent');
      expect(Object.fromEntries(depths(edit.value)), `${source}\n--- ${by} on ${first}..${last} ---\n${edit.value}`).toEqual(
        Object.fromEntries(expected),
      );
      // The selection still ends where the same lines do.
      expect(edit.value.slice(0, edit.selectionEnd).split('\n').length - 1).toBe(last);
      expect(edit.value.slice(edit.selectionEnd).startsWith('\n') || edit.selectionEnd === edit.value.length).toBe(true);
    }
  });
});
