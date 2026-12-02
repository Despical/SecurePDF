import '../styles/app.css';
import { initCommon, toast, confirmDialog } from '../lib/ui';
import { formatBytes, relativeTime, t } from '../lib/i18n';
import { forgetUpload, recentUploads, rememberUpload, request, ApiError } from '../lib/api';
import { renderIcons } from '../lib/icons';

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
const submit = document.querySelector<HTMLButtonElement>('#upload-submit');

let file: File | null = null;
let idempotencyKey: string | null = null;
let busy = false;

const maxBytes = Number(form?.dataset.maxBytes ?? 0);
const maxMb = form?.dataset.maxMb ?? '';

function setFile(candidate: File | null): void {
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

  file = candidate;
  idempotencyKey = crypto.randomUUID();

  if (selected) {
    selected.hidden = false;
    selected.querySelector('[data-name]')!.textContent = candidate.name;
    selected.querySelector('[data-size]')!.textContent = formatBytes(candidate.size);
  }

  dropzone?.classList.add('has-file');
  submit?.removeAttribute('disabled');
  submit?.focus();
}

function clearFile(): void {
  file = null;
  idempotencyKey = null;
  if (fileInput) fileInput.value = '';
  if (selected) selected.hidden = true;
  dropzone?.classList.remove('has-file');
  submit?.setAttribute('disabled', '');
}

function showError(message: string): void {
  if (!errorBox) return;
  errorBox.hidden = false;
  errorBox.querySelector('[data-message]')!.textContent = message;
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
  submit?.setAttribute('disabled', '');

  const data = new FormData();
  data.append('file', file);
  data.append('retentionDays', (form.querySelector<HTMLSelectElement>('[name=retentionDays]')?.value) ?? '');
  const password = form.querySelector<HTMLInputElement>('[name=password]')?.value ?? '';
  if (password) data.append('password', password);
  data.append('oneTime', String(form.querySelector<HTMLInputElement>('[name=oneTime]')?.checked ?? false));

  const xhr = new XMLHttpRequest();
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

  xhr.addEventListener('load', () => {
    busy = false;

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
      });

      // One time links are burned by the first view, so do not open them automatically.
      if (body.oneTime) {
        setStage('idle');
        showCreatedOneTime(body);
        clearFile();
        renderRecent();
        return;
      }

      window.location.href = `/d/${body.id}?new=1`;
      return;
    }

    setStage('idle');
    submit?.removeAttribute('disabled');
    const problem = xhr.response as { detail?: string; code?: string } | null;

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
    submit?.removeAttribute('disabled');
    showError(t('error.network'));
  });

  setStage('uploading', 0);
  xhr.send(data);
}

function showCreatedOneTime(body: UploadResponse): void {
  const dialog = document.querySelector<HTMLDialogElement>('#onetime-dialog');

  if (!dialog) return;

  dialog.querySelector<HTMLInputElement>('[data-share]')!.value = body.url;
  dialog.showModal();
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

  fileInput.addEventListener('change', () => setFile(fileInput.files?.[0] ?? null));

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
    if (dropped) setFile(dropped);
  });

  document.addEventListener('paste', (event) => {
    const pasted = Array.from(event.clipboardData?.files ?? []).find((item) => item.type === 'application/pdf');

    if (pasted) {
      setFile(pasted);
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

document.querySelector('#toggle-password')?.addEventListener('click', () => {
  const input = document.querySelector<HTMLInputElement>('#password');
  if (input) input.type = input.type === 'password' ? 'text' : 'password';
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
    link.href = item.oneTime ? item.url : `/d/${item.id}`;
    link.textContent = item.name;
    node.querySelector('[data-expires]')!.textContent = t('recent.expires', relativeTime(item.expiresAt));

    const chip = node.querySelector<HTMLElement>('[data-risk]')!;
    chip.textContent = t(`risk.${item.riskLevel.toLowerCase()}`);
    chip.className = `chip chip-${item.riskLevel.toLowerCase()}`;

    node.querySelector<HTMLElement>('[data-copy-link]')!.dataset.copy = item.url;
    node.querySelector('[data-delete]')!.addEventListener('click', async () => {
      if (!(await confirmDialog(t('recent.delete-confirm', item.name), true))) return;

      try {
        await request(`/api/v1/documents/${item.id}`, {
          method: 'DELETE',
          headers: { 'X-Delete-Token': item.deleteToken, 'Idempotency-Key': `del-${item.id}` },
        });
        toast(t('recent.deleted'), 'trash-2');
      } catch (error) {
        const problem = error instanceof ApiError ? error.problem : null;

        // Already gone: just forget it locally.
        if (!problem || (problem.status !== 410 && problem.status !== 404)) {
          toast(problem?.detail ?? t('error.generic'), 'circle-x', 'error');
          return;
        }
      }

      forgetUpload(item.id);
      renderRecent();
    });

    list.append(node);
  }

  renderIcons(list);
}

renderRecent();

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

