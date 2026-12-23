// Errors the client may see: {"error": code, "detail": ...} with a fitting HTTP status.

export class Fail extends Error {
  readonly status: number;
  readonly code: string;
  readonly detail: unknown;
  constructor(status: number, code: string, detail?: unknown) {
    super(code);
    this.status = status;
    this.code = code;
    this.detail = detail;
  }
}

export const bad = (code: string): Fail => new Fail(400, code);
export const conflict = (code: string): Fail => new Fail(409, code);
export const errLimited = (): Fail => new Fail(429, "rate_limited");
export const errAuth = (): Fail => new Fail(403, "auth_failed");
export const errNoToken = (): Fail => new Fail(401, "unauthorized");
export const errNotFound = (): Fail => new Fail(404, "not_found");
export const errTaken = (): Fail => new Fail(409, "handle_taken");
export const errTooMany = (): Fail => new Fail(409, "too_many_devices");
export const errInvite = (): Fail => new Fail(403, "invite_invalid");
export const errFull = (): Fail => new Fail(507, "quota_exceeded");
export const errTooLarge = (): Fail => new Fail(413, "too_large");

export function failBody(f: Fail): string {
  const out: Record<string, unknown> = { error: f.code };
  if (f.detail !== undefined && f.detail !== null) out.detail = f.detail;
  return JSON.stringify(out);
}
