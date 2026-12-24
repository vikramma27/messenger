// What the service writes to its log: a fixed kind of event and the kind of error, never what a person sent.
// An error's text can quote input (a name, a number, a key, an address), so it is cut down to its shape first.

const KIND = /^[a-z][a-z ]{1,40}$/;
const DETAIL = /^[a-z0-9 /{}_.-]{1,60}$/;
const MAX = 120;

/** Removes from an error text everything that could be a person's data; what remains says what went wrong. */
export function scrub(text: string): string {
  return text
    .replace(/https?:\/\/\S+/gi, "<address>")
    .replace(/[\w.+-]+@[\w-]+(\.[\w-]+)+/g, "<address>")
    .replace(/\b\d{1,3}(\.\d{1,3}){3}\b/g, "<address>")
    .replace(/\b[0-9a-f]{0,4}(:[0-9a-f]{0,4}){2,7}\b/gi, "<address>")
    .replace(/(["'`]).*?\1/g, "<text>")
    .replace(/[A-Za-z0-9+/_-]{16,}={0,2}/g, "<data>")
    .replace(/\+?\d[\d ()-]{3,}\d/g, "<number>")
    .replace(/\s+/g, " ")
    .trim()
    .slice(0, MAX);
}

/** The kind of an error: the class, the code of our own errors, and the scrubbed text of others. */
export function reason(e: unknown): string {
  if (e === undefined || e === null) return "";
  if (typeof e === "object" && "status" in e && "code" in e && typeof (e as { code: unknown }).code === "string") {
    return `${String((e as { status: unknown }).status)} ${scrub((e as { code: string }).code)}`;
  }
  if (e instanceof Error) return `${e.name}: ${scrub(e.message)}`;
  return typeof e;
}

/** One line in the log. `kind` is a fixed word or two written in the code, such as "upkeep". */
export function fault(kind: string, e?: unknown, detail?: string): void {
  const k = KIND.test(kind) ? kind : "other";
  const d = detail !== undefined && DETAIL.test(detail) ? ` ${detail}` : "";
  console.error(`${k}${d}: ${reason(e)}`);
}
