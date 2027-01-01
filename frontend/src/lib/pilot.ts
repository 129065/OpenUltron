/** Pilot on the phone: PilotService.kt reads the screen and taps; this hands it the request and the AIs to ask. */
import { invoke } from '@tauri-apps/api/core';
import { errorText, pcKeys, routes } from './brain';
import type { PhoneLink } from './phone';

/** old: Android 10 or earlier. off: not allowed yet in Android's Accessibility settings. */
export const pilotState = (): Promise<'old' | 'off' | 'ready'> =>
  invoke<{ state: 'old' | 'off' | 'ready' }>('plugin:ultronpilot|state').then((r) => r.state, () => 'old');
/** Calls [ready] once Android has started Pilot, which can take a moment after the switch (issue #377). Returns how to stop. */
export function whenPilotReady(ready: () => void): () => void {
  let stopped = false;
  const timer = setInterval(() => void pilotState().then((s) => {
    if (s !== 'ready' || stopped) return;
    stop();
    ready();
  }), 1000);
  const stop = () => {
    stopped = true;
    clearInterval(timer);
  };
  return stop;
}
export const allowPilot = () => invoke('plugin:ultronpilot|allow').catch(() => undefined);

/** The clouds that may drive, in your order. Gemma is too slow for it, so it never does. */
export const pilotRoutes = (link: PhoneLink, pc = pcKeys()) =>
  routes(link, pc, [], null, false, { temperature: 0, max_tokens: 400 }, true).flatMap((r) =>
    'url' in r ? [{ url: r.url, key: r.key, body: JSON.stringify(r.body) }] : [],
  );

export type PilotResult = { said: string; pkg: string; screen: string; status: string };
const result = (r: Partial<PilotResult>): PilotResult => ({ said: r.said ?? '', pkg: r.pkg ?? '', screen: r.screen ?? '', status: r.status ?? '' });

/** Does the request; resolves to what Ultron says, where it ended up, and the final screen. */
export async function fly(request: string, link: PhoneLink, signal: AbortSignal): Promise<PilotResult> {
  const ways = pilotRoutes(link);
  if (!ways.length) return result({ said: 'Pilot needs an AI key. Add a free one in Settings.', status: 'needs_user' });
  const halt = () => void invoke('plugin:ultronpilot|halt').catch(() => undefined);
  signal.addEventListener('abort', halt);
  try {
    return result(await invoke<Partial<PilotResult>>('plugin:ultronpilot|fly', { request, routes: ways }));
  } catch (e) {
    return result({ said: errorText(e) === 'off' ? 'Pilot is switched off in Android’s Accessibility settings.' : 'Pilot couldn’t start. Check your AI key in Settings.', status: 'needs_user' });
  } finally {
    signal.removeEventListener('abort', halt);
  }
}

/**
 * Dash eyes-and-hands session (PilotService): one app, bounded minutes, one
 * step at a time, each answer carrying the redacted screen Dash decides from.
 * Risky taps still ask Martin on Ultron's bar; blocked apps are never read.
 */
export async function dashSession(action: string, id: string, app = '', minutes = 60): Promise<PilotResult> {
  try {
    return result(await invoke<Partial<PilotResult>>('plugin:ultronpilot|session', { id, action, app, minutes, text: '' }));
  } catch (e) {
    return result({ said: errorText(e) === 'off' ? 'Pilot is switched off in Android’s Accessibility settings.' : 'Pilot couldn’t start the Dash session.', status: 'needs_user' });
  }
}
export async function dashStep(text: string): Promise<PilotResult> {
  try {
    return result(await invoke<Partial<PilotResult>>('plugin:ultronpilot|step', { id: '', action: '', app: '', minutes: 0, text }));
  } catch (e) {
    return result({ said: errorText(e) === 'off' ? 'Pilot is switched off in Android’s Accessibility settings.' : 'Pilot couldn’t do that step.', status: 'needs_user' });
  }
}
