import { afterEach, expect, it, vi } from "vitest";
import { api, http, onExpired } from "./client";
import { createPinia, setActivePinia } from "pinia";
import { useSession } from "../../features/auth/session";
const original = http.defaults.adapter;
const unauthorized = { isAxiosError: true, response: { status: 401 } };
afterEach(() => {
  http.defaults.adapter = original;
  onExpired(() => {});
  vi.unstubAllGlobals();
});
it("объединяет параллельные 401 и повторяет запросы после refresh", async () => {
  let refreshed = 0;
  http.defaults.adapter = async (config) => {
    let data: unknown = config.url;
    if (config.url === "/auth/csrf")
      data = { headerName: "X-Test", token: "token" };
    else if (config.url === "/auth/refresh") {
      expect(config.headers["X-Test"]).toBe("token");
      refreshed++;
    } else if (!refreshed) throw unauthorized;
    return { config, status: 200, statusText: "OK", headers: {}, data };
  };
  expect(await Promise.all([api("/a"), api("/b")])).toEqual(["/a", "/b"]);
  expect(refreshed).toBe(1);
});
it("при отказе refresh сбрасывает сессию без цикла", async () => {
  const expired = vi.fn();
  onExpired(expired);
  const urls: string[] = [];
  http.defaults.adapter = async (config) => {
    urls.push(config.url!);
    if (config.url === "/auth/csrf")
      return {
        config,
        status: 200,
        statusText: "OK",
        headers: {},
        data: { headerName: "X-Test", token: "test" },
      };
    throw unauthorized;
  };
  await expect(api("/documents")).rejects.toBe(unauthorized);
  expect(urls).toEqual([
    "/documents",
    "/users/me",
    "/auth/csrf",
    "/auth/refresh",
  ]);
  expect(expired).toHaveBeenCalledOnce();
});
it("не повторяет login и очищает профиль при выходе", async () => {
  setActivePinia(createPinia());
  vi.stubGlobal("localStorage", { setItem: vi.fn() });
  const session = useSession();
  const urls: string[] = [];
  http.defaults.adapter = async (config) => {
    urls.push(config.url!);
    if (config.url === "/auth/login") throw unauthorized;
    return {
      config,
      status: 200,
      statusText: "OK",
      headers: {},
      data: { headerName: "X-Test", token: "test" },
    };
  };
  await expect(session.login("alice", "bad")).rejects.toBe(unauthorized);
  session.user = { id: 1, username: "Alice", email: "alice@example.com" };
  await session.logout();
  expect(session.user).toBeNull();
  expect(urls).toEqual([
    "/auth/csrf",
    "/auth/login",
    "/auth/csrf",
    "/auth/logout",
  ]);
});
