import { ColorPicker, isHex, blendsIn, surfaceOf } from './colorpicker';

/*
 * Floating toolbar that appears next to selected text, similar to the mini
 * toolbar of word processors, plus the local store for the marks it creates.
 * Marks live only in this browser (localStorage) and are never written into
 * the PDF.
 */

export type MarkStyle = 'highlight' | 'text' | 'underline' | 'strike';

export interface Mark {
  id: string;
  page: number;
  rects: Array<{ x: number; y: number; w: number; h: number }>;
  color: string;
  style: MarkStyle;
  text: string;
  createdAt: number;
  /** Hidden for now: not drawn and not downloaded, but kept. */
  hidden?: boolean;
  /** Text colour only: the letters are light on a dark background. Measured once from the rendered page. */
  onDark?: boolean;
}

export class MarkStore {
  /** Told about every change, e.g. to keep a copy's marks on the server. */
  static onSave: ((store: MarkStore) => void) | null = null;
  private readonly key: string;
  private marks: Mark[];

  constructor(documentId: string) {
    this.key = `spdf:marks:${documentId}`;
    this.marks = this.load();
  }

  all(): Mark[] {
    return [...this.marks].sort((a, b) => a.page - b.page || a.rects[0].y - b.rects[0].y);
  }

  forPage(page: number): Mark[] {
    return this.marks.filter((mark) => mark.page === page);
  }

  add(mark: Omit<Mark, 'id' | 'createdAt'>): void {
    this.marks.push({ ...mark, id: crypto.randomUUID(), createdAt: Date.now() });
    this.save();
  }

  toggle(id: string): boolean {
    const mark = this.marks.find((candidate) => candidate.id === id);
    if (!mark) return false;
    mark.hidden = !mark.hidden;
    this.save();
    return !mark.hidden;
  }

  /** Takes over a mark from another store as it is, id included. */
  import(mark: Mark): void {
    this.marks.push(mark);
    this.save();
  }

  /** Puts the given marks where one mark was, e.g. the two halves left after erasing its middle. */
  replace(id: string, parts: Array<Omit<Mark, 'id' | 'createdAt'>>): void {
    const old = this.marks.find((mark) => mark.id === id);
    if (!old) return;
    this.marks = this.marks.filter((mark) => mark !== old);
    this.marks.push(...parts.map((part) => ({ ...part, id: crypto.randomUUID(), createdAt: old.createdAt })));
    this.save();
  }

  /** Stores what was measured about a mark, without moving it in the list. */
  note(id: string, patch: Pick<Mark, 'onDark'>): void {
    const mark = this.marks.find((candidate) => candidate.id === id);
    if (!mark) return;
    Object.assign(mark, patch);
    this.save();
  }

  remove(id: string): void {
    this.marks = this.marks.filter((mark) => mark.id !== id);
    this.save();
  }

  clear(): void {
    this.marks = [];
    this.save();
  }

  private load(): Mark[] {
    try {
      const parsed = JSON.parse(localStorage.getItem(this.key) ?? '[]');
      return Array.isArray(parsed) ? parsed : [];
    } catch {
      return [];
    }
  }

  private save(): void {
    try {
      if (this.marks.length) localStorage.setItem(this.key, JSON.stringify(this.marks));
      else localStorage.removeItem(this.key);
    } catch {
      /* storage disabled */
    }
    MarkStore.onSave?.(this);
  }
}

export interface SelectionActions {
  copy(text: string): void;
  mark(style: MarkStyle, color: string): void;
  find(text: string): void;
  web(text: string): void;
  quote(text: string): void;
  count(text: string): void;
  /** Whether the selected text has any of the user's marks on it. */
  hasMarks(): boolean;
  /** Removes the user's marks from the selected text. */
  erase(): void;
}

const COLOR_KEY = 'spdf:mark-color';
const STYLE_KEY = 'spdf:mark-style';
const PALETTE_KEY = 'spdf:mark-palette';
const PALETTE_SIZE = 6;
const STYLES: MarkStyle[] = ['highlight', 'text', 'underline', 'strike'];

export class SelectionMenu {
  private color: string;
  private style: MarkStyle;
  private text = '';
  private frame = 0;
  private savedRange: Range | null = null;
  private readonly picker: ColorPicker;
  private palette: string[];
  /** Names of the built-in colours, read from the markup; picked colours show their hex code. */
  private readonly names = new Map<string, string>();

  constructor(
    private readonly menu: HTMLElement,
    private readonly scope: HTMLElement,
    private readonly actions: SelectionActions,
  ) {
    this.color = this.stored(COLOR_KEY) ?? '#facc15';
    const style = this.stored(STYLE_KEY) as MarkStyle | null;
    this.style = style && STYLES.includes(style) ? style : 'highlight';
    this.picker = new ColorPicker((color) => this.pickCustom(color));
    menu.append(this.picker.element);
    const presets = Array.from(menu.querySelectorAll<HTMLElement>('[data-color]'), (swatch) => {
      this.names.set(swatch.dataset.color!, swatch.title);
      return swatch.dataset.color!;
    });
    this.palette = this.storedPalette() ?? presets;
    this.renderPalette();
    this.syncSwatches();

    // The picker panel takes focus: keep the selection to apply the colour to,
    // and keep the menu open (update() leaves it alone while a range is saved).
    const custom = menu.querySelector<HTMLElement>('[data-custom-color]');
    custom?.addEventListener('click', (event) => {
      event.preventDefault();

      if (this.picker.open) {
        this.closePicker();
        this.restoreRange();
        return;
      }

      const selection = window.getSelection();
      this.savedRange = selection && selection.rangeCount ? selection.getRangeAt(0).cloneRange() : null;
      const presets = new Set(this.names.keys());
      this.picker.show(this.color, this.palette.filter((color) => !presets.has(color)));
      custom.setAttribute('aria-expanded', 'true');
      this.fit();
    });
    // Leaving the picker without a choice: forget the saved selection on the next interaction.
    document.addEventListener('pointerdown', (event) => {
      if (this.savedRange && !menu.contains(event.target as Node)) {
        this.savedRange = null;
        this.hide();
      }
    }, true);

    document.addEventListener('selectionchange', () => this.schedule());
    scope.addEventListener('scroll', () => this.hide(), { passive: true });
    window.addEventListener('resize', () => this.hide());
    document.addEventListener('keydown', (event) => {
      if (event.key === 'Escape' && !this.menu.hidden) {
        this.hide();
        window.getSelection()?.removeAllRanges();
      }
    });

    // Keep the selection alive while interacting with the menu (the picker's hex field still takes focus).
    menu.addEventListener('mousedown', (event) => {
      if (!(event.target as Element).closest('.cp input')) event.preventDefault();
    });
    menu.addEventListener('click', (event) => this.onClick(event));
  }

  private schedule(): void {
    cancelAnimationFrame(this.frame);
    this.frame = requestAnimationFrame(() => this.update());
  }

  private update(): void {
    const selection = window.getSelection();

    if (this.savedRange) return;

    if (!selection || selection.isCollapsed || selection.rangeCount === 0) {
      this.hide();
      return;
    }

    const range = selection.getRangeAt(0);
    const node = range.commonAncestorContainer;
    const element = node.nodeType === Node.ELEMENT_NODE ? node as Element : node.parentElement;

    if (!element || !this.scope.contains(element) || !element.closest('.textLayer, .pdfViewer')) {
      this.hide();
      return;
    }

    const text = selection.toString().trim();

    if (!text) {
      this.hide();
      return;
    }

    this.text = text;
    const erase = this.menu.querySelector<HTMLElement>('[data-action="erase"]');
    if (erase) erase.hidden = !this.actions.hasMarks();
    this.show(range);
  }

  private show(range: Range): void {
    const rects = Array.from(range.getClientRects()).filter((rect) => rect.width > 0 && rect.height > 0);

    if (rects.length === 0) {
      this.hide();
      return;
    }

    const first = rects[0];
    const last = rects[rects.length - 1];
    const bounds = range.getBoundingClientRect();

    this.menu.hidden = false;
    const width = this.menu.offsetWidth;
    const height = this.menu.offsetHeight;
    const margin = 10;

    // Prefer above the start of the selection, centred on its bounding box.
    let left = bounds.left + bounds.width / 2 - width / 2;
    let top = first.top - height - margin;

    if (top < 64) {
      top = last.bottom + margin;
    }

    left = Math.min(Math.max(8, left), window.innerWidth - width - 8);
    top = Math.min(Math.max(8, top), window.innerHeight - height - 8);

    this.menu.style.left = `${left}px`;
    this.menu.style.top = `${top}px`;
    this.menu.dataset.length = String(this.text.length);
  }

  hide(): void {
    this.menu.hidden = true;
    this.closePicker();
  }

  private closePicker(): void {
    if (!this.picker.open) return;
    this.picker.hide();
    this.menu.querySelector('[data-custom-color]')?.setAttribute('aria-expanded', 'false');
  }

  /** Keeps the menu on screen after it grew. */
  private fit(): void {
    const box = this.menu.getBoundingClientRect();
    if (box.bottom > window.innerHeight - 8) this.menu.style.top = `${Math.max(8, window.innerHeight - box.height - 8)}px`;
    if (box.right > window.innerWidth - 8) this.menu.style.left = `${Math.max(8, window.innerWidth - box.width - 8)}px`;
  }

  /** A colour from the picker: remembered in the palette and applied to the saved selection. */
  private pickCustom(color: string): void {
    this.color = color;
    this.store(COLOR_KEY, this.color);
    // A picked colour goes to the front of the palette; the last one makes room.
    this.palette = [this.color, ...this.palette.filter((other) => other !== this.color)].slice(0, PALETTE_SIZE);
    this.store(PALETTE_KEY, JSON.stringify(this.palette));
    this.renderPalette();
    this.syncSwatches();

    if (this.restoreRange()) this.actions.mark(this.style, this.color);

    this.hide();
  }

  /** Selects the saved range again, if there is one. */
  private restoreRange(): boolean {
    if (!this.savedRange) return false;
    const selection = window.getSelection();
    selection?.removeAllRanges();
    selection?.addRange(this.savedRange);
    this.savedRange = null;
    return true;
  }

  private onClick(event: MouseEvent): void {
    const target = (event.target as Element).closest<HTMLElement>('[data-action], [data-color]');

    if (!target) return;

    // The picker may have taken the selection away; the toolbar acts on the saved one.
    this.closePicker();
    this.restoreRange();

    // A preset colour applies the current style right away.
    if (target.dataset.color) {
      this.color = target.dataset.color;
      this.store(COLOR_KEY, this.color);
      this.syncSwatches();
      this.actions.mark(this.style, this.color);
      this.hide();
      return;
    }

    const text = this.text;
    const action = target.dataset.action ?? '';

    if ((STYLES as string[]).includes(action)) {
      this.style = action as MarkStyle;
      this.store(STYLE_KEY, this.style);
      this.syncSwatches();
      this.actions.mark(this.style, this.color);
      this.hide();
      return;
    }

    switch (action) {
      case 'copy':
        this.actions.copy(text);
        break;
      case 'find':
        this.actions.find(text);
        break;
      case 'web':
        this.actions.web(text);
        break;
      case 'quote':
        this.actions.quote(text);
        break;
      case 'count':
        this.actions.count(text);
        return;
      case 'erase':
        this.actions.erase();
        break;
      default:
        return;
    }

    this.hide();
  }

  private storedPalette(): string[] | null {
    try {
      const list = JSON.parse(this.stored(PALETTE_KEY) ?? 'null') as unknown;
      if (!Array.isArray(list)) return null;
      const colors = list.filter((color): color is string => typeof color === 'string' && isHex(color));
      return colors.length ? colors.slice(0, PALETTE_SIZE) : null;
    } catch {
      return null;
    }
  }

  private renderPalette(): void {
    const custom = this.menu.querySelector<HTMLElement>('[data-custom-color]');
    const row = custom?.parentElement;
    if (!custom || !row) return;

    row.querySelectorAll('[data-color]').forEach((swatch) => swatch.remove());

    for (const color of this.palette) {
      const swatch = document.createElement('button');
      swatch.type = 'button';
      swatch.className = 'swatch';
      swatch.dataset.color = color;
      swatch.style.setProperty('--c', color);
      const name = this.names.get(color) ?? color.toUpperCase();
      swatch.title = name;
      swatch.setAttribute('aria-label', name);
      row.insertBefore(swatch, custom);
    }
  }

  private syncSwatches(): void {
    let preset = false;

    const surface = surfaceOf(this.menu);

    this.menu.querySelectorAll<HTMLElement>('[data-color]').forEach((swatch) => {
      const on = swatch.dataset.color === this.color;
      preset ||= on;
      swatch.setAttribute('aria-pressed', String(on));
      // A colour close to the menu's own (black on dark, white on light) gets an outline.
      swatch.classList.toggle('is-faint', blendsIn(swatch.dataset.color!, surface));
    });

    const custom = this.menu.querySelector<HTMLElement>('[data-custom-color]');

    if (custom) {
      custom.toggleAttribute('data-active', !preset);
      custom.style.setProperty('--c', preset ? '' : this.color);
    }

    this.menu.querySelectorAll<HTMLElement>('[data-style]').forEach((button) => {
      const on = button.dataset.style === this.style;
      button.setAttribute('aria-pressed', String(on));
      button.style.setProperty('--c', this.color);
    });
  }

  private stored(key: string): string | null {
    try {
      return localStorage.getItem(key);
    } catch {
      return null;
    }
  }

  private store(key: string, value: string): void {
    try {
      localStorage.setItem(key, value);
    } catch {
      /* ignore */
    }
  }
}
