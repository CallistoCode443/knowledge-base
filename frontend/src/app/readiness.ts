export async function isReady(): Promise<boolean> {
  try {
    const response = await fetch("/api/v1/health/readiness", {
      cache: "no-store",
      signal: AbortSignal.timeout(5000),
    });
    return response.ok && (await response.json()).status === "UP";
  } catch {
    return false;
  }
}
