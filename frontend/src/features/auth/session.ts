import { defineStore } from "pinia";
import { api } from "../../shared/api/client";
export interface Profile {
  id: number;
  username: string;
  email: string;
}
export const useSession = defineStore("session", {
  state: () => ({ user: null as Profile | null, checked: false }),
  actions: {
    async init() {
      if (!this.checked) {
        this.user = await api<Profile>("/users/me");
        this.checked = true;
      }
    },
    async login(login: string, password: string) {
      this.user = await api<Profile>("/auth/login", "post", {
        login,
        password,
      });
      this.checked = true;
      this.notify();
    },
    clear() {
      this.user = null;
      this.checked = true;
    },
    notify() {
      localStorage.setItem("kb-session", crypto.randomUUID());
    },
    async logout(all = false) {
      await api(all ? "/auth/logout-all" : "/auth/logout", "post");
      this.clear();
      this.notify();
    },
  },
});
