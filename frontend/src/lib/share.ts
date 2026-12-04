/*
 * The share dialog (templates/fragments/share.html), shared by the viewer and
 * the recent uploads list. Everyone sees the link, a QR code and the current
 * settings; the uploader, who holds the delete token, can change the settings
 * or delete the document.
 */
import { relativeTime, t } from './i18n';
import { ApiError, findUpload, forgetUpload, rememberUpload, request, viewerPath } from './api';
import { confirmDialog, copyText, toast } from './ui';

export interface ShareTarget {
  id: string;
  name: string;
  url: string;
}

export interface ShareState {
  createdAt: string;
  expiresAt: string;
  passwordProtected: boolean;
  oneTime: boolean;
  editable?: boolean;
}

export interface ShareCallbacks {
  onChange?: (id: string, state: ShareState) => void;
  onDelete?: (id: string) => void;
}

const DAY = 86_400_000;

export function initShareDialog(callbacks: ShareCallbacks = {}): (target: ShareTarget) => Promise<void> {
  const dialog = document.querySelector<HTMLDialogElement>('#share-dialog');

  if (!dialog) return async () => undefined;

  const form = dialog.querySelector<HTMLFormElement>('#share-settings')!;
  const status = dialog.querySelector<HTMLElement>('[data-share-status]')!;
  const footer = dialog.querySelector<HTMLElement>('[data-share-owner]')!;
  const burned = dialog.querySelector<HTMLElement>('[data-share-burned]')!;
  const retention = form.querySelector<HTMLSelectElement>('[name=retentionDays]')!;
  const password = form.querySelector<HTMLInputElement>('[name=password]')!;
  const oneTime = form.querySelector<HTMLInputElement>('[name=oneTime]')!;
  const editable = form.querySelector<HTMLInputElement>('[name=editable]')!;
  const nativeShare = dialog.querySelector<HTMLButtonElement>('[data-native-share]')!;
  const saveButton = footer.querySelector<HTMLButtonElement>('button[type=submit]')!;
  const deleteButton = footer.querySelector<HTMLButtonElement>('[data-share-delete]')!;

  let current: ShareTarget | null = null;
  // Only a field the uploader touched is sent: emptying it removes the password, leaving it keeps it.
  let passwordEdited = false;
  password.addEventListener('input', () => { passwordEdited = true; });

  if (!navigator.share) nativeShare.hidden = true;

  nativeShare.addEventListener('click', () => {
    if (!current) return;
    if (navigator.share) void navigator.share({ title: current.name, url: current.url }).catch(() => undefined);
    else void copyText(current.url);
  });

  const eyeButton = form.querySelector<HTMLButtonElement>('[data-toggle-password]')!;
  const setRevealed = (revealed: boolean, animate = true) => {
    password.type = revealed ? 'text' : 'password';
    eyeButton.setAttribute('aria-pressed', String(revealed));
    eyeButton.toggleAttribute('data-revealed', revealed);
    if (!animate) return;
    // Restart the blink each time.
    eyeButton.classList.remove('is-blinking');
    void eyeButton.offsetWidth;
    eyeButton.classList.add('is-blinking');
  };
  eyeButton.addEventListener('click', () => setRevealed(password.type === 'password'));
  eyeButton.addEventListener('animationend', () => eyeButton.classList.remove('is-blinking'));

  function showState(state: ShareState, owner: boolean, known?: string): void {
    burned.hidden = owner || !state.oneTime;
    status.hidden = owner;
    form.hidden = !owner;
    footer.hidden = !owner;

    status.querySelector('[data-status-expires]')!.textContent = relativeTime(state.expiresAt);
    status.querySelector('[data-status-password]')!.textContent = t(state.passwordProtected ? 'common.on' : 'common.off');
    status.querySelector('[data-status-onetime]')!.textContent = t(state.oneTime ? 'common.on' : 'common.off');
    status.querySelector('[data-status-editable]')!.textContent = t(state.editable ? 'share.editable.on' : 'share.editable.off');

    // The choice closest to the current lifetime.
    const days = (Date.parse(state.expiresAt) - Date.parse(state.createdAt)) / DAY;
    const closest = Array.from(retention.options).reduce((best, option) =>
      Math.abs(Number(option.value) - days) < Math.abs(Number(best.value) - days) ? option : best);
    retention.value = closest.value;

    // The password this browser set comes back filled in; one set elsewhere shows as a hint only.
    password.value = state.passwordProtected ? known ?? '' : '';
    passwordEdited = false;
    setRevealed(false, false);
    password.placeholder = (state.passwordProtected && !known ? password.dataset.set : password.dataset.empty) ?? '';
    oneTime.checked = state.oneTime;
    // Only the server knows; the local copy keeps the last known value until it answers.
    if (state.editable !== undefined) editable.checked = state.editable;
  }

  form.addEventListener('submit', async (event) => {
    event.preventDefault();
    const target = current;
    const upload = target ? findUpload(target.id) : undefined;

    if (!target || !upload) return;

    const body: Record<string, unknown> = { retentionDays: Number(retention.value), oneTime: oneTime.checked, editable: editable.checked };
    if (passwordEdited) body.password = password.value;

    saveButton.disabled = true;

    try {
      const response = await request(`/api/v1/documents/${target.id}/sharing`, {
        method: 'PATCH',
        headers: { 'Content-Type': 'application/json', 'X-Delete-Token': upload.deleteToken },
        body: JSON.stringify(body),
      });
      const state = await response.json() as ShareState;
      const remembered = state.passwordProtected ? (passwordEdited ? password.value : upload.password) : undefined;
      rememberUpload({ ...upload, expiresAt: state.expiresAt, oneTime: state.oneTime, password: remembered });
      showState(state, true, remembered);
      callbacks.onChange?.(target.id, state);
      dialog.close();
      toast(t('share.saved'), 'check');
    } catch (error) {
      toast(error instanceof ApiError ? error.message : t('error.generic'), 'circle-x', 'error');
    } finally {
      saveButton.disabled = false;
    }
  });

  deleteButton.addEventListener('click', async () => {
    const target = current;
    const upload = target ? findUpload(target.id) : undefined;

    if (!target || !upload) return;
    if (!(await confirmDialog(t('viewer.delete.confirm'), true, deleteButton))) return;

    try {
      await request(`/api/v1/documents/${target.id}`, {
        method: 'DELETE',
        headers: { 'X-Delete-Token': upload.deleteToken, 'Idempotency-Key': `del-${target.id}` },
      });
    } catch (error) {
      const problem = error instanceof ApiError ? error.problem : null;

      // Already gone counts as deleted.
      if (!problem || (problem.status !== 410 && problem.status !== 404)) {
        toast(problem?.detail ?? t('error.generic'), 'circle-x', 'error');
        return;
      }
    }

    forgetUpload(target.id);
    dialog.close();
    callbacks.onDelete?.(target.id);
  });

  return async (target: ShareTarget) => {
    // Uploads remembered before links got shorter still carry the long address.
    target = { ...target, url: target.url.replace(/\/d\/[0-9a-f-]{36}(?=$|[/?#])/i, viewerPath(target.id)) };
    current = target;
    const owner = Boolean(findUpload(target.id));
    dialog.querySelector('[data-share-name]')!.textContent = target.name;
    dialog.querySelector<HTMLInputElement>('#share-link')!.value = target.url;
    dialog.querySelector<HTMLImageElement>('[data-share-qr]')!.src = `${viewerPath(target.id)}/qr.svg`;

    // Show what is known locally right away, then the server's view.
    const local = findUpload(target.id);
    if (local) {
      showState({ createdAt: local.createdAt, expiresAt: local.expiresAt, passwordProtected: Boolean(local.password), oneTime: local.oneTime }, true, local.password);
    }

    dialog.showModal();

    try {
      const response = await request(`/api/v1/documents/${target.id}`);
      if (current === target) showState(await response.json() as ShareState, owner, findUpload(target.id)?.password);
    } catch {
      // Keep the local view; saving reports any real problem.
    }
  };
}
