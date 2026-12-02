import '../styles/app.css';
import { initCommon } from '../lib/ui';

initCommon();

/* Auto submit filter selects in admin tables. */
document.querySelectorAll<HTMLSelectElement>('select[data-autosubmit]').forEach((select) => {
  select.addEventListener('change', () => select.form?.requestSubmit());
});

/* Dashboard auto refresh, paused while the tab is hidden. */
const refresh = document.querySelector<HTMLElement>('[data-autorefresh]');

if (refresh) {
  const seconds = Number(refresh.dataset.autorefresh) || 60;
  setInterval(() => {
    if (document.visibilityState === 'visible') window.location.reload();
  }, seconds * 1000);
}

/* Login code field: digits only, submit when complete. */
const code = document.querySelector<HTMLInputElement>('input[data-otp]');

code?.addEventListener('input', () => {
  code.value = code.value.replace(/\D/g, '').slice(0, 6);

  if (code.value.length === 6) {
    code.form?.requestSubmit();
  }
});
