/**
 * Dash bridge: results for commands another app (Dash/Muse) handed Ultron as a
 * ultron://command?id=… link, reported back as Android notifications Dash can
 * read from the paired phone (CommandPlugin.report -> DashReport.kt).
 * Only deep-link-originated requests report; typed/voice requests never do.
 */
import { invoke } from '@tauri-apps/api/core';

export type DashStatus = 'received' | 'running' | 'done' | 'error' | 'blocked' | 'needs_user';
export const DASH_TERMINAL: DashStatus[] = ['done', 'error', 'blocked', 'needs_user'];

/** Ids Dash may use: short, safe in a notification title. Anything else is dropped. */
export const cleanDashId = (id: string | undefined | null): string =>
  (id ?? '').replace(/[^A-Za-z0-9._-]/g, '').slice(0, 64);

/**
 * What may leave the phone in a result: no card numbers, no one-time codes,
 * PINs or passwords (same rule as PilotRules.redact), no API keys, capped.
 */
export function redactDash(text: string, cap = 1800): string {
  let t = (text ?? '').replace(/\s+/g, ' ').trim();
  t = t.replace(/\b(?:sk-[A-Za-z0-9_-]{8,}|nvapi-\S+|AIza\S+|AQ\.\S+|Bearer\s+\S+)/g, '[hidden]');
  t = t.replace(/\b\d(?:[ -]?\d){12,18}\b/g, '[hidden]'); // card numbers
  if (/\b(otp|code|pin|passcode|password|cvv|verification)\b/i.test(t))
    t = t.replace(/\d(?:[ -]?\d){2,9}/g, '[hidden]');
  return t.length > cap ? `${t.slice(0, cap - 1)}…` : t;
}

/** The machine-readable line Dash polls for, in the notification title and body. */
export const dashMarker = (id: string, status: DashStatus) => `ULTRON_DASH_RESULT id=${cleanDashId(id)} status=${status}`;
export const dashBody = (id: string, status: DashStatus, detail: string) =>
  `${dashMarker(id, status)} ${redactDash(detail)}`.trim();

export type DashReportResult = { posted: boolean; permission: boolean };

/** Post one status. Never throws: a failed report must not break the command itself. */
export const reportDash = (id: string, status: DashStatus, detail: string): Promise<DashReportResult> =>
  invoke<DashReportResult>('plugin:ultroncommand|report', { id: cleanDashId(id), status, detail: redactDash(detail) }).then(
    (r) => ({ posted: !!r.posted, permission: !!r.permission }),
    () => ({ posted: false, permission: false }),
  );

/**
 * One deep-link request's reporter: lifecycle statuses go out as they happen,
 * exactly one terminal status ever does. `warn` is called once if Android
 * notifications are off, so the limitation is visible in Ultron itself.
 */
export class DashReporter {
  finished = false;
  private warned = false;
  constructor(
    readonly id: string,
    private warn: (message: string) => void = () => {},
    private send: typeof reportDash = reportDash,
  ) {}
  private post(status: DashStatus, detail: string) {
    if (!this.id) return;
    void this.send(this.id, status, detail).then((r) => {
      if (!r.posted && !this.warned) {
        this.warned = true;
        this.warn(
          r.permission
            ? 'Dash asked for a result, but Android would not post it. Check Ultron’s notification settings so Dash can see results.'
            : 'Dash asked for a result, but notifications are off for Ultron. Allow notifications for Ultron so Dash can see results.',
        );
      }
    });
  }
  running(detail = 'Working on it.') {
    if (!this.finished) this.post('running', detail);
  }
  finish(status: Exclude<DashStatus, 'received' | 'running'>, detail: string) {
    if (this.finished) return;
    this.finished = true;
    this.post(status, detail);
  }
}

/** Pilot's final words -> the status Dash should act on. */
export function pilotStatus(said: string): Exclude<DashStatus, 'received' | 'running'> {
  if (/needs an AI key|switched off|already driving|press STOP/i.test(said)) return 'needs_user';
  if (/stay out of money|can't see this screen|keeps it private|do this part yourself|open .* yourself/i.test(said)) return 'blocked';
  if (/didn't do it|you stopped me|pressed STOP|volume down twice|phone locked|android stopped me|switched off\./i.test(said)) return 'blocked';
  if (/couldn't|could not|hit a problem|isn't showing me|no app called|there is no app|stopped after|none of my AIs|error \d|limit is used up|key wasn't accepted/i.test(said)) return 'error';
  return 'done';
}
