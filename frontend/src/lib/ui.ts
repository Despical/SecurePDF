import { renderIcons, icon } from './icons';
import { formatDate, relativeTime, t } from './i18n';
import { enhanceSelects } from './select';

/* ------------------------------------------------------------------ */
/* Theme                                                               */
/* ------------------------------------------------------------------ */

export type ThemeChoice = 'light' | 'dark' | 'system';
const THEME_KEY = 'spdf:theme';

export function themeChoice(): ThemeChoice {
  try {
    const stored = localStorage.getItem(THEME_KEY);
    // The site opens dark until the visitor picks something else.
    return stored === 'light' || stored === 'system' ? stored : 'dark';
  } catch {
    return 'dark';
  }
}

export function applyTheme(choice: ThemeChoice): void {
  const dark = choice === 'dark' || (choice === 'system' && matchMedia('(prefers-color-scheme: dark)').matches);
  const root = document.documentElement;

  // Switch in one step: without this every element with a colour transition fades
  // separately and the page looks broken for a moment.
  if (root.classList.contains('dark') !== dark) {
    root.classList.add('theme-switching');
    root.classList.toggle('dark', dark);
    void root.offsetWidth;
    requestAnimationFrame(() => requestAnimationFrame(() => root.classList.remove('theme-switching')));
  }

  document.documentElement.dataset.theme = choice;

  try {
    localStorage.setItem(THEME_KEY, choice);
  } catch {
    /* private mode */
  }

  document.querySelectorAll<HTMLElement>('[data-theme-current]').forEach((element) => {
    element.dataset.themeCurrent = choice;
  });
}

function initTheme(): void {
  matchMedia('(prefers-color-scheme: dark)').addEventListener('change', () => {
    if (themeChoice() === 'system') applyTheme('system');
  });

  document.querySelectorAll<HTMLButtonElement>('[data-theme-toggle]').forEach((button) => {
    button.addEventListener('click', () => {
      const order: ThemeChoice[] = ['dark', 'light', 'system'];
      const next = order[(order.indexOf(themeChoice()) + 1) % order.length];
      applyTheme(next);
      toast(t(`theme.${next}`), next === 'dark' ? 'moon' : next === 'light' ? 'sun' : 'sun-moon');
    });
  });

  applyTheme(themeChoice());
}

/* ------------------------------------------------------------------ */
/* Toasts                                                              */
/* ------------------------------------------------------------------ */

const MAX_TOASTS = 3;

export function toast(message: string, iconName = 'check', tone: 'ok' | 'error' | 'info' = 'ok'): void {
  let region = document.getElementById('toasts');

  if (!region) {
    region = document.createElement('div');
    region.id = 'toasts';
    region.setAttribute('role', 'status');
    region.setAttribute('aria-live', 'polite');
    region.className = 'pointer-events-none fixed inset-x-0 top-auto bottom-6 z-[100] m-0 flex h-auto w-auto flex-col items-center gap-2 overflow-visible border-0 bg-transparent px-4 py-0';
    document.body.append(region);
  }

  // Toasts live in the top layer, above modal dialogs and popovers. Showing the
  // region again moves it to the top when a dialog was opened after it.
  if (typeof region.showPopover === 'function') {
    region.popover = 'manual';
    const covered = document.querySelector('dialog[open], .confirm-pop, .select-pop') !== null;
    if (region.matches(':popover-open') && covered) region.hidePopover();
    if (!region.matches(':popover-open')) region.showPopover();
  }

  const element = document.createElement('div');
  element.className = 'toast';
  const color = tone === 'error' ? 'text-rose-400' : tone === 'info' ? 'text-sky-400' : 'text-brand-400';
  element.append(icon(iconName, `size-4 ${color}`));
  const text = document.createElement('span');
  text.textContent = message;
  element.append(text);
  region.append(element);
  renderIcons(element);

  // At most a few toasts at once: the oldest ones make room for the new one.
  const live = Array.from(region.querySelectorAll<HTMLElement>('.toast:not([data-leaving])'));
  live.slice(0, Math.max(0, live.length - MAX_TOASTS)).forEach((old) => old.remove());

  const leave = (quick: boolean): void => {
    if (element.dataset.leaving !== undefined) return;
    element.dataset.leaving = '';
    // The Web Animations API wins over the pop-in animation, whose fill would hold the toast in place.
    const animation = element.animate(quick
      ? [
        { opacity: 1, transform: 'none' },
        { opacity: 1, transform: 'scale(0.95)', offset: 0.3 },
        { opacity: 0, transform: 'translateY(12px) scale(0.9)' },
      ]
      : [{ opacity: 1, transform: 'none' }, { opacity: 0, transform: 'translateY(6px)' }], {
      duration: quick ? 260 : 300,
      easing: quick ? 'cubic-bezier(0.3, 0, 0.6, 1)' : 'cubic-bezier(0.4, 0, 1, 1)',
      fill: 'forwards',
    });
    animation.finished.catch(() => undefined).finally(() => {
      element.remove();
      if (region.childElementCount === 0 && region.matches(':popover-open')) region.hidePopover();
    });
  };

  // A click sends it away at once.
  element.addEventListener('click', () => leave(true));
  setTimeout(() => leave(false), tone === 'error' ? 5000 : 2600);
}

/* ------------------------------------------------------------------ */
/* Clipboard                                                           */
/* ------------------------------------------------------------------ */

export async function copyText(text: string, message = t('common.copied')): Promise<void> {
  try {
    await navigator.clipboard.writeText(text);
  } catch {
    const area = document.createElement('textarea');
    area.value = text;
    area.style.position = 'fixed';
    area.style.opacity = '0';
    document.body.append(area);
    area.select();
    document.execCommand('copy');
    area.remove();
  }

  toast(message, 'copy');
}

function initCopyButtons(): void {
  document.addEventListener('click', (event) => {
    const button = (event.target as Element).closest<HTMLElement>('[data-copy]');

    if (!button) return;

    event.preventDefault();
    const source = button.dataset.copy!;
    const text = source.startsWith('#') ? document.querySelector<HTMLInputElement>(source)?.value ?? '' : source;
    void copyText(text);
  });
}

/* ------------------------------------------------------------------ */
/* Mobile navigation and dialogs                                       */
/* ------------------------------------------------------------------ */

function initMenus(): void {
  document.querySelectorAll<HTMLButtonElement>('[data-toggle]').forEach((button) => {
    const target = document.getElementById(button.dataset.toggle!);

    button.addEventListener('click', () => {
      if (!target) return;
      const open = target.hasAttribute('hidden');
      target.toggleAttribute('hidden', !open);
      button.setAttribute('aria-expanded', String(open));
    });
  });

  document.addEventListener('click', (event) => {
    const opener = (event.target as Element).closest<HTMLElement>('[data-dialog-open]');

    if (opener) {
      document.querySelector<HTMLDialogElement>(`#${opener.dataset.dialogOpen}`)?.showModal();
      return;
    }

    const closer = (event.target as Element).closest<HTMLElement>('[data-dialog-close]');

    if (closer) {
      closer.closest('dialog')?.close();
    }
  });

  // Click on the backdrop closes a dialog.
  document.querySelectorAll('dialog').forEach((dialog) => {
    dialog.addEventListener('click', (event) => {
      if (event.target === dialog) dialog.close();
    });
  });
}

/**
 * Forms and buttons with data-confirm ask before submitting. Native confirm
 * is avoided so the prompt matches the theme.
 */
function initConfirmations(): void {
  document.addEventListener('submit', (event) => {
    const form = event.target as HTMLFormElement;
    const message = form.dataset.confirm;

    if (!message || form.dataset.confirmed === 'true') return;

    event.preventDefault();
    const submitter = (event as SubmitEvent).submitter ?? form.querySelector('[type=submit]');
    confirmDialog(message, form.dataset.confirmDanger === 'true', submitter).then((ok) => {
      if (ok) {
        form.dataset.confirmed = 'true';
        form.requestSubmit((event as SubmitEvent).submitter as HTMLElement | null);
      }
    });
  });
}

/**
 * Asks for confirmation. With an anchor (the button that was clicked) a small
 * popover opens right next to it, without covering the page; without one a
 * centred dialog is used.
 */
export function confirmDialog(message: string, danger = false, anchor?: Element | null): Promise<boolean> {
  if (anchor instanceof HTMLElement && anchor.isConnected) {
    return confirmPopover(message, danger, anchor);
  }

  return new Promise((resolve) => {
    const dialog = document.createElement('dialog');
    dialog.className = 'modal';
    dialog.innerHTML = `
      <div class="p-6">
        <div class="flex items-start gap-4">
          <span class="grid size-10 shrink-0 place-items-center rounded-full ${danger ? 'bg-rose-100 text-rose-600 dark:bg-rose-500/15 dark:text-rose-300' : 'bg-brand-100 text-brand-700 dark:bg-brand-500/15 dark:text-brand-300'}">
            <i data-lucide="${danger ? 'triangle-alert' : 'circle-help'}" class="size-5"></i>
          </span>
          <p class="pt-2 text-sm leading-6 text-ink-700 dark:text-ink-200"></p>
        </div>
        <div class="mt-6 flex justify-end gap-2">
          <button type="button" class="btn btn-secondary" value="cancel"></button>
          <button type="button" class="btn ${danger ? 'btn-danger' : 'btn-primary'}" value="ok"></button>
        </div>
      </div>`;
    dialog.querySelector('p')!.textContent = message;
    const [cancel, ok] = dialog.querySelectorAll('button');
    cancel.textContent = t('common.cancel');
    ok.textContent = t('common.confirm');
    document.body.append(dialog);
    renderIcons(dialog);

    const finish = (result: boolean) => {
      dialog.close();
      dialog.remove();
      resolve(result);
    };

    cancel.addEventListener('click', () => finish(false));
    ok.addEventListener('click', () => finish(true));
    dialog.addEventListener('cancel', () => finish(false));
    dialog.showModal();
    ok.focus();
  });
}

let openPopover: (() => void) | null = null;

function confirmPopover(message: string, danger: boolean, anchor: HTMLElement): Promise<boolean> {
  openPopover?.();

  // "Delete this? The link stops working." becomes a title and a detail line.
  const split = message.match(/^(.+?[?.!])\s+(.+)$/s);
  const title = split ? split[1] : message;
  const detail = split ? split[2] : '';

  const pop = document.createElement('div');
  pop.className = 'confirm-pop';
  pop.setAttribute('role', 'alertdialog');
  pop.setAttribute('aria-modal', 'false');
  pop.dataset.tone = danger ? 'danger' : 'default';
  pop.innerHTML = `
    <div class="min-w-0">
      <strong class="block text-sm font-semibold text-ink-950 dark:text-white" data-title></strong>
      <span class="mt-1 block text-[13px] leading-5 text-ink-500 dark:text-ink-400" data-detail></span>
    </div>
    <div class="confirm-pop-actions">
      <button type="button" class="btn btn-secondary btn-sm" data-cancel></button>
      <button type="button" class="btn btn-sm ${danger ? 'btn-danger' : 'btn-primary'}" data-ok></button>
    </div>`;
  pop.querySelector('[data-title]')!.textContent = title;
  const detailLine = pop.querySelector<HTMLElement>('[data-detail]')!;
  detailLine.textContent = detail;
  detailLine.hidden = !detail;
  const cancel = pop.querySelector<HTMLButtonElement>('[data-cancel]')!;
  const ok = pop.querySelector<HTMLButtonElement>('[data-ok]')!;
  cancel.textContent = t('common.cancel');
  ok.textContent = t('common.confirm');
  pop.setAttribute('aria-label', title);

  // A popover sits in the top layer, so it also shows above an open modal dialog.
  // Inside an open modal dialog, so the buttons are not inert behind it.
  pop.popover = 'manual';
  (anchor.closest('dialog[open]') ?? document.body).append(pop);
  renderIcons(pop);
  pop.showPopover();

  const place = () => {
    const box = anchor.getBoundingClientRect();
    const margin = 12;
    const width = pop.offsetWidth;
    const height = pop.offsetHeight;
    // Grow away from the nearer edge: right-aligned buttons open leftwards, left-aligned ones rightwards.
    const preferred = box.left + box.width / 2 < window.innerWidth / 2 ? box.left : box.right - width;
    const left = Math.max(margin, Math.min(preferred, window.innerWidth - width - margin));
    let top = box.bottom + 8;
    let side = 'bottom';

    if (top + height > window.innerHeight - margin) {
      top = Math.max(margin, box.top - height - 8);
      side = 'top';
    }

    pop.style.left = `${left}px`;
    pop.style.top = `${top}px`;
    pop.dataset.side = side;
  };

  place();

  return new Promise((resolve) => {
    const finish = (value: boolean) => {
      pop.remove();
      openPopover = null;
      document.removeEventListener('pointerdown', onPointer, true);
      document.removeEventListener('keydown', onKey, true);
      window.removeEventListener('resize', place);
      window.removeEventListener('scroll', place, true);
      if (!value) anchor.focus({ preventScroll: true });
      resolve(value);
    };
    const onPointer = (event: Event) => {
      if (!pop.contains(event.target as Node)) finish(false);
    };
    const onKey = (event: KeyboardEvent) => {
      if (event.key === 'Escape') {
        event.preventDefault();
        finish(false);
      }
    };

    openPopover = () => finish(false);
    cancel.addEventListener('click', () => finish(false));
    ok.addEventListener('click', () => finish(true));
    document.addEventListener('pointerdown', onPointer, true);
    document.addEventListener('keydown', onKey, true);
    window.addEventListener('resize', place);
    window.addEventListener('scroll', place, true);
    ok.focus({ preventScroll: true });
  });
}

/* ------------------------------------------------------------------ */
/* Relative times rendered by the server                               */
/* ------------------------------------------------------------------ */


function initTimes(): void {
  document.querySelectorAll<HTMLTimeElement>('time[data-relative]').forEach((element) => {
    const value = element.dateTime;
    element.textContent = relativeTime(value);
    element.title = formatDate(value);
  });

  document.querySelectorAll<HTMLTimeElement>('time[data-local]').forEach((element) => {
    element.textContent = formatDate(element.dateTime);
  });
}

/* ------------------------------------------------------------------ */
/* In-page links                                                      */
/* ------------------------------------------------------------------ */

function initAnchors(): void {
  document.addEventListener('click', (event) => {
    const link = (event.target as Element).closest<HTMLAnchorElement>('a[href*="#"]');

    if (!link || event.defaultPrevented || event.button !== 0 || event.metaKey || event.ctrlKey || event.shiftKey) return;

    const url = new URL(link.href, location.href);

    if (url.origin !== location.origin || url.pathname !== location.pathname || !url.hash) return;

    const target = document.getElementById(decodeURIComponent(url.hash.slice(1)));

    if (!target) return;

    event.preventDefault();
    const nav = document.getElementById('mobile-nav');
    if (nav && !nav.hidden) {
      nav.hidden = true;
      document.querySelector('[data-toggle="mobile-nav"]')?.setAttribute('aria-expanded', 'false');
    }

    const reduce = matchMedia('(prefers-reduced-motion: reduce)').matches;
    target.scrollIntoView({ behavior: reduce ? 'auto' : 'smooth', block: 'start' });
    history.pushState(null, '', url.hash);
  });
}

/**
 * Fills an "On this page" list from the numbered sections of a legal page
 * and marks the section currently being read.
 */
function initToc(): void {
  const nav = document.querySelector<HTMLElement>('[data-toc]');
  const sections = Array.from(document.querySelectorAll<HTMLElement>('.legal-article > section[id]'));

  if (!nav || sections.length === 0) return;

  const numbered = document.querySelector('.legal-article[data-numbered]') !== null;
  const links = sections.map((section, index) => {
    const link = document.createElement('a');
    link.href = `#${section.id}`;
    const title = section.querySelector('h2')?.textContent?.trim() ?? section.id;
    link.textContent = numbered ? `${index + 1}. ${title}` : title;
    nav.append(link);
    return link;
  });

  const article = document.querySelector<HTMLElement>('.legal-article')!;
  let frame = 0;

  // The section whose heading passed a line near the top is the current one;
  // at the very bottom the last section wins, even when it is short.
  const update = () => {
    frame = 0;
    const line = window.innerHeight * 0.3;
    const atBottom = window.innerHeight + window.scrollY >= document.documentElement.scrollHeight - 4;
    let current = 0;
    sections.forEach((section, index) => {
      if (section.getBoundingClientRect().top <= line) current = index;
    });
    if (atBottom) current = sections.length - 1;
    links.forEach((link, index) => link.classList.toggle('is-current', index === current));
  };

  // Stick the menu low enough that, once the page is fully scrolled, its
  // bottom lines up with the bottom of the article instead of floating above it.
  const align = () => {
    const minTop = 96;
    const maxScroll = document.documentElement.scrollHeight - window.innerHeight;
    const articleBottomAtEnd = article.getBoundingClientRect().bottom + window.scrollY - maxScroll;
    // Never below where the menu sits on its own, or it would jump down on load.
    const natural = nav.parentElement!.getBoundingClientRect().top + window.scrollY;
    const top = Math.min(articleBottomAtEnd - nav.offsetHeight, window.innerHeight - nav.offsetHeight - 24, natural);
    nav.style.top = `${Math.max(minTop, Math.round(top))}px`;
    update();
  };

  window.addEventListener('scroll', () => {
    if (!frame) frame = requestAnimationFrame(update);
  }, { passive: true });
  window.addEventListener('resize', align);
  window.addEventListener('load', align);
  align();
}

/* ------------------------------------------------------------------ */
/* Hints                                                               */
/* ------------------------------------------------------------------ */

/** Elements with data-hint show their text in a small box on hover and focus. */
/**
 * Shrinks a wrapped box to its longest line. A box that wraps keeps its full max width, so short
 * lines left an empty strip on the right.
 */
function fitToText(box: HTMLElement): void {
  if (!box.firstChild) return;
  // Justified lines always fill the box, so measure the natural line widths first.
  box.style.textAlign = 'start';
  const range = document.createRange();
  range.selectNodeContents(box);
  const lines = [...range.getClientRects()];
  if (lines.length < 2) {
    box.style.textAlign = '';
    return;
  }
  // The box pops in with a small zoom, so on-screen sizes are scaled; measure against its layout width.
  const scale = box.getBoundingClientRect().width / box.offsetWidth || 1;
  const widest = Math.max(...lines.map((line) => line.width)) / scale;
  const style = getComputedStyle(box);
  const chrome = parseFloat(style.paddingLeft) + parseFloat(style.paddingRight) + parseFloat(style.borderLeftWidth) + parseFloat(style.borderRightWidth);
  // A pixel of slack, so rounding never pushes the last word of the widest line onto a new line.
  box.style.width = `${Math.ceil(widest + chrome) + 1}px`;
  box.style.textAlign = '';
}

function initHints(): void {
  let pop: HTMLElement | null = null;
  let current: HTMLElement | null = null;

  const hide = (): void => {
    pop?.remove();
    pop = null;
    current = null;
  };

  const show = (target: HTMLElement): void => {
    // Moving between the children of one target (icon, text) keeps the box as it is instead of redrawing it.
    if (target === current && pop?.isConnected) return;
    hide();
    current = target;
    pop = document.createElement('div');
    pop.className = 'hint-pop';
    pop.setAttribute('role', 'tooltip');
    // `like this` in a hint becomes inline code.
    (target.dataset.hint ?? '').split('`').forEach((part, index) => {
      if (index % 2) {
        const code = document.createElement('code');
        code.textContent = part;
        pop!.append(code);
      } else {
        pop!.append(part);
      }
    });
    document.body.append(pop);
    fitToText(pop);

    const box = target.getBoundingClientRect();
    const margin = 8;
    const left = Math.min(Math.max(margin, box.left + box.width / 2 - pop.offsetWidth / 2), window.innerWidth - pop.offsetWidth - margin);
    // Above the target so the cursor never covers it; below only when there is no room.
    let top = box.top - pop.offsetHeight - 6;
    if (top < margin) top = box.bottom + 6;
    pop.style.left = `${left}px`;
    pop.style.top = `${top}px`;
  };

  const hintOf = (event: Event): HTMLElement | null => (event.target as Element | null)?.closest?.<HTMLElement>('[data-hint]') ?? null;

  document.addEventListener('pointerover', (event) => {
    const target = hintOf(event);
    if (target) show(target);
  });
  document.addEventListener('pointerout', (event) => {
    const target = hintOf(event);
    if (target && !target.contains(event.relatedTarget as Node | null)) hide();
  });
  document.addEventListener('focusin', (event) => {
    const target = hintOf(event);
    if (target) show(target); else hide();
  });
  document.addEventListener('focusout', hide);
  document.addEventListener('scroll', hide, true);
  document.addEventListener('keydown', (event) => {
    if (event.key === 'Escape') hide();
  });
}

export function initCommon(): void {
  initTheme();
  initAnchors();
  initToc();
  enhanceSelects();
  initCopyButtons();
  initMenus();
  initConfirmations();
  initTimes();
  initHints();
  renderIcons();
}
