import { t } from './i18n';

export interface Problem {
  status: number;
  code?: string;
  detail?: string;
}

export class ApiError extends Error {
  constructor(readonly problem: Problem) {
    super(problem.detail ?? t('error.generic'));
  }
}

export async function toProblem(response: Response): Promise<Problem> {
  try {
    const body = await response.json();
    return { status: response.status, code: body.code, detail: body.detail };
  } catch {
    return { status: response.status, detail: t('error.generic') };
  }
}

export async function request(input: string, init: RequestInit = {}): Promise<Response> {
  let response: Response;

  try {
    response = await fetch(input, { credentials: 'same-origin', ...init });
  } catch {
    throw new ApiError({ status: 0, detail: t('error.network') });
  }

  if (!response.ok) {
    throw new ApiError(await toProblem(response));
  }

  return response;
}

/**
 * Downloads a response body as a file without navigating away.
 */
export async function saveResponse(response: Response, fallbackName: string): Promise<void> {
  const blob = await response.blob();
  const disposition = response.headers.get('Content-Disposition') ?? '';
  const match = /filename\*=UTF-8''([^;]+)/i.exec(disposition) ?? /filename="?([^";]+)"?/i.exec(disposition);
  const name = match ? decodeURIComponent(match[1]) : fallbackName;
  const url = URL.createObjectURL(blob);
  const anchor = document.createElement('a');
  anchor.href = url;
  anchor.download = name;
  document.body.append(anchor);
  anchor.click();
  anchor.remove();
  setTimeout(() => URL.revokeObjectURL(url), 10_000);
}

/* ------------------------------------------------------------------ */
/* Uploads remembered by this browser                                  */
/* ------------------------------------------------------------------ */

export interface RecentUpload {
  id: string;
  name: string;
  url: string;
  deleteToken: string;
  expiresAt: string;
  riskLevel: string;
  removedCount: number;
  createdAt: string;
  oneTime: boolean;
  /** SHA-256 of the original file, to spot the same file being picked again. */
  sha256?: string;
  /** The share password this browser set, so the Share dialog can show it again; the server only has a hash. */
  password?: string;
}

const RECENT_KEY = 'spdf:recent';

const BASE62 = '0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz';

/** The 22 character form of a document id used in links (the server reads both forms). */
export function shortId(id: string): string {
  const hex = id.replace(/-/g, '');
  if (!/^[0-9a-f]{32}$/i.test(hex)) return id;
  let value = BigInt(`0x${hex}`);
  let out = '';
  for (let index = 0; index < 22; index++) {
    out = BASE62[Number(value % 62n)] + out;
    value /= 62n;
  }
  return out;
}

/** The viewer address of a document. */
export function viewerPath(id: string): string {
  return `/d/${shortId(id)}`;
}

export function recentUploads(): RecentUpload[] {
  try {
    const items = JSON.parse(localStorage.getItem(RECENT_KEY) ?? '[]') as RecentUpload[];
    const now = Date.now();
    return items.filter((item) => new Date(item.expiresAt).getTime() > now);
  } catch {
    return [];
  }
}

export function rememberUpload(item: RecentUpload): void {
  const items = [item, ...recentUploads().filter((existing) => existing.id !== item.id)].slice(0, 20);

  try {
    localStorage.setItem(RECENT_KEY, JSON.stringify(items));
  } catch {
    /* storage full or disabled */
  }
}

export function forgetUpload(id: string): void {
  try {
    localStorage.setItem(RECENT_KEY, JSON.stringify(recentUploads().filter((item) => item.id !== id)));
  } catch {
    /* ignore */
  }
}

export function findUpload(id: string): RecentUpload | undefined {
  return recentUploads().find((item) => item.id === id);
}
