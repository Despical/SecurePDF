/*
 * A small colour picker that opens inside the selection toolbar: a
 * saturation and brightness square, a hue slider, a hex field and, where the
 * browser has one, an eyedropper. Built here instead of the browser's own
 * dialog, which looks different everywhere and covers the page.
 */
import { t } from './i18n';
import { renderIcons } from './icons';

interface Hsv { h: number; s: number; v: number }

interface EyeDropperApi { open(): Promise<{ sRGBHex: string }> }

declare global {
  interface Window { EyeDropper?: new () => EyeDropperApi }
}

export function isHex(value: string): boolean {
  return /^#[0-9a-f]{6}$/i.test(value);
}

let probe: CanvasRenderingContext2D | null = null;

/** Any CSS colour (oklch included) as sRGB bytes, read back from a one pixel canvas. */
function toRgb(color: string): [number, number, number] {
  probe ??= document.createElement('canvas').getContext('2d', { willReadFrequently: true });
  if (!probe) return [0, 0, 0];
  probe.clearRect(0, 0, 1, 1);
  probe.fillStyle = '#000';
  probe.fillStyle = color;
  probe.fillRect(0, 0, 1, 1);
  const [r, g, b] = probe.getImageData(0, 0, 1, 1).data;
  return [r, g, b];
}

function luminance(color: string): number {
  const [r, g, b] = toRgb(color).map((value) => {
    const channel = value / 255;
    return channel <= 0.04045 ? channel / 12.92 : ((channel + 0.055) / 1.055) ** 2.4;
  });
  return 0.2126 * r + 0.7152 * g + 0.0722 * b;
}

/** The background a swatch sits on: the first ancestor that paints one. */
export function surfaceOf(element: Element): string {
  for (let node: Element | null = element; node; node = node.parentElement) {
    const background = getComputedStyle(node).backgroundColor;
    if (background && background !== 'transparent' && !/rgba\(.*,\s*0\)$/.test(background) && !/\/\s*0\)$/.test(background)) return background;
  }
  return '#ffffff';
}

/** Whether a colour is too close to its background to see, like black on a dark menu. */
export function blendsIn(color: string, background: string): boolean {
  const [light, dark] = [luminance(color), luminance(background)].sort((a, b) => b - a);
  return (light + 0.05) / (dark + 0.05) < 1.6;
}

function hexToHsv(hex: string): Hsv {
  const r = parseInt(hex.slice(1, 3), 16) / 255;
  const g = parseInt(hex.slice(3, 5), 16) / 255;
  const b = parseInt(hex.slice(5, 7), 16) / 255;
  const max = Math.max(r, g, b);
  const delta = max - Math.min(r, g, b);
  let h = 0;

  if (delta) {
    if (max === r) h = ((g - b) / delta) % 6;
    else if (max === g) h = (b - r) / delta + 2;
    else h = (r - g) / delta + 4;
  }

  return { h: (h * 60 + 360) % 360, s: max ? delta / max : 0, v: max };
}

function hsvToHex({ h, s, v }: Hsv): string {
  const f = (n: number): string => {
    const k = (n + h / 60) % 6;
    const value = v - v * s * Math.max(0, Math.min(k, 4 - k, 1));
    return Math.round(value * 255).toString(16).padStart(2, '0');
  };
  return `#${f(5)}${f(3)}${f(1)}`;
}

export class ColorPicker {
  readonly element: HTMLElement;
  private hsv: Hsv = { h: 0, s: 1, v: 1 };
  private readonly area: HTMLElement;
  private readonly areaThumb: HTMLElement;
  private readonly hue: HTMLElement;
  private readonly hueThumb: HTMLElement;
  private readonly hex: HTMLInputElement;
  private readonly preview: HTMLElement;
  private readonly recent: HTMLElement;

  constructor(private readonly onPick: (hex: string) => void) {
    const element = document.createElement('div');
    element.className = 'cp';
    element.hidden = true;
    element.innerHTML = `
      <div class="cp-area" tabindex="0" role="slider" aria-label="${t('selection.picker.shade')}"><span class="cp-area-thumb"></span></div>
      <div class="cp-hue" tabindex="0" role="slider" aria-label="${t('selection.picker.hue')}" aria-valuemin="0" aria-valuemax="360"><span class="cp-hue-thumb"></span></div>
      <div class="cp-row">
        <span class="cp-preview"></span>
        <label class="cp-hex"><span>#</span><input maxlength="7" spellcheck="false" autocomplete="off" aria-label="Hex"></label>
        <button type="button" class="cp-icon" data-eyedropper title="${t('selection.picker.eyedropper')}" aria-label="${t('selection.picker.eyedropper')}" hidden><i data-lucide="pipette" class="size-4"></i></button>
      </div>
      <div class="cp-recent"></div>
      <button type="button" class="btn btn-primary btn-sm w-full" data-apply><i data-lucide="check" class="size-3.5"></i><span>${t('selection.picker.apply')}</span></button>`;

    this.element = element;
    this.area = element.querySelector('.cp-area')!;
    this.areaThumb = element.querySelector('.cp-area-thumb')!;
    this.hue = element.querySelector('.cp-hue')!;
    this.hueThumb = element.querySelector('.cp-hue-thumb')!;
    this.hex = element.querySelector('.cp-hex input')!;
    this.preview = element.querySelector('.cp-preview')!;
    this.recent = element.querySelector('.cp-recent')!;
    renderIcons(element);

    this.drag(this.area, (x, y) => {
      this.hsv.s = x;
      this.hsv.v = 1 - y;
    });
    this.drag(this.hue, (x) => {
      this.hsv.h = x * 360;
    });

    this.area.addEventListener('keydown', (event) => this.nudge(event, 'area'));
    this.hue.addEventListener('keydown', (event) => this.nudge(event, 'hue'));

    this.hex.addEventListener('input', () => {
      const value = `#${this.hex.value.replace(/[^0-9a-f]/gi, '').slice(0, 6)}`;
      if (isHex(value)) {
        this.hsv = hexToHsv(value);
        this.paint(false);
      }
    });
    this.hex.addEventListener('keydown', (event) => {
      if (event.key === 'Enter') {
        event.preventDefault();
        this.apply();
      }
    });

    const dropper = element.querySelector<HTMLButtonElement>('[data-eyedropper]')!;
    dropper.hidden = typeof window.EyeDropper !== 'function';
    dropper.addEventListener('click', async () => {
      try {
        const result = await new window.EyeDropper!().open();
        this.hsv = hexToHsv(result.sRGBHex.slice(0, 7));
        this.paint();
      } catch {
        /* cancelled */
      }
    });

    this.recent.addEventListener('click', (event) => {
      const color = (event.target as Element).closest<HTMLElement>('[data-recent]')?.dataset.recent;
      if (!color) return;
      this.hsv = hexToHsv(color);
      this.paint();
    });

    element.querySelector('[data-apply]')!.addEventListener('click', () => this.apply());
  }

  get open(): boolean {
    return !this.element.hidden;
  }

  show(color: string, recent: string[]): void {
    this.hsv = hexToHsv(isHex(color) ? color : '#14b8a6');
    this.recent.replaceChildren(...recent.filter(isHex).map((hex) => {
      const swatch = document.createElement('button');
      swatch.type = 'button';
      swatch.className = 'cp-swatch';
      swatch.dataset.recent = hex;
      swatch.style.setProperty('--c', hex);
      swatch.title = hex.toUpperCase();
      swatch.setAttribute('aria-label', hex.toUpperCase());
      return swatch;
    }));
    this.recent.hidden = this.recent.childElementCount === 0;
    this.element.hidden = false;
    const surface = surfaceOf(this.recent);
    this.recent.querySelectorAll<HTMLElement>('.cp-swatch').forEach((swatch) => {
      swatch.classList.toggle('is-faint', blendsIn(swatch.dataset.recent!, surface));
    });
    this.paint();
    this.area.focus({ preventScroll: true });
  }

  hide(): void {
    this.element.hidden = true;
  }

  private apply(): void {
    this.onPick(hsvToHex(this.hsv));
  }

  private paint(updateField = true): void {
    const color = hsvToHex(this.hsv);
    this.element.style.setProperty('--cp-hue', `hsl(${this.hsv.h} 100% 50%)`);
    this.element.style.setProperty('--cp-color', color);
    this.areaThumb.style.left = `${this.hsv.s * 100}%`;
    this.areaThumb.style.top = `${(1 - this.hsv.v) * 100}%`;
    this.hueThumb.style.left = `${(this.hsv.h / 360) * 100}%`;
    this.hue.setAttribute('aria-valuenow', String(Math.round(this.hsv.h)));
    this.preview.style.background = color;
    if (updateField) this.hex.value = color.slice(1).toUpperCase();
  }

  /** Follows the pointer over a square or a bar, as fractions 0..1. */
  private drag(target: HTMLElement, move: (x: number, y: number) => void): void {
    const update = (event: PointerEvent): void => {
      const box = target.getBoundingClientRect();
      const x = Math.min(1, Math.max(0, (event.clientX - box.left) / box.width));
      const y = Math.min(1, Math.max(0, (event.clientY - box.top) / box.height));
      move(x, y);
      this.paint();
    };

    target.addEventListener('pointerdown', (event) => {
      event.preventDefault();
      target.focus({ preventScroll: true });
      target.setPointerCapture(event.pointerId);
      target.classList.add('is-dragging');
      update(event);
    });
    target.addEventListener('pointermove', (event) => {
      if (target.hasPointerCapture(event.pointerId)) update(event);
    });
    const stop = (event: PointerEvent): void => {
      if (target.hasPointerCapture(event.pointerId)) target.releasePointerCapture(event.pointerId);
      target.classList.remove('is-dragging');
    };
    target.addEventListener('pointerup', stop);
    target.addEventListener('pointercancel', stop);
  }

  private nudge(event: KeyboardEvent, part: 'area' | 'hue'): void {
    const step = event.shiftKey ? 0.1 : 0.01;
    const keys: Record<string, [number, number]> = { ArrowLeft: [-1, 0], ArrowRight: [1, 0], ArrowUp: [0, 1], ArrowDown: [0, -1] };
    const delta = keys[event.key];

    if (event.key === 'Enter') {
      event.preventDefault();
      this.apply();
      return;
    }

    if (!delta) return;
    event.preventDefault();
    event.stopPropagation();

    if (part === 'hue') {
      this.hsv.h = (this.hsv.h + (delta[0] || delta[1]) * step * 360 + 360) % 360;
    } else {
      this.hsv.s = Math.min(1, Math.max(0, this.hsv.s + delta[0] * step));
      this.hsv.v = Math.min(1, Math.max(0, this.hsv.v + delta[1] * step));
    }

    this.paint();
  }
}
