import { authorizeClient } from "./auth.ts";
import { HttpError, positiveSetting, type Env } from "./env.ts";
import { json } from "./http.ts";
import { payReturnPage } from "./pages.ts";
import { checkReceiver, finishRequest, readRequest, registerRequest } from "./requests.ts";
import { purgeExpired } from "./storage.ts";
import { receiveSepay } from "./webhook.ts";

export function createApp(now: () => number = Date.now) {
  return {
    async fetch(request: Request, env: Env): Promise<Response> {
      try {
        return await route(request, env, now());
      } catch (error) {
        if (error instanceof HttpError) return json({ success: false, error: error.code }, error.status);
        // Messages may contain bound values, so only the kind of failure is logged.
        console.error("unhandled", error instanceof Error ? error.name : "unknown");
        return json({ success: false, error: "internal" }, 500);
      }
    },
    async scheduled(_controller: ScheduledController, env: Env): Promise<void> {
      await purgeExpired(env.DB, now() - positiveSetting(env.RETENTION_DAYS) * 86_400_000);
    },
  };
}

async function route(request: Request, env: Env, now: number): Promise<Response> {
  const { pathname } = new URL(request.url);
  if (pathname === "/health") {
    allow(request, "GET");
    return json({ status: "ok" });
  }
  if (pathname === "/pay/return") {
    allow(request, "GET");
    return payReturnPage();
  }
  if (pathname === "/webhooks/sepay") {
    allow(request, "POST");
    return receiveSepay(request, env, now);
  }
  if (pathname === "/v1/receiver/check") {
    allow(request, "POST");
    await authorizeClient(request, env);
    return checkReceiver(request, env);
  }
  const match = /^\/v1\/(requests|expenses)(?:\/([0-9a-f-]{36})(\/close)?)?$/.exec(pathname);
  if (match) {
    const [, kind, id, close] = match;
    const direction = kind === "requests" ? "in" : "out";
    allow(request, id && !close ? "GET" : "POST");
    await authorizeClient(request, env);
    if (!id) return registerRequest(request, env, direction, now);
    return close ? finishRequest(id, env, direction, now) : readRequest(id, env, direction, now);
  }
  throw new HttpError(404, "not_found");
}

function allow(request: Request, method: string): void {
  if (request.method !== method) throw new HttpError(405, "method_not_allowed");
}

export default createApp();
