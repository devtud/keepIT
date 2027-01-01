import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import type { NoteDto, SyncDto } from '../../api/types';
import { createNoteRefresher, GATHER_MS } from './noteRefresher';

const answer = (...ids: string[]): SyncDto => ({
  notes: ids.map((id) => ({ tag: id, note: { id } as NoteDto })),
  gone: [],
  lists: [],
  noteOrder: 'updated',
});

/** A refresher whose answers the test gives one by one. */
function setup() {
  const asked: { ids: string[]; answer: (a: SyncDto) => Promise<void>; fail: () => Promise<void> }[] = [];
  const shown: string[][] = [];
  const failed = vi.fn();
  const settle = () => vi.advanceTimersByTimeAsync(0);
  const refresher = createNoteRefresher({
    ask: (ids) =>
      new Promise((resolve, reject) =>
        asked.push({
          ids,
          answer: (a) => (resolve(a), settle().then(() => undefined)),
          fail: () => (reject(new Error('offline')), settle().then(() => undefined)),
        }),
      ),
    apply: (a) => shown.push([...a.notes.map((n) => n.note.id), ...a.gone.map((id) => `-${id}`)]),
    failed,
  });
  return { refresher, asked, shown, failed };
}

describe('createNoteRefresher', () => {
  beforeEach(() => void vi.useFakeTimers());
  afterEach(() => void vi.useRealTimers());
  const gather = () => vi.advanceTimersByTimeAsync(GATHER_MS);

  it('asks once for what is named together', async () => {
    const { refresher, asked, shown } = setup();
    refresher.refresh(['a']);
    refresher.refresh(['b', 'a']);
    await gather();
    expect(asked.map((q) => q.ids)).toEqual([['a', 'b']]);
    await asked[0].answer({ ...answer('a'), gone: ['b'] });
    expect(shown).toEqual([['a', '-b']]);
  });

  it('asks the next question only after the last answer, so none overtakes another', async () => {
    const { refresher, asked } = setup();
    refresher.refresh(['a']);
    await gather();
    refresher.refresh(['a']);
    await gather();
    expect(asked).toHaveLength(1);
    await asked[0].answer(answer('a'));
    await gather();
    expect(asked).toHaveLength(2);
  });

  it('leaves out a note the user changed since asking', async () => {
    const { refresher, asked, shown } = setup();
    refresher.refresh(['a', 'b']);
    await gather();
    refresher.changing(['a']);
    await asked[0].answer(answer('a', 'b'));
    expect(shown).toEqual([['b']]);
  });

  it('falls back to fetching everything when asking fails, and goes on after that', async () => {
    const { refresher, asked, failed } = setup();
    refresher.refresh(['a']);
    await gather();
    await asked[0].fail();
    expect(failed).toHaveBeenCalledOnce();
    refresher.refresh(['b']);
    await gather();
    expect(asked[1].ids).toEqual(['b']);
  });
});
