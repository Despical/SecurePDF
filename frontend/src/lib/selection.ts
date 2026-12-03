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
}

export class MarkStore {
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
  }
}

export interface SelectionActions {
  copy(text: string): void;
  highlight(color: string): void;
  underline(color: string): void;
  strike(color: string): void;
  find(text: string): void;
  web(text: string): void;
  quote(text: string): void;
  count(text: string): void;
}

const COLOR_KEY = 'spdf:mark-color';

export class SelectionMenu {
  private color: string;
  private text = '';
  private frame = 0;

  constructor(
    private readonly menu: HTMLElement,
    private readonly scope: HTMLElement,
    private readonly actions: SelectionActions,
  ) {
    this.color = this.storedColor();
    this.syncSwatches();

    document.addEventListener('selectionchange', () => this.schedule());
    scope.addEventListener('scroll', () => this.hide(), { passive: true });
    window.addEventListener('resize', () => this.hide());
    document.addEventListener('keydown', (event) => {
      if (event.key === 'Escape' && !this.menu.hidden) {
        this.hide();
        window.getSelection()?.removeAllRanges();
      }
    });

    // Keep the selection alive while interacting with the menu.
    menu.addEventListener('mousedown', (event) => event.preventDefault());
    menu.addEventListener('click', (event) => this.onClick(event));
  }

  private schedule(): void {
    cancelAnimationFrame(this.frame);
    this.frame = requestAnimationFrame(() => this.update());
  }

  private update(): void {
    const selection = window.getSelection();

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
  }

  private onClick(event: MouseEvent): void {
    const target = (event.target as Element).closest<HTMLElement>('[data-action], [data-color]');

    if (!target) return;

    if (target.dataset.color) {
      this.color = target.dataset.color;
      this.saveColor();
      this.syncSwatches();
      this.actions.highlight(this.color);
      this.hide();
      return;
    }

    const text = this.text;

    switch (target.dataset.action) {
      case 'copy':
        this.actions.copy(text);
        break;
      case 'highlight':
        this.actions.highlight(this.color);
        break;
      case 'underline':
        this.actions.underline(this.color);
        break;
      case 'strike':
        this.actions.strike(this.color);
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
      default:
        return;
    }

    this.hide();
  }

  private syncSwatches(): void {
    this.menu.querySelectorAll<HTMLElement>('[data-color]').forEach((swatch) => {
      swatch.setAttribute('aria-pressed', String(swatch.dataset.color === this.color));
    });
    this.menu.querySelector<HTMLElement>('[data-current-color]')?.style.setProperty('background', this.color);
  }

  private storedColor(): string {
    try {
      return localStorage.getItem(COLOR_KEY) ?? '#facc15';
    } catch {
      return '#facc15';
    }
  }

  private saveColor(): void {
    try {
      localStorage.setItem(COLOR_KEY, this.color);
    } catch {
      /* ignore */
    }
  }
}
