import type { Line } from "./sheetSelection";
export type Round = {
  id: string;
  sheet?: number;
  title?: string;
  note?: string;
  name: string;
  status: string;
  submitted: string;
  applicant: string;
  processed?: string;
  processor?: string;
  reason?: string;
  fields: Record<string, unknown>;
  names: Record<string, string>;
  steps: {
    step_no: number;
    step_nm: string;
    step_type: string;
    display_nm: string;
    owner_id: string;
    decision: string;
    active: boolean;
    decided_at?: string;
  }[];
};

export function compareRounds(
  targetTypeCd: Line["targetTypeCd"],
  a: Round,
  b: Round,
) {
  return {
    targetTypeCd,
    wordNm: b.name,
    retryComparison: {
      origin: a.id,
      sheet: a.sheet,
      title: a.title,
      note: a.note,
      newTitle: b.title || "",
      newNote: b.note || "",
      before: a.fields,
      after: b.fields,
      oldNames: a.names,
      newNames: b.names,
    },
  };
}
