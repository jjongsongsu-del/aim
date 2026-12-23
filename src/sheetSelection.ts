import { computed, type Ref } from "vue";
import type { Row } from "./catalog";
export type Line = Row & {
  reqId: string;
  needs: string[];
  canCorrect?: boolean;
  correction?: {actor:string;at:string;reason:string;before:Record<string,unknown>;after:Record<string,unknown>};
  retried?: boolean;
  outcome?: { anchor: string; id: string; sheet?: number; original: string };
  retryComparison?: {
    sheet?: number;
    origin: string;
    title?: string;
    note?: string;
    newTitle: string;
    newNote: string;
    reason?: string;
    processor?: string;
    processedAt?: string;
    before: Record<string, unknown>;
    after: Record<string, unknown>;
    oldNames: Record<string, string>;
    newNames: Record<string, string>;
  };
  retryDraft?: Row;
  changes?: { field: string; before: unknown; after: unknown }[];
  referenceNames?: Record<string, string>;
};
export function useSheetSelection(
  rows: Readonly<Ref<Line[]>>,
  visible: Readonly<Ref<Line[]>>,
  selected: Ref<string[]>,
  eligible: (r: Line) => boolean,
) {
  const pending = (r: Line) => ["APPLIED", "IN_REVIEW"].includes(r.statusCd);
  const group = computed(() => visible.value.filter(eligible));
  const picked = computed(() =>
    rows.value.filter((r) => selected.value.includes(r.reqId)),
  );
  const map = computed(() => new Map(rows.value.map((r) => [r.reqId, r])));
  const needed = computed(() => {
    const ids = new Set(selected.value);
    for (const id of ids)
      for (const key of map.value.get(id)?.needs || [])
        if (
          !["APPROVED", "EXPIRED"].includes(map.value.get(key)?.statusCd || "")
        )
          ids.add(key);
    return rows.value.filter(
      (r) => ids.has(r.reqId) && !selected.value.includes(r.reqId),
    );
  });
  const dependent = computed(() => {
    const ids = new Set(selected.value);
    let before = 0;
    while (before !== ids.size) {
      before = ids.size;
      for (const r of rows.value)
        if (pending(r) && r.needs.some((k) => ids.has(k))) ids.add(r.reqId);
    }
    return rows.value.filter(
      (r) => ids.has(r.reqId) && !selected.value.includes(r.reqId),
    );
  });
  function include(list: Line[]) {
    selected.value = Array.from(
      new Set([
        ...selected.value,
        ...list.filter(eligible).map((r) => r.reqId),
      ]),
    );
  }
  const all = computed(
    () =>
      !!group.value.length &&
      group.value.every((r) => selected.value.includes(r.reqId)),
  );
  function toggle() {
    if (all.value)
      selected.value = selected.value.filter(
        (id) => !group.value.some((r) => r.reqId === id),
      );
    else include(group.value);
  }

  return { group, picked, map, needed, dependent, include, all, toggle };
}
export type RetryItem = Pick<
  Row,
  "wordNm" | "engNm" | "engAbbrNm" | "classYn" | "wordDesc" | "detail"
> & {
  origin: string;
  draftId?: string;
  draftTime?: string;
};
export type RetrySave = {
  savedAt: string;
  data: {
    requestType?:string;
    lineId?:string;
    title: string;
    note: string;
    active: string;
    revision: string;
    items: RetryItem[];
  };
};
