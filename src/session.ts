import { defineStore } from "pinia";
import type { Schema } from "./customFields";
export const useSession = defineStore("session", {
  state: () => ({
    token: "",
    role: "",
    local: false,
    canReview: false,
    loginId: "",
    name: "",
    dept: "",
    standard: "",
    divisions: {} as Record<string, string>,
    schemas: {} as Record<string, Schema>,
  }),
  getters: {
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
      this.token = (await res.json()).data;
      const [me,schemas] = await Promise.all([this.call("session"),this.call("custom-fields/STANDARD")]);
      this.schemas=schemas;
      this.role = me.role;
      this.canReview = me.canReview;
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
    async call(path: string, body?: object, signal?: AbortSignal) {
      const res = await fetch("/api/v1/" + path, {
        signal,
        method: body ? "POST" : "GET",
        headers: {
          Authorization: "Bearer " + this.token,
          "Content-Type": "application/json",
        },
        body: body ? JSON.stringify(body) : undefined,
      });
      if (res.status === 401) {
        this.token = "";
        throw Error("세션이 만료됐습니다. 다시 로그인하세요.");
      }
      if (res.ok && path.startsWith("export/")) return res.blob();
      const result = await res.json();
      if (!res.ok) throw Error(result.message || "요청을 처리할 수 없습니다.");
      return result.data;
    },
  },
});
