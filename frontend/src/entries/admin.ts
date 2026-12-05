import '../styles/app.css';
import { initCommon } from '../lib/ui';
import { renderIcons } from '../lib/icons';

initCommon();

/* The page has shown its message by now, so a reload or a copied link must not repeat it. */
const address = new URL(window.location.href);

if (address.searchParams.has('flash') || address.searchParams.has('error')) {
  ['flash', 'error', 'expired', 'purged'].forEach((name) => address.searchParams.delete(name));
  history.replaceState(history.state, '', address);
}

/* Auto submit filter selects and dates in admin tables. */
document.querySelectorAll<HTMLInputElement | HTMLSelectElement>('[data-autosubmit]').forEach((field) => {
  field.addEventListener('change', () => field.form?.requestSubmit());
});

/* Date filters mean the admin's own days, so the form carries their time zone. */
document.querySelectorAll<HTMLInputElement>('input[data-timezone]').forEach((field) => {
  field.value = Intl.DateTimeFormat().resolvedOptions().timeZone || field.value;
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

/* Bulk selection in the documents table: a bar with the count shows up once anything is ticked. */
document.querySelectorAll<HTMLElement>('[data-bulk]').forEach((table) => {
  const all = table.querySelector<HTMLInputElement>('[data-bulk-all]');
  const items = [...table.querySelectorAll<HTMLInputElement>('[data-bulk-item]')];
  const bar = table.querySelector<HTMLElement>('[data-bulk-bar]')!;

  const update = (): void => {
    const count = items.filter((item) => item.checked).length;
    items.forEach((item) => item.closest('tr')?.classList.toggle('is-selected', item.checked));
    if (all) {
      all.checked = count > 0 && count === items.length;
    }
    bar.hidden = count === 0;
    document.querySelectorAll<HTMLElement>('[data-bulk-count]').forEach((label) => {
      label.textContent = (label.dataset.template ?? '{0}').replace('{0}', String(count));
    });
  };

  all?.addEventListener('change', () => {
    items.forEach((item) => { item.checked = all.checked; });
    update();
  });
  items.forEach((item) => item.addEventListener('change', update));
  update();
});

// A form that takes a while (removing many documents) shows that it is working and cannot be sent twice.
document.querySelectorAll<HTMLButtonElement>('[data-busy-submit]').forEach((button) => {
  button.form?.addEventListener('submit', () => {
    button.disabled = true;
    button.insertAdjacentHTML('afterbegin', '<i data-lucide="loader-circle" class="size-4 animate-spin"></i>');
    renderIcons(button);
  });
});
