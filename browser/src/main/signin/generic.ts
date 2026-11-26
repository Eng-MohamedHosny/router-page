/**
 * The pure half of the generic sign-in (models/generic-form.ts is the half that runs in the page):
 * what identifies a sign-in form (the fingerprint), and what two looks at the page mean after a
 * submit. The page's answers are untrusted data: every field is checked and capped here.
 */
import { createHash } from 'node:crypto';

export interface FieldAttrs {
  name: string;
  id: string;
  placeholder: string;
  autocomplete: string;
}

/** The form as the page describes it. */
export interface FormDescription {
  /** the document that holds the form: its path, or `blank:<name or index chain>` for about:blank */
  framePath: string;
  /** path of `<form action>`, '' without one */
  action: string;
  username: FieldAttrs | null;
  password: FieldAttrs;
  visibleInputs: number;
  submit: { id: string; text: string } | null;
}

/** What is stored for a router after a verified generic sign-in. */
export interface FormFingerprint {
  frame: string;
  action: string;
  username: FieldAttrs | null;
  password: FieldAttrs;
  inputs: number;
  submit: { id: string; textHash: string } | null;
}

export type FormProbe =
  | { verdict: 'ok'; form: FormDescription; /** index chain of the frame, e.g. '0.1' */ chain: string }
  | { verdict: 'captcha' | 'origin' | 'dom' };

/** One look at all same-origin frames. */
export interface PageLook {
  /** a document is still being parsed */
  loading: boolean;
  /** index chain -> that document's performance.timeOrigin: a new value is a new document */
  docs: Record<string, number>;
  /** rendered elements in all frames */
  elements: number;
  /** own text of every visible element that reads like an error, with the index chain of its frame */
  errors: { at: string; text: string }[];
  /** visible password boxes */
  passwords: FieldAttrs[];
}

export interface LookDiff {
  loading: boolean;
  /** the sign-in box is still there AND its frame shows error text that was not there before the submit */
  newError: boolean;
  /** the sign-in password box (same attributes) is visible somewhere */
  password: boolean;
  /** the document that held the form (or the top one) was replaced */
  formReloaded: boolean;
  /** some document was replaced, or the page changed substantially */
  progressed: boolean;
  /** the box is gone, new error text shows and the page is smaller than the login page: not a dashboard */
  errorPage: boolean;
}

const MAX_TEXT = 200;

const record = (v: unknown): v is Record<string, unknown> => typeof v === 'object' && v !== null && !Array.isArray(v);
const text = (v: unknown): v is string => typeof v === 'string' && v.length <= 2000;

function attrs(v: unknown): FieldAttrs | undefined {
  if (!record(v) || !text(v.name) || !text(v.id) || !text(v.placeholder) || !text(v.autocomplete)) return undefined;
  return { name: v.name, id: v.id, placeholder: v.placeholder, autocomplete: v.autocomplete };
}

export function readFormProbe(value: unknown): FormProbe {
  if (!record(value)) return { verdict: 'dom' };
  if (value.verdict === 'captcha' || value.verdict === 'origin') return { verdict: value.verdict };
  const f = value.form;
  if (value.verdict !== 'ok' || !record(f) || !text(value.chain)) return { verdict: 'dom' };
  const password = attrs(f.password);
  const username = f.username === null ? null : attrs(f.username);
  const s = f.submit;
  const submit = s === null ? null : record(s) && text(s.id) && text(s.text) ? { id: s.id, text: s.text } : undefined;
  if (!text(f.framePath) || !text(f.action) || typeof f.visibleInputs !== 'number' || !password || username === undefined || submit === undefined) {
    return { verdict: 'dom' };
  }
  return {
    verdict: 'ok',
    chain: value.chain,
    form: { framePath: f.framePath, action: f.action, username, password, visibleInputs: f.visibleInputs, submit },
  };
}

export function readLook(value: unknown): PageLook | undefined {
  if (!record(value) || !record(value.docs) || typeof value.elements !== 'number') return undefined;
  if (!Array.isArray(value.errors) || !Array.isArray(value.passwords)) return undefined;
  const docs: Record<string, number> = {};
  for (const [chain, at] of Object.entries(value.docs)) if (typeof at === 'number') docs[chain] = at;
  return {
    loading: value.loading === true,
    docs,
    elements: value.elements,
    errors: value.errors.flatMap((e) => (record(e) && text(e.at) && text(e.text) ? [{ at: e.at, text: e.text }] : [])),
    passwords: value.passwords.map(attrs).filter((a): a is FieldAttrs => !!a),
  };
}

/**
 * The same text for equal values whatever the key order (the DevTools protocol does not keep it). The
 * page's submit function carries its own copy of this and compares what it sees with what was probed.
 */
export function canonical(v: unknown): string {
  if (v === null || typeof v !== 'object') return JSON.stringify(v) ?? 'null';
  const o = v as Record<string, unknown>;
  return `{${Object.keys(o)
    .sort()
    .map((k) => `${JSON.stringify(k)}:${canonical(o[k])}`)
    .join(',')}}`;
}

/** The path without query, fragment or `;` parameters (session ids live there). */
export function normalizePath(p: string): string {
  if (p.startsWith('blank:')) return p.slice(0, MAX_TEXT);
  const path = p.split(/[?#]/)[0]!;
  return (
    path
      .split('/')
      .map((segment) => segment.split(';')[0])
      .join('/')
      .replace(/\/{2,}/g, '/')
      .slice(0, MAX_TEXT) || '/'
  );
}

const normalizeText = (t: string) => t.normalize('NFC').replace(/\s+/g, ' ').trim().toLowerCase();
const cap = (a: FieldAttrs): FieldAttrs => ({
  name: a.name.slice(0, MAX_TEXT),
  id: a.id.slice(0, MAX_TEXT),
  placeholder: normalizeText(a.placeholder).slice(0, MAX_TEXT),
  autocomplete: a.autocomplete.slice(0, MAX_TEXT).toLowerCase(),
});

export function fingerprintOf(form: FormDescription): FormFingerprint {
  return {
    frame: normalizePath(form.framePath),
    action: form.action ? normalizePath(form.action) : '',
    username: form.username ? cap(form.username) : null,
    password: cap(form.password),
    inputs: form.visibleInputs,
    submit: form.submit
      ? { id: form.submit.id.slice(0, MAX_TEXT), textHash: createHash('sha256').update(normalizeText(form.submit.text)).digest('hex').slice(0, 16) }
      : null,
  };
}

/** `a` may come from a hand-edited routers.json: anything unexpected is simply "not the same". */
export function sameFingerprint(a: FormFingerprint, b: FormFingerprint): boolean {
  return canonical(a) === canonical(b);
}

const sameField = (a: FieldAttrs, b: FieldAttrs) =>
  a.name === b.name && a.id === b.id && a.placeholder === b.placeholder && a.autocomplete === b.autocomplete;

/** a text in `now` more often than in `before` */
function hasNew(before: string[], now: string[]): boolean {
  const left = new Map<string, number>();
  for (const t of before) left.set(t, (left.get(t) ?? 0) + 1);
  return now.some((t) => {
    const n = left.get(t) ?? 0;
    left.set(t, n - 1);
    return n <= 0;
  });
}

export function compareLooks(before: PageLook, now: PageLook, form: FormDescription, chain: string): LookDiff {
  // Error text speaks about the sign-in only while its password box is still there, and only from the
  // form's own frame. Once the box is gone it is ignored: a status page is full of "0 errors".
  const password = now.passwords.some((p) => sameField(p, form.password));
  const texts = (look: PageLook, at?: string) => look.errors.filter((e) => at === undefined || e.at === at).map((e) => e.text);
  const newError = password && hasNew(texts(before, chain), texts(now, chain));
  // "Invalid password, go back" without a box says nothing certain either way, but it is not success
  const errorPage = !password && now.elements < before.elements && hasNew(texts(before), texts(now));
  const replaced = (key: string) => before.docs[key] !== now.docs[key];
  const reloaded = Object.keys({ ...before.docs, ...now.docs }).some(replaced);
  const substantial = Math.abs(now.elements - before.elements) >= Math.max(10, Math.ceil(before.elements * 0.3));
  return {
    loading: now.loading,
    newError,
    password,
    formReloaded: replaced('0') || replaced(chain),
    progressed: reloaded || substantial,
    errorPage,
  };
}
