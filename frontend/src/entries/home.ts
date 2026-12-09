import '../styles/app.css';
import { initCommon, toast, confirmDialog } from '../lib/ui';
import { formatBytes, locale, relativeTime, t } from '../lib/i18n';
import { forgetUpload, recentUploads, rememberUpload, request, viewerPath, ApiError } from '../lib/api';
import { renderIcons } from '../lib/icons';
import { initShareDialog } from '../lib/share';

initCommon();

interface UploadResponse {
  id: string;
  url: string;
  deleteToken: string;
  expiresAt: string;
  oneTime: boolean;
  riskLevel: string;
  removedCount: number;
}

const form = document.querySelector<HTMLFormElement>('#upload-form');
const dropzone = document.querySelector<HTMLElement>('#dropzone');
const fileInput = document.querySelector<HTMLInputElement>('#file-input');
const selected = document.querySelector<HTMLElement>('#selected-file');
const progressBox = document.querySelector<HTMLElement>('#upload-progress');
const errorBox = document.querySelector<HTMLElement>('#upload-error');

let file: File | null = null;
let fileHash: string | null = null;
let idempotencyKey: string | null = null;
let busy = false;
let pending: XMLHttpRequest | null = null;

const maxBytes = Number(form?.dataset.maxBytes ?? 0);
const maxMb = form?.dataset.maxMb ?? '';

async function sha256(blob: Blob): Promise<string | null> {
  if (!crypto.subtle) return null;

  try {
    const digest = await crypto.subtle.digest('SHA-256', await blob.arrayBuffer());
    return Array.from(new Uint8Array(digest), (byte) => byte.toString(16).padStart(2, '0')).join('');
  } catch {
    return null;
  }
}

async function setFile(candidate: File | null): Promise<void> {
  if (busy) return;
  hideError();

  if (!candidate) {
    return;
  }

  const looksPdf = candidate.type === 'application/pdf' || candidate.name.toLowerCase().endsWith('.pdf');

  if (!looksPdf) {
    showError(t('upload.only-pdf'));
    return;
  }

  if (maxBytes && candidate.size > maxBytes) {
    showError(t('upload.too-large', maxMb));
    return;
  }

  // The same file again: it is already sanitized, point to the existing copy instead.
  const hash = await sha256(candidate);
  const existing = hash ? recentUploads().find((item) => item.sha256 === hash) : undefined;

  if (existing) {
    clearFile();
    toast(t('upload.duplicate'), 'copy', 'error');
    showError(t('upload.duplicate-detail', existing.name), {
      href: existing.oneTime ? existing.url : viewerPath(existing.id),
      label: t('upload.duplicate-open'),
    });
    return;
  }

  file = candidate;
  fileHash = hash;
  idempotencyKey = crypto.randomUUID();

  if (selected) {
    selected.hidden = false;
    selected.querySelector('[data-name]')!.textContent = candidate.name;
    selected.querySelector('[data-size]')!.textContent = formatBytes(candidate.size);
  }

  dropzone?.classList.add('has-file');

  // No extra button: a picked or dropped PDF goes straight to the viewer.
  upload();
}

function clearFile(): void {
  pending?.abort();
  file = null;
  fileHash = null;
  idempotencyKey = null;
  if (fileInput) fileInput.value = '';
  if (selected) selected.hidden = true;
  dropzone?.classList.remove('has-file');
}

function showError(message: string, action?: { href: string; label: string }): void {
  if (!errorBox) return;
  errorBox.hidden = false;
  errorBox.querySelector('[data-message]')!.textContent = message;
  const link = errorBox.querySelector<HTMLAnchorElement>('[data-action]');

  if (link) {
    link.hidden = !action;
    if (action) {
      link.href = action.href;
      link.textContent = action.label;
    }
  }
}

function hideError(): void {
  if (errorBox) errorBox.hidden = true;
}

function setStage(stage: 'idle' | 'uploading' | 'processing', percent = 0): void {
  if (!progressBox) return;
  progressBox.hidden = stage === 'idle';
  form?.classList.toggle('is-busy', stage !== 'idle');

  const bar = progressBox.querySelector<HTMLElement>('[data-bar]')!;
  const label = progressBox.querySelector<HTMLElement>('[data-label]')!;
  const value = progressBox.querySelector<HTMLElement>('[data-percent]')!;

  if (stage === 'uploading') {
    bar.classList.remove('animate-pulse');
    bar.style.width = `${Math.max(3, percent)}%`;
    label.textContent = t('upload.stage.uploading');
    value.textContent = `${Math.round(percent)}%`;
  } else if (stage === 'processing') {
    bar.style.width = '100%';
    bar.classList.add('animate-pulse');
    label.textContent = t('upload.stage.processing');
    value.textContent = '';
  }
}

function upload(): void {
  if (!file || !form || busy) return;

  busy = true;
  hideError();

  const data = new FormData();
  // Share settings (lifetime, password, one-time) are chosen later, from the viewer's Share dialog.
  data.append('file', file);

  const xhr = new XMLHttpRequest();
  pending = xhr;
  xhr.open('POST', '/api/v1/documents');
  xhr.setRequestHeader('Idempotency-Key', idempotencyKey ?? crypto.randomUUID());
  xhr.setRequestHeader('Accept', 'application/json');
  xhr.responseType = 'json';

  xhr.upload.addEventListener('progress', (event) => {
    if (event.lengthComputable) {
      const percent = (event.loaded / event.total) * 100;
      setStage(percent >= 99.5 ? 'processing' : 'uploading', percent);
    }
  });
  xhr.upload.addEventListener('load', () => setStage('processing'));

  xhr.addEventListener('loadend', () => {
    pending = null;
  });

  xhr.addEventListener('abort', () => {
    busy = false;
    setStage('idle');
  });

  xhr.addEventListener('load', () => {
    busy = false;
    // Finished: clearFile() below must not abort it, which would wipe the response and its message.
    pending = null;

    if (xhr.status === 201 || xhr.status === 200) {
      const body = xhr.response as UploadResponse;
      rememberUpload({
        id: body.id,
        name: file!.name,
        url: body.url,
        deleteToken: body.deleteToken,
        expiresAt: body.expiresAt,
        riskLevel: body.riskLevel,
        removedCount: body.removedCount,
        createdAt: new Date().toISOString(),
        oneTime: body.oneTime,
        sha256: fileHash ?? undefined,
      });

      window.location.href = viewerPath(body.id);
      return;
    }

    const problem = xhr.response as { detail?: string; code?: string } | null;
    setStage('idle');
    clearFile();

    // A different key next time: the server did not store failed attempts, but a
    // rejected file (e.g. not a PDF) should not be retried with the same key anyway.
    if (xhr.status < 500 && xhr.status !== 409) {
      idempotencyKey = crypto.randomUUID();
    }

    showError(problem?.detail ?? t('error.generic'));
  });

  xhr.addEventListener('error', () => {
    busy = false;
    setStage('idle');
    clearFile();
    showError(t('error.network'));
  });

  setStage('uploading', 0);
  xhr.send(data);
}

/* ------------------------------------------------------------------ */
/* Drag and drop, paste                                                */
/* ------------------------------------------------------------------ */

if (dropzone && fileInput) {
  dropzone.addEventListener('click', (event) => {
    if ((event.target as Element).closest('button, a, input, select, label')) return;
    fileInput.click();
  });

  dropzone.addEventListener('keydown', (event) => {
    if (event.key === 'Enter' || event.key === ' ') {
      event.preventDefault();
      fileInput.click();
    }
  });

  fileInput.addEventListener('change', () => {
    const picked = fileInput.files?.[0] ?? null;
    // Reset so that picking the same file again still fires a change event.
    fileInput.value = '';
    void setFile(picked);
  });

  let depth = 0;

  document.addEventListener('dragenter', (event) => {
    if (!event.dataTransfer?.types.includes('Files')) return;
    depth++;
    dropzone.classList.add('is-dragging');
  });

  document.addEventListener('dragleave', () => {
    depth = Math.max(0, depth - 1);
    if (depth === 0) dropzone.classList.remove('is-dragging');
  });

  document.addEventListener('dragover', (event) => event.preventDefault());

  document.addEventListener('drop', (event) => {
    event.preventDefault();
    depth = 0;
    dropzone.classList.remove('is-dragging');
    const dropped = event.dataTransfer?.files?.[0];
    if (dropped) void setFile(dropped);
  });

  document.addEventListener('paste', (event) => {
    const pasted = Array.from(event.clipboardData?.files ?? []).find((item) => item.type === 'application/pdf');

    if (pasted) {
      void setFile(pasted);
      toast(t('upload.pasted'), 'paperclip');
    }
  });
}

document.querySelector('#clear-file')?.addEventListener('click', (event) => {
  event.stopPropagation();
  clearFile();
});

form?.addEventListener('submit', (event) => {
  event.preventDefault();
  upload();
});

// Coming back with the browser's back button restores the page from cache: start clean.
window.addEventListener('pageshow', (event) => {
  if (event.persisted) {
    busy = false;
    setStage('idle');
    clearFile();
  }
});


/* ------------------------------------------------------------------ */
/* Uploads from this browser                                           */
/* ------------------------------------------------------------------ */

function renderRecent(): void {
  const section = document.querySelector<HTMLElement>('#recent');
  const list = document.querySelector<HTMLElement>('#recent-list');
  const template = document.querySelector<HTMLTemplateElement>('#recent-item');

  if (!section || !list || !template) return;

  const items = recentUploads();
  section.hidden = items.length === 0;
  list.replaceChildren();

  for (const item of items) {
    const node = template.content.firstElementChild!.cloneNode(true) as HTMLElement;
    const link = node.querySelector<HTMLAnchorElement>('[data-link]')!;
    link.href = item.oneTime ? item.url : viewerPath(item.id);
    link.textContent = item.name;
    const expires = node.querySelector<HTMLElement>('[data-expires]')!;
    expires.textContent = t('recent.expires', relativeTime(item.expiresAt));
    // The exact moment on hover.
    expires.parentElement!.title = new Intl.DateTimeFormat(locale(), { dateStyle: 'long', timeStyle: 'short' })
      .format(new Date(item.expiresAt));
    node.querySelector<HTMLElement>('[data-onetime]')!.hidden = !item.oneTime;

    // How much of the link's lifetime is left.
    const start = Date.parse(item.createdAt);
    const end = Date.parse(item.expiresAt);
    const left = end > start ? Math.min(1, Math.max(0, (end - Date.now()) / (end - start))) : 0;
    const life = node.querySelector<HTMLElement>('[data-life]')!;
    life.style.width = `${Math.max(2, left * 100)}%`;
    if (left < 0.15) life.classList.replace('bg-brand-500', 'bg-amber-500');

    const chip = node.querySelector<HTMLElement>('[data-risk]')!;
    chip.textContent = t(`risk.${item.riskLevel.toLowerCase()}`);
    chip.className = `chip chip-${item.riskLevel.toLowerCase()}`;

    node.querySelector('[data-share]')!.addEventListener('click', () => void openShare({ id: item.id, name: item.name, url: item.url }));
    node.querySelector('[data-delete]')!.addEventListener('click', async (event) => {
      if (!(await confirmDialog(t('recent.delete-confirm', item.name), true, event.currentTarget as Element))) return;

      try {
        await request(`/api/v1/documents/${item.id}`, {
          method: 'DELETE',
          headers: { 'X-Delete-Token': item.deleteToken, 'Idempotency-Key': `del-${item.id}` },
        });
      } catch (error) {
        const problem = error instanceof ApiError ? error.problem : null;

        // Already gone on the server: forgetting it here is all that is left to do.
        if (!problem || (problem.status !== 410 && problem.status !== 404)) {
          toast(problem?.detail ?? t('error.generic'), 'circle-x', 'error');
          return;
        }
      }

      forgetUpload(item.id);
      renderRecent();
      toast(t('recent.deleted'), 'trash-2');
    });

    list.append(node);
  }

  renderIcons(list);
}

const openShare = initShareDialog({
  onChange: () => renderRecent(),
  onDelete: () => {
    renderRecent();
    toast(t('recent.deleted'), 'trash-2');
  },
});

renderRecent();
void pruneRecent();

/** Drops uploads the server no longer has (deleted elsewhere, expired early, burned). */
async function pruneRecent(): Promise<void> {
  const items = recentUploads();
  const gone = await Promise.all(items.map(async (item) => {
    try {
      const response = await fetch(`/api/v1/documents/${item.id}`, { headers: { Accept: 'application/json' } });
      return response.status === 404 || response.status === 410;
    } catch {
      return false;
    }
  }));

  const missing = items.filter((_, index) => gone[index]);
  if (missing.length === 0) return;
  missing.forEach((item) => forgetUpload(item.id));
  renderRecent();
}

// Coming back from the viewer after deleting a document.
if (new URLSearchParams(window.location.search).has('deleted')) {
  history.replaceState(null, '', window.location.pathname + window.location.hash);
  toast(t('recent.deleted'), 'trash-2');
}

/* ------------------------------------------------------------------ */
/* Animated counters                                                   */
/* ------------------------------------------------------------------ */

const counters = document.querySelectorAll<HTMLElement>('[data-count]');
const observer = new IntersectionObserver((entries) => {
  for (const entry of entries) {
    if (!entry.isIntersecting) continue;
    observer.unobserve(entry.target);
    const element = entry.target as HTMLElement;
    const target = Number(element.dataset.count);
    const started = performance.now();
    const duration = 1200;

    const step = (now: number) => {
      const progress = Math.min(1, (now - started) / duration);
      const eased = 1 - Math.pow(1 - progress, 3);
      element.textContent = Math.round(target * eased).toLocaleString(document.documentElement.lang);
      if (progress < 1) requestAnimationFrame(step);
    };

    requestAnimationFrame(step);
  }
});

counters.forEach((counter) => observer.observe(counter));


/* The API example: one tab per shell, the copy button takes the one line of the shown tab. */
document.querySelectorAll<HTMLElement>('[data-cmd-box]').forEach((box) => {
  const tabs = Array.from(box.querySelectorAll<HTMLButtonElement>('[data-cmd-tab]'));
  const blocks = Array.from(box.querySelectorAll<HTMLElement>('[data-cmd]'));
  const copy = box.querySelector<HTMLElement>('[data-cmd-copy]');

  const select = (key: string): void => {
    tabs.forEach((tab) => tab.setAttribute('aria-selected', String(tab.dataset.cmdTab === key)));
    blocks.forEach((block) => {
      block.hidden = block.dataset.cmd !== key;
      if (!block.hidden && copy) copy.dataset.copy = block.dataset.line ?? '';
    });
  };

  tabs.forEach((tab) => tab.addEventListener('click', () => select(tab.dataset.cmdTab!)));
  select(/win/i.test(navigator.platform) ? 'powershell' : 'bash');
});
