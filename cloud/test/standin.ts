// A stand-in for Google's sign-in and Firebase Cloud Messaging, for tests and the service on this computer
// (dev-server.mjs). Nothing goes to Google. It checks what the real one checks (the signed key, the access token)
// and writes down every wake-up, so that tests can see when a phone was woken and with what.
import { createVerify, generateKeyPairSync } from "node:crypto";

export const STANDIN_TOKEN_URI = "https://oauth2.standin.test/token";

export interface Wake { address: string; body: any; at: number }

export function standInGoogle() {
  const { privateKey, publicKey } = generateKeyPairSync("rsa", { modulusLength: 2048 });
  const g = {
    /** The service account key file, as the Firebase console gives it (FCM_KEY). */
    key: JSON.stringify({
      type: "service_account", project_id: "standin-project", private_key_id: "1",
      private_key: privateKey.export({ type: "pkcs8", format: "pem" }), client_email: "wake@standin-project.iam.gserviceaccount.com",
      token_uri: STANDIN_TOKEN_URI,
    }),
    /** Every message Google was asked to deliver (validate_only ones are in `checks`). */
    wakes: [] as Wake[],
    checks: [] as string[],
    tokens: 0,
    /** Addresses Google no longer knows. */
    dead: new Set<string>(),
    down: false,
    refuseKey: false,
    /** The place where Google gives access tokens does not answer. */
    signInDown: false,
    /** What Google says to the next wake-ups instead of delivering them, one after the other. */
    answers: [] as { status: number; body?: unknown }[],
    /** So long Google takes to answer (ms). */
    slow: 0,
    onWake: (_w: Wake): void => undefined,
    async outbound(req: Request): Promise<Response> {
      const url = new URL(req.url);
      if (g.slow > 0) await new Promise((r) => setTimeout(r, g.slow));
      if (url.origin === new URL(STANDIN_TOKEN_URI).origin && g.signInDown) return new Response("unavailable", { status: 503 });
      if (url.origin === new URL(STANDIN_TOKEN_URI).origin) {
        const form = new URLSearchParams(await req.text());
        const [h, c, s] = (form.get("assertion") ?? "").split(".");
        const v = createVerify("RSA-SHA256");
        v.update(`${h}.${c}`);
        const claims = JSON.parse(Buffer.from(c ?? "", "base64url").toString() || "{}");
        const good = !g.refuseKey && v.verify(publicKey, Buffer.from(s ?? "", "base64url")) && claims.aud === STANDIN_TOKEN_URI
          && claims.scope === "https://www.googleapis.com/auth/firebase.messaging" && form.get("grant_type") === "urn:ietf:params:oauth:grant-type:jwt-bearer";
        if (!good) return Response.json({ error: "invalid_grant" }, { status: 400 });
        g.tokens++;
        return Response.json({ access_token: "standin-access", expires_in: 3600, token_type: "Bearer" });
      }
      if (url.hostname === "fcm.googleapis.com") {
        if (g.down) return new Response("unavailable", { status: 503 });
        const said = g.answers.shift();
        if (said) return Response.json(said.body ?? {}, { status: said.status });
        if (req.headers.get("authorization") !== "Bearer standin-access") return Response.json({ error: { status: "UNAUTHENTICATED" } }, { status: 401 });
        if (url.pathname !== "/v1/projects/standin-project/messages:send") return Response.json({ error: { status: "NOT_FOUND" } }, { status: 404 });
        const body = (await req.json()) as any;
        const address: string = body?.message?.token ?? "";
        if (g.dead.has(address) || address.startsWith("dead")) {
          return Response.json({ error: { status: "NOT_FOUND", details: [{ errorCode: "UNREGISTERED" }] } }, { status: 404 });
        }
        if (body.validate_only) g.checks.push(address);
        else {
          const w = { address, body, at: Date.now() };
          g.wakes.push(w);
          g.onWake(w);
        }
        return Response.json({ name: "projects/standin-project/messages/1" });
      }
      return fetch(req);
    },
  };
  return g;
}
