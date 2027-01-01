import { expect, it, vi } from 'vitest';

vi.mock('@tauri-apps/api/core', () => ({ invoke: async () => ({ posted: true, permission: true }) }));

import { cleanDashId, dashBody, dashMarker, DashReporter, pilotStatus, redactDash } from './dashBridge';

it('keeps only safe request ids', () => {
  expect(cleanDashId('alarm-2027_01.01')).toBe('alarm-2027_01.01');
  expect(cleanDashId('a b/c?d=e')).toBe('abcde');
  expect(cleanDashId(undefined)).toBe('');
  expect(cleanDashId('x'.repeat(100))).toHaveLength(64);
});

it('formats a stable machine-readable marker', () => {
  expect(dashMarker('req-1', 'done')).toBe('ULTRON_DASH_RESULT id=req-1 status=done');
  expect(dashBody('req-1', 'error', 'Error 400: bad model')).toBe(
    'ULTRON_DASH_RESULT id=req-1 status=error Error 400: bad model',
  );
});

it('redacts cards, codes and keys, and caps length', () => {
  expect(redactDash('card 4242 4242 4242 4242 ok')).not.toContain('4242');
  expect(redactDash('your code is 123456')).not.toContain('123456');
  expect(redactDash('key sk-or-v1-abcdefghijklmnop refused')).not.toContain('sk-or');
  expect(redactDash('alarm set for 8:00 AM')).toContain('8:00');
  expect(redactDash('x'.repeat(3000))).toHaveLength(1800);
});

it('reports running once and exactly one terminal status', async () => {
  const sent: string[] = [];
  const r = new DashReporter('req-2', () => {}, async (_id, status) => (sent.push(status), { posted: true, permission: true }));
  r.running();
  r.finish('done', 'Alarm set.');
  r.finish('error', 'late duplicate');
  r.running();
  expect(sent).toEqual(['running', 'done']);
});

it('warns once in Ultron when notifications are off', async () => {
  const warn = vi.fn();
  const r = new DashReporter('req-3', warn, async () => ({ posted: false, permission: false }));
  r.running();
  r.finish('done', 'done');
  await vi.waitFor(() => expect(warn).toHaveBeenCalledTimes(1));
  expect(warn.mock.calls[0][0]).toMatch(/Allow notifications/);
});

it('classifies Pilot outcomes for Dash', () => {
  expect(pilotStatus('Alarm set.')).toBe('done');
  expect(pilotStatus('Pilot needs an AI key. Add a free one in Settings.')).toBe('needs_user');
  expect(pilotStatus('I stay out of money, password and permission screens.')).toBe('blocked');
  expect(pilotStatus("I couldn't work out what to do next, so I stopped.")).toBe('error');
  expect(pilotStatus("None of my AIs answered (error 400: model x). Try again in a moment.")).toBe('error');
});
