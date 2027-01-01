import type { SyncDto } from '../../api/types';

/** How long ids are gathered before asking: a change usually comes as a push and an answer together. */
export const GATHER_MS = 30;

interface Refresher {
  /** Fetches these notes again and puts them where they belong; soon, together with others asked for. */
  refresh(ids: readonly string[]): void;
  /** Says the user is changing these notes: an answer asked for before this is too old to show. */
  changing(ids: readonly string[]): void;
}

/**
 * Keeps the notes on screen up to date a few at a time: asks the server for the ones named and hands
 * the answer to `apply`. One question at a time, so an older answer can't land on top of a newer one,
 * and without the notes the user has changed since it was asked. Those are asked for again once their
 * change has been answered (`refresh` from the mutation's `onSettled`). When asking fails, `failed` has
 * to fetch everything, as nobody will name these notes again.
 */
export function createNoteRefresher(deps: {
  ask: (ids: string[]) => Promise<SyncDto>;
  apply: (answer: SyncDto) => void;
  failed: () => void;
}): Refresher {
  const waiting = new Set<string>();
  const changes = new Map<string, number>();
  let busy = false;

  async function run(): Promise<void> {
    while (waiting.size > 0) {
      await new Promise((resolve) => setTimeout(resolve, GATHER_MS));
      const ids = [...waiting];
      waiting.clear();
      const before = new Map(ids.map((id) => [id, changes.get(id)]));
      try {
        const answer = await deps.ask(ids);
        const current = (id: string) => changes.get(id) === before.get(id);
        deps.apply({
          ...answer,
          notes: answer.notes.filter((n) => current(n.note.id)),
          gone: answer.gone.filter(current),
        });
      } catch {
        deps.failed();
      }
    }
  }

  return {
    refresh(ids) {
      for (const id of ids) waiting.add(id);
      if (busy || waiting.size === 0) return;
      busy = true;
      void run().finally(() => (busy = false));
    },
    changing(ids) {
      for (const id of ids) changes.set(id, (changes.get(id) ?? 0) + 1);
    },
  };
}
