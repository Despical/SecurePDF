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

/* Code fields: digits only, drawn into their boxes; the sign-in one submits when complete. */
document.querySelectorAll<HTMLInputElement>('input[data-otp]').forEach((code) => {
  const slots = [...(code.closest('.otp')?.querySelectorAll<HTMLElement>('.otp-slot') ?? [])];

  const draw = (): void => {
    const focused = document.activeElement === code;
    slots.forEach((slot, index) => {
      slot.textContent = code.value[index] ?? '';
      slot.classList.toggle('is-filled', index < code.value.length);
      slot.classList.toggle('is-active', focused && index === Math.min(code.value.length, slots.length - 1));
    });
  };

  code.addEventListener('focus', draw);
  code.addEventListener('blur', draw);
  // Typing always continues at the end, wherever the boxes were clicked.
  code.addEventListener('pointerup', () => code.setSelectionRange(code.value.length, code.value.length));
  code.addEventListener('input', () => {
    code.value = code.value.replace(/\D/g, '').slice(0, 6);
    draw();
    if (code.value.length === 6 && code.dataset.otpSubmit === 'true') code.form?.requestSubmit();
  });
  // Autofocus lands before this script runs, so draw once the page has settled.
  requestAnimationFrame(draw);
});
