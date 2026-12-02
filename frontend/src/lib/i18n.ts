/*
 * Client side translations. The server renders the strings the scripts need
 * into <script type="application/json" id="i18n">, so there is exactly one
 * source of truth (the Spring message bundles).
 */
let messages: Record<string, string> | null = null;

function load(): Record<string, string> {
  if (messages) {
    return messages;
  }

  const element = document.getElementById('i18n');

  try {
    messages = element?.textContent ? JSON.parse(element.textContent) : {};
  } catch {
    messages = {};
  }

  return messages!;
}

export function t(key: string, ...args: Array<string | number>): string {
  const template = load()[key] ?? key;
  return template.replace(/\{(\d+)}/g, (_, index: string) => String(args[Number(index)] ?? ''));
}

export function locale(): string {
  return document.documentElement.lang || 'en';
}

export function formatBytes(bytes: number): string {
  if (bytes < 1024) {
    return `${bytes} B`;
  }

  const units = ['KB', 'MB', 'GB', 'TB'];
  let value = bytes / 1024;
  let unit = 0;

  while (value >= 1024 && unit < units.length - 1) {
    value /= 1024;
    unit++;
  }

  return `${value.toLocaleString(locale(), { maximumFractionDigits: value < 10 ? 1 : 0 })} ${units[unit]}`;
}

export function formatDate(iso: string | number | Date): string {
  return new Date(iso).toLocaleString(locale(), { dateStyle: 'medium', timeStyle: 'short' });
}

export function relativeTime(iso: string | number | Date): string {
  const target = new Date(iso).getTime();
  const seconds = Math.round((target - Date.now()) / 1000);
  const formatter = new Intl.RelativeTimeFormat(locale(), { numeric: 'auto' });
  const abs = Math.abs(seconds);

  if (abs < 60) return formatter.format(seconds, 'second');
  if (abs < 3600) return formatter.format(Math.round(seconds / 60), 'minute');
  if (abs < 86400) return formatter.format(Math.round(seconds / 3600), 'hour');
  return formatter.format(Math.round(seconds / 86400), 'day');
}
