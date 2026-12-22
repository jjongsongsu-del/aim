<script setup lang="ts">
import { computed } from "vue";
import DataTable from "./DataTable.vue";
import { useSession } from "./session";
import { kinds, type Impact, type Kind } from "./catalog";
const p = defineProps<{ impact: Impact; name: string; kind: Kind }>();
const session = useSession();
const domains = computed(() =>
  p.impact.items.filter((r) => ["DOMAIN", "CODE"].includes(r.kind)),
);
const terms = computed(() => p.impact.items.filter((r) => r.kind === "TERM"));
const aliases = computed(() =>
  p.impact.items.filter((r) => ["FORBIDDEN", "SYNONYM"].includes(r.kind)),
);
const models = computed(() => p.impact.usages.filter((u) => u.model));
const columns = computed(() => p.impact.usages.filter((u) => u.db));
const depth = (n: number) =>
  n === 1 ? "직접 영향" : "간접 영향 · " + n + "단계";
</script>
<template>
  <div class="impactPanel">
    <h2>{{ name }} · 변경영향 {{ impact.totalImpactCount }}건</h2>
    <p v-if="!impact.totalImpactCount">해당 항목을 참조하는 대상이 없습니다.</p>
    <DataTable
      v-if="domains.length || ['TERM', 'WORD', 'CODE'].includes(kind)"
      :title="kind === 'TERM' ? '코드 도메인' : '도메인·코드'"
      :columns="[
        '표준구분',
        '그룹',
        '도메인명',
        '데이터타입',
        '길이',
        '소수점',
        '영향',
      ]"
      :rows="
        domains.map((r) => [
          session.divisions[r.stdDivCd],
          r.domainGrpNm,
          r.name,
          r.dataTypeCd,
          r.dataLen,
          r.decLen,
          depth(r.depth),
        ])
      "
    />
    <DataTable
      v-if="kind !== 'TERM' && !['FORBIDDEN', 'SYNONYM'].includes(kind)"
      title="표준용어"
      :columns="['표준구분', '논리명', '물리약어명', '인포타입', '영향']"
      :rows="
        terms.map((r) => [
          session.divisions[r.stdDivCd],
          r.name,
          r.abbr,
          r.info,
          depth(r.depth),
        ])
      "
    />
    <DataTable
      v-if="aliases.length"
      title="연결 표현"
      :columns="['유형', '단어명', '약어']"
      :rows="aliases.map((r) => [kinds[r.kind], r.name, r.abbr])"
    />
    <DataTable
      title="모델·엔터티"
      :columns="[
        '시스템',
        '주제영역',
        '논리모델',
        '엔터티',
        '속성명',
        '물리모델',
      ]"
      :rows="
        models.map((u) => [
          u.system,
          u.subject,
          u.model,
          u.entity,
          u.attribute,
          u.physicalModel || u.table_name,
        ])
      "
    />
    <DataTable
      title="DB 컬럼"
      :columns="['시스템', 'DB.테이블.컬럼', '데이터타입']"
      :rows="
        columns.map((u) => [
          u.system,
          [u.db, u.table_name, u.column_name].join('.'),
          u.dataType || terms.find((t) => t.id === u.term)?.info,
        ])
      "
    />
  </div>
</template>
