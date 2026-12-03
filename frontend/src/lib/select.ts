/*
 * Replaces native <select> menus with a themed listbox. The original select
 * stays in the form (visually hidden) and remains the source of truth: its
 * value is still what gets submitted, and change events fire on it as before.
 * Changes made to the select from script (value, options) are mirrored back.
 *
 * Opt out with <select data-native>.
 */
import { icon, renderIcons } from './icons';

let uid = 0;
const valueDescriptor = Object.getOwnPropertyDescriptor(HTMLSelectElement.prototype, 'value')!;
const indexDescriptor = Object.getOwnPropertyDescriptor(HTMLSelectElement.prototype, 'selectedIndex')!;

interface Instance {
  select: HTMLSelectElement;
  trigger: HTMLButtonElement;
  label: HTMLSpanElement;
  pop: HTMLUListElement | null;
  active: number;
}

let open: Instance | null = null;

function visibleOptions(select: HTMLSelectElement): HTMLOptionElement[] {
  return Array.from(select.options).filter((option) => !option.hidden);
}

function sync(instance: Instance): void {
  const option = instance.select.selectedOptions[0];
  instance.label.textContent = option?.textContent?.trim() || ' ';
  instance.trigger.disabled = instance.select.disabled;
}

function choose(instance: Instance, option: HTMLOptionElement): void {
  if (option.disabled) return;

  const changed = instance.select.value !== option.value || !option.selected;
  option.selected = true;
  sync(instance);

  if (changed) {
    instance.select.dispatchEvent(new Event('input', { bubbles: true }));
    instance.select.dispatchEvent(new Event('change', { bubbles: true }));
  }
}

function setActive(instance: Instance, index: number): void {
  if (!instance.pop) return;

  const items = Array.from(instance.pop.children) as HTMLElement[];

  if (items.length === 0) return;

  instance.active = Math.max(0, Math.min(items.length - 1, index));
  items.forEach((item, i) => item.toggleAttribute('data-active', i === instance.active));
  const current = items[instance.active];
  instance.trigger.setAttribute('aria-activedescendant', current.id);
  current.scrollIntoView({ block: 'nearest' });
}

function position(instance: Instance): void {
  const pop = instance.pop;

  if (!pop) return;

  const rect = instance.trigger.getBoundingClientRect();
  const gap = 6;
  const margin = 8;
  pop.style.minWidth = `${rect.width}px`;
  pop.style.maxWidth = `${Math.max(rect.width, Math.min(320, window.innerWidth - margin * 2))}px`;

  const height = Math.min(pop.scrollHeight, 288);
  const below = window.innerHeight - rect.bottom - gap - margin;
  const above = rect.top - gap - margin;
  const top = below < height && above > below;

  pop.dataset.side = top ? 'top' : 'bottom';
  pop.style.maxHeight = `${Math.max(120, Math.min(288, top ? above : below))}px`;
  pop.style.top = top ? '' : `${rect.bottom + gap}px`;
  pop.style.bottom = top ? `${window.innerHeight - rect.top + gap}px` : '';

  const width = pop.offsetWidth;
  const left = Math.min(rect.left, window.innerWidth - width - margin);
  pop.style.left = `${Math.max(margin, left)}px`;
}

function reposition(): void {
  if (open) position(open);
}

function close(restoreFocus = true): void {
  const instance = open;

  if (!instance) return;

  open = null;
  instance.pop?.remove();
  instance.pop = null;
  instance.trigger.setAttribute('aria-expanded', 'false');
  instance.trigger.removeAttribute('aria-activedescendant');
  window.removeEventListener('resize', reposition);
  window.removeEventListener('scroll', reposition, true);

  if (restoreFocus) instance.trigger.focus({ preventScroll: true });
}

function openList(instance: Instance): void {
  if (instance.select.disabled) return;
  if (open && open !== instance) close(false);
  if (open === instance) return;

  const pop = document.createElement('ul');
  pop.className = 'select-pop';
  pop.id = `select-pop-${++uid}`;
  pop.setAttribute('role', 'listbox');
  pop.tabIndex = -1;

  const options = visibleOptions(instance.select);
  let selectedIndex = 0;

  options.forEach((option, index) => {
    const item = document.createElement('li');
    item.className = 'select-option';
    item.id = `${pop.id}-${index}`;
    item.setAttribute('role', 'option');
    item.setAttribute('aria-selected', String(option.selected));
    if (option.disabled) item.setAttribute('aria-disabled', 'true');
    if (option.selected) selectedIndex = index;

    const text = document.createElement('span');
    text.className = 'truncate';
    text.textContent = option.textContent;
    item.append(text, icon('check', 'select-check'));

    item.addEventListener('pointermove', () => {
      if (instance.active !== index) setActive(instance, index);
    });
    item.addEventListener('click', () => {
      choose(instance, option);
      close();
    });

    pop.append(item);
  });

  // Keep focus on the trigger while the mouse is used on the list.
  pop.addEventListener('mousedown', (event) => event.preventDefault());

  instance.pop = pop;
  open = instance;
  // Inside an open dialog, so the list is not inert behind the modal, and in the
  // top layer, so it is not clipped by or hidden behind the dialog.
  (instance.trigger.closest('dialog') ?? document.body).append(pop);
  if (typeof pop.showPopover === 'function') {
    pop.popover = 'manual';
    pop.showPopover();
  }

  renderIcons(pop);
  instance.trigger.setAttribute('aria-expanded', 'true');
  instance.trigger.setAttribute('aria-controls', pop.id);
  position(instance);
  setActive(instance, selectedIndex);

  window.addEventListener('resize', reposition);
  window.addEventListener('scroll', reposition, true);
}

let typed = '';
let typedAt = 0;

function typeahead(instance: Instance, key: string): number {
  const now = performance.now();
  typed = now - typedAt > 700 ? key : typed + key;
  typedAt = now;

  const options = visibleOptions(instance.select);
  const query = typed.toLocaleLowerCase();
  const start = open === instance ? instance.active : options.findIndex((option) => option.selected);
  const ordered = [...options.slice(start + 1), ...options.slice(0, start + 1)];
  const found = (typed.length > 1 ? options : ordered).find(
    (option) => !option.disabled && option.textContent?.trim().toLocaleLowerCase().startsWith(query),
  );

  return found ? options.indexOf(found) : -1;
}

function onKeydown(instance: Instance, event: KeyboardEvent): void {
  const options = visibleOptions(instance.select);
  const isOpen = open === instance;

  if (!isOpen) {
    if (['ArrowDown', 'ArrowUp', 'Enter', ' '].includes(event.key)) {
      event.preventDefault();
      openList(instance);
      return;
    }

    if (event.key.length === 1 && !event.ctrlKey && !event.metaKey && !event.altKey) {
      const index = typeahead(instance, event.key);
      if (index >= 0) choose(instance, options[index]);
    }

    return;
  }

  switch (event.key) {
    case 'ArrowDown':
      event.preventDefault();
      setActive(instance, instance.active + 1);
      break;
    case 'ArrowUp':
      event.preventDefault();
      if (event.altKey) {
        choose(instance, options[instance.active]);
        close();
      } else {
        setActive(instance, instance.active - 1);
      }
      break;
    case 'Home':
    case 'PageUp':
      event.preventDefault();
      setActive(instance, event.key === 'Home' ? 0 : instance.active - 8);
      break;
    case 'End':
    case 'PageDown':
      event.preventDefault();
      setActive(instance, event.key === 'End' ? options.length - 1 : instance.active + 8);
      break;
    case 'Enter':
    case ' ':
      event.preventDefault();
      if (options[instance.active]) choose(instance, options[instance.active]);
      close();
      break;
    case 'Escape':
      event.preventDefault();
      event.stopPropagation();
      close();
      break;
    case 'Tab':
      close(false);
      break;
    default:
      if (event.key.length === 1 && !event.ctrlKey && !event.metaKey) {
        const index = typeahead(instance, event.key);
        if (index >= 0) setActive(instance, index);
      }
  }
}

function enhance(select: HTMLSelectElement): void {
  if (select.dataset.enhanced) return;

  select.dataset.enhanced = 'true';

  const trigger = document.createElement('button');
  trigger.type = 'button';
  trigger.className = `${select.className} select-trigger`.trim();
  trigger.setAttribute('role', 'combobox');
  trigger.setAttribute('aria-haspopup', 'listbox');
  trigger.setAttribute('aria-expanded', 'false');

  const ariaLabel = select.getAttribute('aria-label');
  const labels = Array.from(select.labels ?? []);

  if (ariaLabel) {
    trigger.setAttribute('aria-label', ariaLabel);
  } else if (labels.length > 0) {
    trigger.setAttribute('aria-labelledby', labels.map((label) => {
      label.id ||= `select-label-${++uid}`;
      return label.id;
    }).join(' '));
  }

  // A click on the <label> should open the themed menu, not focus the hidden select.
  labels.forEach((label) => label.addEventListener('click', (event) => {
    event.preventDefault();
    trigger.focus();
  }));

  const label = document.createElement('span');
  label.className = 'select-value';
  trigger.append(label, icon('chevron-down', 'select-chevron'));

  const instance: Instance = { select, trigger, label, pop: null, active: 0 };

  select.className = 'sr-only';
  select.tabIndex = -1;
  select.setAttribute('aria-hidden', 'true');
  select.after(trigger);
  renderIcons(trigger);

  // Mirror programmatic changes made by other scripts.
  Object.defineProperty(select, 'value', {
    configurable: true,
    get() { return valueDescriptor.get!.call(this); },
    set(value: string) { valueDescriptor.set!.call(this, value); sync(instance); },
  });
  Object.defineProperty(select, 'selectedIndex', {
    configurable: true,
    get() { return indexDescriptor.get!.call(this); },
    set(value: number) { indexDescriptor.set!.call(this, value); sync(instance); },
  });
  new MutationObserver(() => sync(instance)).observe(select, {
    subtree: true, childList: true, characterData: true, attributes: true,
    attributeFilter: ['disabled', 'selected', 'hidden', 'label', 'value'],
  });
  select.addEventListener('change', () => sync(instance));
  select.form?.addEventListener('reset', () => setTimeout(() => sync(instance)));

  trigger.addEventListener('click', () => (open === instance ? close() : openList(instance)));
  trigger.addEventListener('keydown', (event) => onKeydown(instance, event));
  trigger.addEventListener('blur', () => {
    // Focus left for something other than the list itself.
    setTimeout(() => {
      if (open === instance && document.activeElement !== trigger) close(false);
    });
  });

  sync(instance);
}

export function enhanceSelects(root: ParentNode = document): void {
  root.querySelectorAll<HTMLSelectElement>('select:not([multiple]):not([data-native]):not([size])').forEach(enhance);
}

document.addEventListener('pointerdown', (event) => {
  if (!open) return;
  const target = event.target as Node;
  if (open.pop?.contains(target) || open.trigger.contains(target)) return;
  close(false);
});

window.addEventListener('blur', () => close(false));
