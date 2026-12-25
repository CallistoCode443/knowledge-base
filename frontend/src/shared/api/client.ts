import axios, { type AxiosRequestConfig } from "axios";
export const http = axios.create({ baseURL: "/api/v1", timeout: 20000 });
let refreshing: Promise<void> | undefined;
let version = 0;
let expired = () => {};
export function onExpired(handler: () => void) {
  expired = handler;
}
export function message(e: unknown) {
  if (!axios.isAxiosError(e)) return "Не удалось выполнить запрос.";
  if (e.response?.status === 413) return "Размер документа превышает 5 МБ.";
  return e.response?.data?.detail || "Сервис недоступен. Повторите попытку.";
}
async function send<T>(config: AxiosRequestConfig) {
  if (config.method && config.method.toLowerCase() !== "get") {
    // Keep the CSRF request and the corresponding write together across tabs.
    const write = async () => {
      const { data } = await http.get("/auth/csrf");
      return (
        await http.request<T>({
          ...config,
          headers: { ...config.headers, [data.headerName]: data.token },
        })
      ).data;
    };
    return globalThis.navigator?.locks
      ? navigator.locks.request("kb-write", write)
      : write();
  }
  return (await http.request<T>(config)).data;
}
async function renew() {
  const rotate = async () => {
    // A different tab may already have rotated the shared cookies.
    try {
      await http.get("/users/me");
      return;
    } catch (e) {
      if (!unauthorized(e)) throw e;
    }
    await send({ url: "/auth/refresh", method: "post" });
  };
  if (globalThis.navigator?.locks)
    await navigator.locks.request("kb-refresh", rotate);
  else await rotate();
  version++;
}
function unauthorized(e: unknown) {
  return axios.isAxiosError(e) && e.response?.status === 401;
}
export async function api<T = void>(
  url: string,
  method = "get",
  data?: unknown,
  options: AxiosRequestConfig = {},
): Promise<T> {
  const config = { url, method, data, ...options };
  const initial = version;
  try {
    return await send<T>(config);
  } catch (e) {
    if (
      !unauthorized(e) ||
      [
        "/auth/login",
        "/auth/register",
        "/auth/refresh",
        "/auth/logout",
      ].includes(url)
    )
      throw e;
    try {
      if (initial === version)
        await (refreshing ??= renew().finally(() => {
          refreshing = undefined;
        }));
      return await send<T>(config);
    } catch (error) {
      if (unauthorized(error)) expired();
      throw error;
    }
  }
}
