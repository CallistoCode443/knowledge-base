import { afterEach, expect, it, vi } from "vitest";
import { isReady } from "./readiness";
afterEach(() => {
  vi.unstubAllGlobals();
});
it.each([
  [200, "UP", true],
  [503, "DOWN", false],
  [200, "DOWN", false],
] as const)("проверяет ответ %i %s", async (status, state, expected) => {
  vi.stubGlobal(
    "fetch",
    vi.fn().mockResolvedValue(Response.json({ status: state }, { status })),
  );
  expect(await isReady()).toBe(expected);
});
it("показывает недоступность при обрыве связи", async () => {
  vi.stubGlobal("fetch", vi.fn().mockRejectedValue(new Error()));
  expect(await isReady()).toBe(false);
});
