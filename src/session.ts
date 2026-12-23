import { defineStore } from "pinia";
import type { Schema } from "./customFields";
export const useSession = defineStore("session", {
  state: () => ({
    token: "",
    role: "",
    local: false,
    canReview: false,
    canRequest: false,
    canCollect: false,
    accessVersion: 0,
    roles: [] as string[],
    requestDivisions: [] as string[],
    reviewDivisions: [] as string[],
    canAdmin: false,
    loginId: "",
    name: "",
    dept: "",
    standard: "",
    divisions: {} as Record<string, string>,
    schemas: {} as Record<string, Schema>,
  }),
  getters: {
    writableDivisions(state) {
      return Object.fromEntries(
        Object.entries(state.divisions).filter(([key]) =>
          state.requestDivisions.includes(key),
        ),
      );
    },
    requestDivision(): string {
      return this.writableDivisions[this.standard]
        ? this.standard
        : Object.keys(this.writableDivisions)[0] || this.defaultDivision;
    },
    defaultDivision(state): string {
      return state.standard || Object.keys(state.divisions)[0] || "INST";
    },
  },
  actions: {
    selectDivision(value: string) {
      this.standard = Object.hasOwn(this.divisions, value) ? value : "";
      try {
        localStorage.setItem("mdm.standard." + this.loginId, this.standard);
      } catch {
        /* session only */
      }
    },
    async login(role: string, password?: string) {
      const res = await fetch(
        password === undefined ? "/api/v1/local/session" : "/api/v1/login",
        {
          method: "POST",
          headers:
            password === undefined
              ? { "X-MDM-Local": role }
              : { "Content-Type": "application/json" },
          body:
            password === undefined
              ? undefined
              : JSON.stringify({ login: role, password }),
        },
      );
      if (!res.ok) throw Error("로그인 정보와 접속 환경을 확인하세요.");
      this.canAdmin = false;
      this.token = (await res.json()).data;
      const [me, schemas] = await Promise.all([
        this.call("session"),
        this.call("custom-fields/STANDARD"),
      ]);
      this.schemas = schemas;
      this.role = me.role;
      this.applyAccess(me);
      this.name = me.name;
      this.dept = me.dept;
      this.loginId = me.login;
      this.local = me.local;
      this.divisions = Object.fromEntries(
        me.divisions.map((d: { code: string; label: string }) => [
          d.code,
          d.label,
        ]),
      );
      let saved = "";
      try {
        saved = localStorage.getItem("mdm.standard." + this.loginId) || "";
      } catch {
        /* session only */
      }
      this.standard = Object.hasOwn(this.divisions, saved) ? saved : "";
    },
    applyAccess(access: {
      canAdmin: boolean;
      canRequest: boolean;
      canReview: boolean;
      canCollect: boolean;
      accessVersion: number;
      requestDivisions: string[];
      reviewDivisions: string[];
      roles: string[];
    }) {
      this.canAdmin = access.canAdmin === true;
      this.canReview = access.canReview === true;
      this.canRequest = access.canRequest === true;
      this.canCollect = access.canCollect === true;
      this.accessVersion = access.accessVersion;
      this.requestDivisions = access.requestDivisions;
      this.reviewDivisions = access.reviewDivisions;
      this.roles = access.roles;
    },
    async refreshAccess() {
      const token = this.token;
      if (!token) return;
      const access = await this.call("session/access");
      if (token !== this.token) return;
      this.applyAccess(access);
    },
    async call(path: string, body?: object, signal?: AbortSignal) {
      const token = this.token;
      const res = await fetch("/api/v1/" + path, {
        signal,
        method: body ? "POST" : "GET",
        headers: {
          Authorization: "Bearer " + this.token,
          ...(body instanceof FormData
            ? {}
            : { "Content-Type": "application/json" }),
        },
        body:
          body instanceof FormData
            ? body
            : body
              ? JSON.stringify(body)
              : undefined,
      });
      if (token !== this.token) throw Error("로그인 계정이 변경되었습니다.");
      if (res.status === 401) {
        this.token = "";
        this.canAdmin = false;
        throw Error("세션이 만료됐습니다. 다시 로그인하세요.");
      }
      if (
        res.ok &&
        (path.startsWith("export/") || path.startsWith("bulk-apply/template?") || /^posts\/\d+\/file$/.test(path))
      )
        return res.blob();
      if (res.status === 413) throw Error("첨부파일은 최대 10MB입니다.");
      const result = await res.json();
      if (!res.ok) throw Error(result.message || "요청을 처리할 수 없습니다.");
      return result.data;
    },
  },
});
