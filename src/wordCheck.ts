import { ref, watch } from "vue";
import { resources, type Row } from "./catalog";
import { useSession } from "./session";
export type Match = {
  name: string;
  english: string;
  abbr: string;
  status: string;
  kind: string;
  person?: string;
  department?: string;
};

export function useWordCheck(
  row: () => Row,
  enabled: () => boolean,
  field: "wordNm" | "engAbbrNm",
) {
  const session = useSession(),
    retry = ref(0);
  const result = ref({ state: "idle", message: "", matches: [] as Match[] });
  const refresh = () => retry.value++;
  watch(
    () => (field === "wordNm" ? row().wordDesc : [row().wordNm, row().engNm]),
    () => {
      // A spelling with no exact matches cannot become a duplicate by editing its meaning.
      if (
        row().targetTypeCd === "WORD" &&
        (result.value.matches.length || result.value.state === "failed")
      )
        refresh();
    },
  );
  watch(
    () => [
      enabled(),
      row(),
      row().stdDivCd,
      row().wordId,
      row().targetTypeCd,
      row().applyType,
      row()[field],
      row().targetTypeCd==="DOMAIN" && [row().wordNm,row().detail.groupNm,row().detail.dataType,row().detail.length,row().detail.scale],
      session.token,
      retry.value,
    ],
    (_, __, cleanup) => {
      const f = row(),
        value = f[field].trim();
      result.value = { state: "idle", message: "", matches: [] };
      if (!enabled() || !value || !f.stdDivCd || !session.token) return;
      const controller = new AbortController();
      result.value.state = "checking";
      const timer = setTimeout(async () => {
        const context = () =>
          f.targetTypeCd !== "WORD"
            ? ""
            : field === "wordNm"
              ? f.wordDesc
              : JSON.stringify([f.wordNm, f.engNm]);
        const sent = context();
        try {
          const data = await session.call(
            `standard/${resources[f.targetTypeCd]}/availability`,
            {
              field,
              value,
              stdDivCd: f.stdDivCd,
              excludeWordId: f.applyType === "NEW" ? "" : f.wordId,
              wordNm: f.wordNm,
              domain: f.targetTypeCd==="DOMAIN" ? {
                groupNm:f.detail.groupNm,dataType:f.detail.dataType,length:f.detail.length||0,scale:f.detail.scale||0,
              }:undefined,
              engNm: f.engNm,
              wordDesc:
                f.targetTypeCd === "WORD" && field === "wordNm"
                  ? f.wordDesc
                  : undefined,
            },
            controller.signal,
          );
          if (controller.signal.aborted) return;
          if (data.matches.length && sent !== context()) {
            refresh();
            return;
          }
          result.value = {
            state: data.duplicate ? "duplicate" : "available",
            message: data.message,
            matches: data.matches,
          };
        } catch (e) {
          if (!controller.signal.aborted)
            result.value = {
              state: "failed",
              message: (e as Error).message,
              matches: [],
            };
        }
      }, 250);
      cleanup(() => {
        clearTimeout(timer);
        controller.abort();
      });
    },
    { immediate: true, flush: "sync" },
  );
  return { result, refresh };
}
