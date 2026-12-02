import '../styles/app.css';
import { initCommon } from '../lib/ui';
import { ApiError, forgetUpload, request } from '../lib/api';
import { t } from '../lib/i18n';
import { renderIcons } from '../lib/icons';

initCommon();

/*
 * The delete token travels in the URL fragment, which browsers never send to
 * the server, so it does not end up in access logs or Referer headers.
 */
const root = document.querySelector<HTMLElement>('#delete-root')!;
const id = root.dataset.id!;
const token = decodeURIComponent(window.location.hash.slice(1));
const button = document.querySelector<HTMLButtonElement>('#delete-confirm')!;
const status = document.querySelector<HTMLElement>('#delete-status')!;

function finish(iconName: string, tone: string, message: string): void {
  root.querySelector('[data-state-form]')?.remove();
  status.hidden = false;
  status.innerHTML = `<i data-lucide="${iconName}" class="mx-auto size-10 ${tone}"></i><p class="mt-4 text-sm text-ink-600 dark:text-ink-300"></p>`;
  status.querySelector('p')!.textContent = message;
  renderIcons(status);
}

if (!token) {
  finish('circle-x', 'text-rose-500', t('delete.missing-token'));
} else {
  button.addEventListener('click', async () => {
    button.disabled = true;

    try {
      await request(`/api/v1/documents/${id}`, {
        method: 'DELETE',
        headers: { 'X-Delete-Token': token, 'Idempotency-Key': `del-${id}` },
      });
      forgetUpload(id);
      history.replaceState(null, '', window.location.pathname);
      finish('circle-check', 'text-brand-500', t('delete.done'));
    } catch (error) {
      const problem = error instanceof ApiError ? error.problem : null;

      if (problem?.status === 410) {
        forgetUpload(id);
        finish('circle-check', 'text-brand-500', t('delete.already'));
      } else {
        button.disabled = false;
        finish('circle-x', 'text-rose-500', problem?.detail ?? t('error.generic'));
      }
    }
  });
}
