import '../styles/app.css';
import '../styles/viewer.css';
import * as pdfjs from 'pdfjs-dist/legacy/build/pdf.mjs';
import { EventBus, LinkTarget, PDFFindController, PDFLinkService, PDFViewer, ScrollMode } from 'pdfjs-dist/legacy/web/pdf_viewer.mjs';
import workerUrl from 'pdfjs-dist/legacy/build/pdf.worker.min.mjs?url';
import { initCommon, toast, copyText, confirmDialog } from '../lib/ui';
import { formatBytes, formatDate, relativeTime, t } from '../lib/i18n';
import { request, saveResponse, ApiError, findUpload, rememberUpload, viewerPath } from '../lib/api';
import { initShareDialog } from '../lib/share';
import { renderIcons } from '../lib/icons';
import { SelectionMenu, MarkStore, type Mark } from '../lib/selection';

initCommon();

pdfjs.GlobalWorkerOptions.workerSrc = workerUrl;

const app = document.querySelector<HTMLElement>('#app')!;
const doc = {
  id: app.dataset.id!,
  fileUrl: app.dataset.fileUrl!,
  downloadUrl: app.dataset.downloadUrl!,
  token: app.dataset.token!,
  name: app.dataset.name!,
  shareUrl: app.dataset.shareUrl!,
};

const container = document.querySelector<HTMLDivElement>('#viewerContainer')!;
const viewerElement = document.querySelector<HTMLDivElement>('#viewer')!;

/* ------------------------------------------------------------------ */
/* PDF.js setup                                                        */
/* ------------------------------------------------------------------ */

const eventBus = new EventBus();
const linkService = new PDFLinkService({
  eventBus,
  externalLinkTarget: LinkTarget.BLANK,
  externalLinkRel: 'noopener noreferrer nofollow',
});
const findController = new PDFFindController({ eventBus, linkService });
const viewer = new PDFViewer({
  container,
  viewer: viewerElement,
  eventBus,
  linkService,
  findController,
  removePageBorders: true,
  textLayerMode: 1,
  // Links are rendered, forms are shown as static content and nothing can be edited.
  annotationMode: pdfjs.AnnotationMode.ENABLE,
  annotationEditorMode: pdfjs.AnnotationEditorType.DISABLE,
  enableAutoLinking: false,
  supportsPinchToZoom: true,
});
linkService.setViewer(viewer);

const assets = '/dist/pdfjs/';

const pageInput = document.querySelector<HTMLInputElement>('#page-number')!;
const pageCount = document.querySelector<HTMLElement>('#page-count')!;
const zoomSelect = document.querySelector<HTMLSelectElement>('#zoom-select')!;
const progress = document.querySelector<HTMLElement>('#load-progress')!;

let pdfDocument: pdfjs.PDFDocumentProxy | null = null;
let pdfLoading: pdfjs.PDFDocumentLoadingTask | null = null;

function loadPdf(url: string, httpHeaders?: Record<string, string>): pdfjs.PDFDocumentLoadingTask {
  return pdfjs.getDocument({
    url,
    httpHeaders,
    cMapUrl: `${assets}cmaps/`,
    cMapPacked: true,
    standardFontDataUrl: `${assets}standard_fonts/`,
    wasmUrl: `${assets}wasm/`,
    iccUrl: `${assets}iccs/`,
    enableXfa: false,
    // Warnings only say that an action we removed on purpose is gone; real problems are still reported.
    verbosity: pdfjs.VerbosityLevel.ERRORS,
    disableAutoFetch: true,
    rangeChunkSize: 256 * 1024,
  });
}

/** Loads the PDF into the viewer; also used again after the uploader changes the pages. */
async function openPdf(url: string): Promise<void> {
  const loading = loadPdf(url);

  loading.onProgress = ({ loaded, total }: { loaded: number; total: number }) => {
    if (total) progress.style.width = `${Math.min(100, (loaded / total) * 100)}%`;
  };

  const pdf = await loading.promise;
  const previous = pdfLoading;
  pdfLoading = loading;
  const page = viewer.currentPageNumber || 1;
  const scale = viewer.currentScaleValue;
  const pageView = previous ? viewer.getPageView(page - 1) : undefined;
  const offset = pageView ? container.scrollTop - pageView.div.offsetTop : 0;
  const railScroll = thumbList.scrollTop;
  pdfDocument = pdf;
  viewer.setDocument(pdf);
  linkService.setDocument(pdf, null);
  pageCount.textContent = String(pdf.numPages);
  pageInput.max = String(pdf.numPages);
  document.querySelector('#thumb-count')!.textContent = String(pdf.numPages);
  document.querySelector('#viewer-loading')?.remove();
  progress.parentElement?.classList.add('opacity-0');

  if (!railMode) {
    buildThumbnails(pdf, Array.from({ length: Math.min(pdf.numPages, 500) }, (_, index) => index + 1), plainEdits);
  } else if (rail) {
    labelRail();
  } else {
    void loadRail();
  }

  if (previous) {
    void previous.destroy();
    // Come back to where the reader was: same zoom, same page, same spot on it.
    eventBus.on('pagesinit', () => {
      if (scale) viewer.currentScaleValue = String(scale);
      const target = Math.min(page, pdf.numPages);
      viewer.currentPageNumber = target;
      const restored = viewer.getPageView(target - 1);
      if (restored && target === page) container.scrollTop = restored.div.offsetTop + offset;
      thumbList.scrollTop = railScroll;
    }, { once: true });
  }
}

openPdf(doc.fileUrl).catch((error: Error) => {
  console.error(error);
  const box = document.querySelector<HTMLElement>('#viewer-loading');

  if (box) {
    box.innerHTML = '';
    const message = document.createElement('div');
    message.className = 'text-center';
    message.innerHTML = '<i data-lucide="file-x" class="mx-auto size-10 text-rose-500"></i><p class="mt-3 text-sm"></p>';
    message.querySelector('p')!.textContent = t('viewer.load-failed');
    box.append(message);
    renderIcons(box);
  }
});

eventBus.on('pagesinit', () => {
  viewer.currentScaleValue = window.innerWidth < 768 ? 'page-width' : 'auto';
  applyQuoteFromHash();
});

eventBus.on('pagechanging', ({ pageNumber }: { pageNumber: number }) => {
  pageInput.value = String(pageNumber);
  document.querySelector<HTMLButtonElement>('#prev-page')!.disabled = pageNumber <= 1;
  document.querySelector<HTMLButtonElement>('#next-page')!.disabled = pageNumber >= viewer.pagesCount;
  highlightThumbnail(pageNumber);
});

eventBus.on('scalechanging', ({ scale, presetValue }: { scale: number; presetValue?: string }) => {
  const value = presetValue ?? String(scale);
  const option = Array.from(zoomSelect.options).find((item) => item.value === value);

  if (option) {
    zoomSelect.value = value;
  } else {
    const custom = zoomSelect.querySelector<HTMLOptionElement>('option[data-custom]')!;
    custom.hidden = false;
    custom.value = String(scale);
    custom.textContent = `${Math.round(scale * 100)}%`;
    zoomSelect.value = custom.value;
  }
});

/* ------------------------------------------------------------------ */
/* Toolbar                                                             */
/* ------------------------------------------------------------------ */

const ZOOM_STEPS = [0.25, 0.33, 0.5, 0.67, 0.75, 0.9, 1, 1.1, 1.25, 1.5, 1.75, 2, 2.5, 3, 4, 5];

function zoom(direction: 1 | -1): void {
  const current = viewer.currentScale;
  const next = direction > 0
    ? ZOOM_STEPS.find((step) => step > current + 0.001) ?? ZOOM_STEPS.at(-1)!
    : [...ZOOM_STEPS].reverse().find((step) => step < current - 0.001) ?? ZOOM_STEPS[0];
  viewer.currentScale = next;
}

document.querySelector('#zoom-in')!.addEventListener('click', () => zoom(1));
document.querySelector('#zoom-out')!.addEventListener('click', () => zoom(-1));
document.querySelectorAll<HTMLElement>('[data-mobile-zoom]').forEach((button) => {
  button.addEventListener('click', () => zoom(button.dataset.mobileZoom === '1' ? 1 : -1));
});
zoomSelect.addEventListener('change', () => {
  viewer.currentScaleValue = zoomSelect.value;
});

document.querySelector('#prev-page')!.addEventListener('click', () => viewer.previousPage());
document.querySelector('#next-page')!.addEventListener('click', () => viewer.nextPage());
function clampPage(value: number): number {
  return Math.min(Math.max(1, Math.round(value) || 1), Math.max(1, viewer.pagesCount));
}

function goToTypedPage(): void {
  const page = clampPage(Number(pageInput.value));
  pageInput.value = String(page);
  viewer.currentPageNumber = page;
}

pageInput.addEventListener('change', goToTypedPage);
pageInput.addEventListener('blur', goToTypedPage);
pageInput.addEventListener('keydown', (event) => {
  if (event.key === 'ArrowUp' || event.key === 'ArrowDown') {
    // Step from the nearest valid page, so 0 or 99 on a 5 page file lands on 1 or 5.
    event.preventDefault();
    const typed = Number(pageInput.value);
    const inRange = typed >= 1 && typed <= viewer.pagesCount;
    const step = event.key === 'ArrowUp' ? 1 : -1;
    pageInput.value = String(clampPage(inRange ? typed + step : typed));
    goToTypedPage();
  } else if (event.key === 'Enter') {
    event.preventDefault();
    goToTypedPage();
    pageInput.select();
  }
});

document.querySelector('#rotate')?.addEventListener('click', () => {
  viewer.pagesRotation = (viewer.pagesRotation + 90) % 360;
});

document.querySelector('#invert-pages')?.addEventListener('click', (event) => {
  const enabled = document.documentElement.classList.toggle('invert-pages');
  (event.currentTarget as HTMLElement).setAttribute('aria-checked', String(enabled));
});

/* "More" menu */
const moreToggle = document.querySelector<HTMLButtonElement>('#more-toggle')!;
const moreMenu = document.querySelector<HTMLElement>('#more-menu')!;

function setMore(open: boolean): void {
  moreMenu.hidden = !open;
  moreToggle.setAttribute('aria-expanded', String(open));
  if (open) moreMenu.querySelector<HTMLElement>('.menu-item')?.focus({ preventScroll: true });
}

moreToggle.addEventListener('click', () => setMore(moreMenu.hidden !== false));
moreMenu.addEventListener('click', (event) => {
  // Toggles stay open so their state change is visible.
  if ((event.target as Element).closest('.menu-item:not([role=menuitemcheckbox]):not([data-theme-toggle]):not(#rotate)')) setMore(false);
});
document.addEventListener('pointerdown', (event) => {
  if (!moreMenu.hidden && !(event.target as Element).closest('#more-menu, #more-toggle')) setMore(false);
});
moreMenu.addEventListener('keydown', (event) => {
  const items = Array.from(moreMenu.querySelectorAll<HTMLElement>('.menu-item')).filter((item) => item.offsetParent);
  const index = items.indexOf(document.activeElement as HTMLElement);

  if (event.key === 'Escape') {
    setMore(false);
    moreToggle.focus();
  } else if (event.key === 'ArrowDown' || event.key === 'ArrowUp') {
    event.preventDefault();
    items[(index + (event.key === 'ArrowDown' ? 1 : -1) + items.length) % items.length]?.focus();
  }
});

/* Presentation: the document alone, full screen, one page at a time */
const stage = container.parentElement!;
let beforePresenting: { scale: string; scroll: number } | null = null;

function present(): void {
  if (!document.fullscreenElement) void stage.requestFullscreen().catch(() => undefined);
}

document.querySelectorAll('[data-present]').forEach((button) => button.addEventListener('click', present));

document.addEventListener('fullscreenchange', () => {
  const presenting = document.fullscreenElement === stage;
  stage.classList.toggle('presenting', presenting);

  if (presenting) {
    beforePresenting = { scale: viewer.currentScaleValue, scroll: viewer.scrollMode };
    const page = viewer.currentPageNumber;
    viewer.scrollMode = ScrollMode.PAGE;
    viewer.currentScaleValue = 'page-fit';
    viewer.currentPageNumber = page;
  } else if (beforePresenting) {
    const page = viewer.currentPageNumber;
    viewer.scrollMode = beforePresenting.scroll;
    viewer.currentScaleValue = beforePresenting.scale;
    viewer.currentPageNumber = page;
    beforePresenting = null;
  }
});

window.addEventListener('resize', () => {
  if (stage.classList.contains('presenting')) viewer.currentScaleValue = 'page-fit';
});

container.addEventListener('click', (event) => {
  if (!stage.classList.contains('presenting') || (event.target as Element).closest('a')) return;
  if (event.clientX < window.innerWidth / 3) viewer.previousPage(); else viewer.nextPage();
});

/* Save the current page as an image */
document.querySelector('[data-snapshot]')?.addEventListener('click', async () => {
  if (!pdfDocument) return;

  const number = viewer.currentPageNumber;
  const page = await pdfDocument.getPage(number);
  const viewport = page.getViewport({ scale: 2, rotation: (page.rotate + viewer.pagesRotation) % 360 });
  const canvas = document.createElement('canvas');
  canvas.width = Math.floor(viewport.width);
  canvas.height = Math.floor(viewport.height);
  await page.render({ canvas, viewport }).promise;

  canvas.toBlob((blob) => {
    if (!blob) return;
    const url = URL.createObjectURL(blob);
    const anchor = document.createElement('a');
    anchor.href = url;
    anchor.download = `${doc.name.replace(/\.pdf$/i, '')}-${number}.png`;
    anchor.click();
    setTimeout(() => URL.revokeObjectURL(url), 1000);
    toast(t('viewer.snapshot.saved', number), 'camera');
  }, 'image/png');
});

container.addEventListener('wheel', (event) => {
  if (!event.ctrlKey && !event.metaKey) return;
  event.preventDefault();
  zoom(event.deltaY < 0 ? 1 : -1);
}, { passive: false });

/* ------------------------------------------------------------------ */
/* Side panels                                                         */
/* ------------------------------------------------------------------ */

const panel = document.querySelector<HTMLElement>('#side-panel')!;
const thumbs = document.querySelector<HTMLElement>('#thumbnails')!;

const desktop = matchMedia('(width >= 64rem)');

// On wide screens the panel is part of the layout and always shown; on small
// screens it slides over the document and can be closed.
function setPanel(open: boolean): void {
  panel.hidden = !open && !desktop.matches;
  document.querySelector('#toggle-panel')?.setAttribute('aria-pressed', String(!panel.hidden));
}

let thumbsOpen = true;

// The rail slides instead of vanishing; it stays in the DOM, inert while closed.
function setThumbs(open: boolean): void {
  thumbsOpen = open;
  thumbs.classList.toggle('is-collapsed', !open);
  thumbs.inert = !open;
  app.classList.toggle('thumbs-off', !open);
  document.querySelector('#toggle-thumbs')?.setAttribute('aria-pressed', String(open));
}

// The document area changed width: let fitted zoom levels fit again.
thumbs.addEventListener('transitionend', (event) => {
  if (event.target !== thumbs || event.propertyName !== 'width') return;
  const value = viewer.currentScaleValue;
  if (pdfDocument && Number.isNaN(Number(value))) viewer.currentScaleValue = value;
});

desktop.addEventListener('change', () => setPanel(desktop.matches));

document.querySelector('#toggle-panel')!.addEventListener('click', () => setPanel(panel.hidden !== false));
document.querySelector('#toggle-thumbs')?.addEventListener('click', () => setThumbs(!thumbsOpen));
document.querySelectorAll('[data-close-panel]').forEach((button) => button.addEventListener('click', () => setPanel(false)));

if (window.innerWidth < 1024) {
  setPanel(false);
  setThumbs(false);
}

function showTab(name: string): void {
  setPanel(true);
  document.querySelectorAll<HTMLElement>('[data-tab]').forEach((tab) => {
    const active = tab.dataset.tab === name;
    tab.setAttribute('aria-selected', String(active));
  });
  document.querySelectorAll<HTMLElement>('[data-tab-panel]').forEach((section) => {
    section.hidden = section.dataset.tabPanel !== name;
  });
  if (name === 'details') void loadStats();
}

interface DocStats {
  views: number;
  downloads: number;
  lastViewedAt: string | null;
  devices: Partial<Record<'DESKTOP' | 'MOBILE' | 'TABLET', number>>;
}

if (sessionStorage.getItem('spdf:forked') === doc.id) {
  sessionStorage.removeItem('spdf:forked');
  setTimeout(() => toast(t('viewer.fork.done'), 'git-fork'));
}

const DEVICE_ICONS = { DESKTOP: 'monitor', MOBILE: 'smartphone', TABLET: 'tablet' } as const;
let statsLoaded = false;

/** The uploader also sees when the link was last opened and on what kinds of device. */
async function loadStats(): Promise<void> {
  const owner = findUpload(doc.id);
  if (statsLoaded || !owner) return;
  statsLoaded = true;

  let stats: DocStats;
  try {
    const response = await request(`/api/v1/documents/${doc.id}/stats`, {
      headers: { 'X-Delete-Token': owner.deleteToken },
    });
    stats = await response.json() as DocStats;
  } catch {
    statsLoaded = false;
    return;
  }

  const box = document.querySelector<HTMLElement>('#doc-stats')!;
  box.querySelector('[data-stat="views"]')!.textContent = String(stats.views);
  box.querySelector('[data-stat="downloads"]')!.textContent = String(stats.downloads);

  const last = box.querySelector<HTMLTimeElement>('[data-stat="last"]')!;
  if (stats.lastViewedAt) {
    last.dateTime = stats.lastViewedAt;
    last.title = formatDate(stats.lastViewedAt);
    last.textContent = relativeTime(stats.lastViewedAt);
  } else {
    last.textContent = '—';
  }

  const devices = box.querySelector<HTMLElement>('[data-stat="devices"]')!;
  const entries = (Object.keys(DEVICE_ICONS) as Array<keyof typeof DEVICE_ICONS>)
    .filter((device) => (stats.devices[device] ?? 0) > 0);
  devices.replaceChildren(...entries.map((device) => {
    const item = document.createElement('span');
    item.className = 'inline-flex items-center gap-1 tabular-nums';
    item.title = t(`viewer.opens.${device.toLowerCase()}`);
    const glyph = document.createElement('i');
    glyph.dataset.lucide = DEVICE_ICONS[device];
    glyph.className = 'size-3.5 text-ink-400';
    item.append(glyph, String(stats.devices[device]));
    return item;
  }));
  if (!entries.length) devices.textContent = '—';
  renderIcons(devices);
  box.querySelector<HTMLElement>('#doc-stats-owner')!.hidden = false;
}

document.querySelectorAll<HTMLElement>('[data-tab]').forEach((tab) => {
  tab.addEventListener('click', () => showTab(tab.dataset.tab!));
});

document.querySelectorAll<HTMLElement>('[data-open-tab]').forEach((button) => {
  button.addEventListener('click', () => showTab(button.dataset.openTab!));
});

/** Opens and closes a details block with a short height animation instead of snapping. */
document.querySelectorAll<HTMLDetailsElement>('details[data-animated]').forEach((details) => {
  const body = details.querySelector<HTMLElement>('[data-animated-body]');
  const summary = details.querySelector('summary');
  if (!body || !summary) return;

  summary.addEventListener('click', (event) => {
    event.preventDefault();
    const options: KeyframeAnimationOptions = { duration: 220, easing: 'cubic-bezier(0.2, 0.8, 0.2, 1)' };

    body.getAnimations().forEach((animation) => animation.cancel());

    if (!details.open) {
      details.open = true;
      body.animate([{ height: '0px', opacity: 0 }, { height: `${body.scrollHeight}px`, opacity: 1 }], options);
      return;
    }

    body.animate([{ height: `${body.offsetHeight}px`, opacity: 1 }, { height: '0px', opacity: 0 }], { ...options, fill: 'forwards' })
      .finished.then(() => {
        details.open = false;
        body.getAnimations().forEach((animation) => animation.cancel());
      }, () => undefined);
  });
});

/** The banner about removed elements fades away on its own button and when its details are opened. */
const sanitizedBanner = document.querySelector<HTMLElement>('#sanitized-banner');

function dismissBanner(): void {
  if (!sanitizedBanner || sanitizedBanner.dataset.leaving) return;
  sanitizedBanner.dataset.leaving = 'true';
  sanitizedBanner.style.pointerEvents = 'none';
  // Like a toast leaving, but upwards. The Web Animations API wins over the pop-in animation's fill.
  const leaving = sanitizedBanner.animate([
    { opacity: 1, transform: 'none' },
    { opacity: 0, transform: 'translateY(-14px) scale(0.95)' },
  ], { duration: 320, easing: 'cubic-bezier(0.4, 0, 1, 1)', fill: 'forwards' });
  leaving.finished.catch(() => undefined).finally(() => sanitizedBanner.remove());
}

sanitizedBanner?.querySelector('[data-banner-close]')?.addEventListener('click', dismissBanner);
sanitizedBanner?.querySelector('[data-open-tab]')?.addEventListener('click', dismissBanner);

const expiryLine =document.querySelector<HTMLElement>('[data-expiry-line]');

function showExpiry(iso: string): void {
  if (expiryLine) expiryLine.textContent = t('viewer.expires-line', relativeTime(iso));
  document.querySelectorAll<HTMLTimeElement>('time[data-relative][data-expires]').forEach((time) => {
    time.dateTime = iso;
    time.textContent = relativeTime(iso);
  });
}

showExpiry(document.querySelector<HTMLTimeElement>('time[data-expires]')!.dateTime);

/* ------------------------------------------------------------------ */
/* Thumbnails                                                          */
/* ------------------------------------------------------------------ */

/**
 * Fills the rail with the given pages of {@code pdf}. Each thumbnail keeps its
 * page of that file in data-page and the page it is in the viewer in
 * data-shown; a page the uploader removed has no data-shown.
 */
function buildThumbnails(pdf: pdfjs.PDFDocumentProxy, pages: number[], editable: boolean): void {
  const list = document.querySelector<HTMLElement>('#thumbnail-list')!;
  list.replaceChildren();
  const fragment = document.createDocumentFragment();

  for (const number of pages) {
    const button = document.createElement('div');
    button.className = 'spdf-thumb';
    button.dataset.page = String(number);
    button.dataset.shown = String(number);
    button.tabIndex = 0;
    if (editable) button.dataset.sortable = 'true';
    button.setAttribute('role', 'button');
    button.setAttribute('aria-label', t('viewer.page-label', number));
    button.innerHTML = `<div class="aspect-[3/4]"></div><span>${number}</span>`;
    if (editable) {
      const back = document.createElement('em');
      back.className = 'thumb-restore';
      back.innerHTML = '<i data-lucide="undo-2" class="size-3.5"></i>';
      back.append(t('viewer.pages.restore'));
      button.append(back);
    }
    const open = (): void => {
      const shown = Number(button.dataset.shown);
      if (shown) viewer.currentPageNumber = shown;
      else if (editable) void restorePage(button);
    };
    button.addEventListener('click', (event) => {
      // The click that ends a drag does not jump to the page.
      if (justDragged) {
        event.preventDefault();
        return;
      }
      open();
    });
    button.addEventListener('keydown', (event) => {
      if (event.key === 'Enter' || event.key === ' ') {
        event.preventDefault();
        open();
      } else if (editable && button.dataset.shown && (event.key === 'Delete' || event.key === 'Backspace')) {
        event.preventDefault();
        event.stopPropagation();
        void deletePage(button);
      }
    });
    if (editable) {
      button.addEventListener('contextmenu', (event) => {
        event.preventDefault();
        openThumbMenu(button, event.clientX, event.clientY);
      });
    }
    fragment.append(button);
  }

  list.append(fragment);
  renderIcons(list);

  const observer = new IntersectionObserver((entries) => {
    for (const entry of entries) {
      if (!entry.isIntersecting) continue;
      observer.unobserve(entry.target);
      const button = entry.target as HTMLElement;
      const number = Number(button.dataset.page);

      void pdf.getPage(number).then((page) => {
        const base = page.getViewport({ scale: 1 });
        const viewport = page.getViewport({ scale: 220 / base.width });
        const canvas = document.createElement('canvas');
        canvas.width = Math.floor(viewport.width);
        canvas.height = Math.floor(viewport.height);
        const holder = button.firstElementChild as HTMLElement;
        holder.classList.remove('aspect-[3/4]');
        holder.append(canvas);
        return page.render({ canvas, viewport }).promise;
      }).catch(() => undefined);
    }
  }, { root: list, rootMargin: '200px' });

  list.querySelectorAll('.spdf-thumb').forEach((thumb) => observer.observe(thumb));
  highlightThumbnail(viewer.currentPageNumber || 1);
}

/* ------------------------------------------------------------------ */
/* Changing pages (uploader only, for everyone with the link)          */
/* ------------------------------------------------------------------ */

// The uploader drags pages in the rail and deletes them from the right click
// menu. Every change is saved right away and replaces the PDF for everyone;
// the bar under the rail says so and offers to bring every page back.
const thumbList = document.querySelector<HTMLElement>('#thumbnail-list')!;
const pagesBar = thumbs.querySelector<HTMLElement>('[data-pages-bar]')!;
const thumbMenu = document.querySelector<HTMLElement>('#thumb-menu')!;
const uploader = findUpload(doc.id);
const originalPages = Number(app.dataset.originalPages) || 0;
/**
 * The uploader's rail shows every page of the uploaded file, removed pages
 * faded where they were, so each can be put back on its own. It needs every
 * page, so very long files keep the plain rail.
 */
// A copy's owner never sees the pages the original had removed, so a copy keeps the plain rail.
const railMode = Boolean(uploader) && app.dataset.fork !== 'true' && originalPages > 0 && originalPages <= 500;
/**
 * Visitors may drop and move the pages the link shows (not on one-time links). On an editable link the
 * change applies for everyone; on a view only link it goes into a copy of their own.
 */
const visitorEdits = !uploader && app.dataset.oneTime !== 'true';
/** The plain rail (no removed pages shown) can be sorted by visitors and by the owner of a copy or a very long file. */
const plainEdits = uploader ? !railMode : visitorEdits;
const linkEditable = app.dataset.editable === 'true';
const accessChip = document.querySelector<HTMLElement>('[data-access-chip]');
if (accessChip && !uploader) accessChip.hidden = false;
const forkChip = document.querySelector<HTMLElement>('[data-fork-chip]');
if (forkChip && uploader) {
  forkChip.querySelector('[data-fork-label]')!.textContent = forkChip.dataset.ownLabel ?? '';
  forkChip.dataset.hint = forkChip.dataset.ownHint ?? '';
}
/** Pages of the uploaded file in the order shown; empty while nothing changed. */
let pageOrder: number[] = app.dataset.pageOrder ? app.dataset.pageOrder.split(',').map(Number) : [];
/** Pages of the uploaded file in rail order, removed ones included; null until loaded. */
let rail: number[] | null = null;
let railLoading: pdfjs.PDFDocumentLoadingTask | null = null;
let savingPages = false;
let menuTarget: HTMLElement | null = null;

interface PageLayout {
  pages: number[];
  pageCount: number;
  fileUrl: string;
  downloadUrl: string;
  accessToken: string;
  sha256: string;
  size: number;
}

function thumbItems(): HTMLElement[] {
  return Array.from(thumbList.querySelectorAll<HTMLElement>('.spdf-thumb'));
}

function updatePagesBar(): void {
  pagesBar.hidden = !railMode || pageOrder.length === 0;
}

updatePagesBar();

/** Pages of the uploaded file behind the pages shown now. */
function shownOrder(): number[] {
  return pageOrder.length ? pageOrder : Array.from({ length: pdfDocument?.numPages ?? 0 }, (_, index) => index + 1);
}

/** Every page of the uploaded file in rail order: kept pages as saved, each removed page after the page before it. */
function naturalRail(): number[] {
  const kept = pageOrder.length ? pageOrder : Array.from({ length: originalPages }, (_, index) => index + 1);
  const order = [...kept];

  for (let page = 1; page <= originalPages; page++) {
    if (kept.includes(page)) continue;
    let at = -1;
    order.forEach((other, index) => {
      if (other < page && (at < 0 || other > order[at])) at = index;
    });
    order.splice(at + 1, 0, page);
  }

  return order;
}

/** The rail is drawn from the uploaded file with every page, which only the uploader can fetch. */
async function loadRail(): Promise<void> {
  if (!uploader || railLoading) return;

  railLoading = loadPdf(`${doc.fileUrl}&all=1`, { 'X-Delete-Token': uploader.deleteToken });

  try {
    const pdf = await railLoading.promise;
    rail = naturalRail();
    buildThumbnails(pdf, rail, true);
    labelRail();
  } catch (error) {
    console.error(error);
    railLoading = null;
    if (pdfDocument) buildThumbnails(pdfDocument, Array.from({ length: Math.min(pdfDocument.numPages, 500) }, (_, index) => index + 1), false);
  }
}

/** Puts the rail's thumbnails in the given order of pages. */
function arrangeRail(order: number[]): void {
  const byPage = new Map(thumbItems().map((item) => [Number(item.dataset.page), item]));
  for (const page of order) {
    const item = byPage.get(page);
    if (item) thumbList.append(item);
  }
  rail = order;
}

/** Numbers the kept pages as the viewer shows them and fades the removed ones. */
function labelRail(): void {
  const shown = shownOrder();

  for (const item of thumbItems()) {
    const page = Number(item.dataset.page);
    const index = shown.indexOf(page) + 1;
    item.classList.toggle('is-removed', index === 0);
    if (index) item.dataset.shown = String(index); else delete item.dataset.shown;
    item.querySelector('span')!.textContent = index ? String(index) : t('viewer.pages.removed');
    item.setAttribute('aria-label', index ? t('viewer.page-label', index) : t('viewer.pages.removed-label', page));
  }

  highlightThumbnail(viewer.currentPageNumber || 1);
}

/** Pages of the uploaded file the rail keeps, in its order, with one page put back or taken out. */
function railPages(change: { add?: HTMLElement; drop?: HTMLElement } = {}): number[] {
  return thumbItems()
    .filter((item) => item === change.add || (item !== change.drop && !item.classList.contains('is-removed')))
    .map((item) => Number(item.dataset.page));
}

/** Saves which pages of the uploaded file everyone sees, in this order. */
async function savePages(next: number[], message = t('viewer.pages.saved')): Promise<void> {
  if (savingPages) return;

  // The plain rail numbers pages by where they are shown, not by their page in the uploaded file.
  if (!railMode) {
    const shown = shownOrder();
    next = next.map((position) => shown[position - 1]);
  }

  if (!uploader) {
    await saveVisitorPages(next, message);
    return;
  }

  if (next.join() === shownOrder().join()) {
    if (rail) rail = thumbItems().map((item) => Number(item.dataset.page));
    return;
  }

  await applyLayout(request(`/api/v1/documents/${doc.id}/page-order`, {
    method: 'PUT',
    headers: { 'Content-Type': 'application/json', 'X-Delete-Token': uploader.deleteToken },
    body: JSON.stringify({ pages: next }),
  }), message);
}

interface ForkedLayout extends PageLayout {
  fork: { id: string; url: string; deleteToken: string; expiresAt: string; createdAt: string } | null;
}

/** Shows the pages as the link has them again, after a cancelled or failed visitor change. */
function resetVisitorRail(): void {
  if (pdfDocument) buildThumbnails(pdfDocument, Array.from({ length: Math.min(pdfDocument.numPages, 500) }, (_, index) => index + 1), plainEdits);
}

/**
 * A visitor's change, as pages of the uploaded file. An editable link changes for everyone; a view only
 * link is copied first, and the visitor moves to the copy, which is theirs to manage.
 */
async function saveVisitorPages(next: number[], message: string): Promise<void> {
  if (!visitorEdits || next.join() === shownOrder().join()) return;

  if (!linkEditable && !(await confirmDialog(t('viewer.fork.confirm'), false, thumbList))) {
    resetVisitorRail();
    return;
  }

  if (linkEditable) {
    await applyLayout(request(`/api/v1/documents/${doc.id}/page-order`, {
      method: 'PUT',
      headers: { 'Content-Type': 'application/json', 'X-Access-Token': doc.token },
      body: JSON.stringify({ pages: next }),
    }), message);
    return;
  }

  // The marks go along to where their pages are in the copy; marks on a dropped page stay behind.
  const shown = shownOrder();
  const carried = marks.all()
    .map((mark) => ({ ...mark, page: next.indexOf(shown[mark.page - 1]) + 1 }))
    .filter((mark) => mark.page > 0);

  savingPages = true;
  thumbList.classList.add('is-saving');

  try {
    await openFork({ pages: next, marks: carried });
  } catch (error) {
    toast(error instanceof ApiError ? error.message : t('error.generic'), 'circle-x', 'error');
    resetVisitorRail();
    savingPages = false;
    thumbList.classList.remove('is-saving');
  }
}

/** Copies a view only link with the given pages and marks, and moves the visitor to the copy. */
async function openFork(body: { pages?: number[]; marks: Mark[] }): Promise<void> {
  const response = await request(`/api/v1/documents/${doc.id}/fork`, {
    method: 'POST',
    headers: { 'Content-Type': 'application/json', 'X-Access-Token': doc.token },
    body: JSON.stringify(body),
  });
  const { fork } = await response.json() as ForkedLayout;
  if (!fork) throw new Error('no copy');
  rememberUpload({
    id: fork.id,
    name: doc.name,
    url: fork.url,
    deleteToken: fork.deleteToken,
    expiresAt: fork.expiresAt,
    riskLevel: app.dataset.risk ?? 'CLEAN',
    removedCount: Number(app.dataset.removed) || 0,
    createdAt: fork.createdAt,
    oneTime: false,
  });
  sessionStorage.setItem('spdf:forked', fork.id);
  window.location.href = viewerPath(fork.id);
}

async function applyLayout(call: Promise<Response>, message: string): Promise<void> {
  savingPages = true;
  thumbList.classList.add('is-saving');
  const before = shownOrder();

  try {
    const layout = await (await call).json() as PageLayout;
    const after = layout.pages.length ? layout.pages : Array.from({ length: layout.pageCount }, (_, index) => index + 1);

    pageOrder = layout.pages;
    doc.fileUrl = layout.fileUrl;
    doc.downloadUrl = layout.downloadUrl;
    doc.token = layout.accessToken;
    moveMarks((number) => after.indexOf(before[number - 1]) + 1);
    showFileFacts(layout);
    updatePagesBar();
    // Reset puts every page back where it was.
    if (rail && !layout.pages.length) arrangeRail(naturalRail());
    else if (rail) rail = thumbItems().map((item) => Number(item.dataset.page));
    await openPdf(layout.fileUrl);
    toast(message, 'layers');
  } catch (error) {
    toast(error instanceof ApiError ? error.message : t('error.generic'), 'circle-x', 'error');
    // Put the rail back the way the shown file is.
    if (rail) {
      arrangeRail(rail);
      labelRail();
    } else if (!railMode) {
      resetVisitorRail();
    }
  } finally {
    savingPages = false;
    thumbList.classList.remove('is-saving');
  }
}

/** The Details tab follows the file everyone sees now. */
function showFileFacts(layout: PageLayout): void {
  document.querySelectorAll<HTMLElement>('[data-page-total]').forEach((element) => { element.textContent = String(layout.pageCount); });
  const hash = document.querySelector<HTMLElement>('[data-sanitized-hash]');
  if (hash) {
    hash.dataset.copy = layout.sha256;
    hash.querySelector('[data-hash-text]')!.textContent = layout.sha256;
  }
  const size = document.querySelector<HTMLElement>('[data-sanitized-size]');
  if (size) size.textContent = formatBytes(layout.size);
}

async function deletePage(item: HTMLElement): Promise<void> {
  const next = railPages({ drop: item });

  if (!next.length) {
    toast(t('viewer.pages.empty'), 'circle-x', 'error');
    return;
  }

  item.classList.add('is-removing');
  await savePages(next);
  item.classList.remove('is-removing');
}

async function restorePage(item: HTMLElement): Promise<void> {
  item.classList.add('is-restoring');
  await savePages(railPages({ add: item }), t('viewer.pages.restored'));
  item.classList.remove('is-restoring');
}

async function resetPages(event: Event): Promise<void> {
  if (!uploader || !(await confirmDialog(t('viewer.pages.reset-confirm'), false, event.currentTarget as Element))) return;

  await applyLayout(request(`/api/v1/documents/${doc.id}/page-order`, {
    method: 'DELETE',
    headers: { 'X-Delete-Token': uploader.deleteToken },
  }), t('viewer.pages.reset-done'));
}

function closeThumbMenu(): void {
  thumbMenu.hidden = true;
  menuTarget?.classList.remove('is-menu-target');
  menuTarget = null;
}

function openThumbMenu(item: HTMLElement, x: number, y: number): void {
  closeThumbMenu();
  menuTarget = item;
  item.classList.add('is-menu-target');
  const removed = item.classList.contains('is-removed');
  thumbMenu.querySelector<HTMLElement>('[data-thumb-action="remove"]')!.hidden = removed;
  thumbMenu.querySelector<HTMLElement>('[data-thumb-action="restore"]')!.hidden = !removed;
  thumbMenu.hidden = false;
  const margin = 8;
  thumbMenu.style.left = `${Math.min(x, window.innerWidth - thumbMenu.offsetWidth - margin)}px`;
  thumbMenu.style.top = `${Math.min(y, window.innerHeight - thumbMenu.offsetHeight - margin)}px`;
  thumbMenu.querySelector<HTMLElement>('.menu-item:not([hidden])')?.focus({ preventScroll: true });
}

thumbMenu.addEventListener('click', (event) => {
  const action = (event.target as Element).closest<HTMLElement>('[data-thumb-action]')?.dataset.thumbAction;
  const item = menuTarget;
  closeThumbMenu();
  if (action === 'remove' && item) void deletePage(item);
  if (action === 'restore' && item) void restorePage(item);
});

document.addEventListener('pointerdown', (event) => {
  if (!thumbMenu.hidden && !thumbMenu.contains(event.target as Node)) closeThumbMenu();
}, true);
document.addEventListener('keydown', (event) => {
  if (event.key === 'Escape' && !thumbMenu.hidden) {
    event.preventDefault();
    event.stopPropagation();
    const item = menuTarget;
    closeThumbMenu();
    item?.focus({ preventScroll: true });
  }
}, true);
thumbList.addEventListener('scroll', closeThumbMenu);
window.addEventListener('resize', closeThumbMenu);

thumbs.querySelector('[data-pages-reset]')!.addEventListener('click', (event) => void resetPages(event));

/*
 * Sorting with the pointer: the page lifts off and follows the cursor while the
 * other pages slide out of its way, like moving a real sheet.
 */
interface Drag {
  item: HTMLElement;
  pointerId: number;
  startX: number;
  startY: number;
  grabY: number;
  active: boolean;
  lastY: number;
  scrollTimer: number;
}

let drag: Drag | null = null;
let justDragged = false;

function slide(items: HTMLElement[], change: () => void): void {
  const before = new Map(items.map((item) => [item, item.getBoundingClientRect().top]));
  change();
  for (const item of items) {
    const delta = before.get(item)! - item.getBoundingClientRect().top;
    if (!delta) continue;
    item.animate([{ transform: `translateY(${delta}px)` }, { transform: 'translateY(0)' }], {
      duration: 200,
      easing: 'cubic-bezier(0.2, 0.8, 0.2, 1)',
    });
  }
}

function followPointer(state: Drag): void {
  const { item } = state;
  // Where the page would sit without a transform, so it stays under the cursor.
  item.style.transform = 'none';
  const top = item.getBoundingClientRect().top;
  item.style.transform = `translateY(${state.lastY - state.grabY - top}px) scale(1.04)`;
}

function reorderTo(state: Drag): void {
  const others = thumbItems().filter((item) => item !== state.item);
  const centre = state.lastY - state.grabY + state.item.offsetHeight / 2;
  const next = others.find((item) => {
    const box = item.getBoundingClientRect();
    return centre < box.top + box.height / 2;
  });
  const current = state.item.nextElementSibling;

  if ((next ?? null) === current) return;

  slide(others, () => {
    if (next) next.before(state.item); else thumbList.append(state.item);
  });
}

function autoScroll(state: Drag): void {
  const box = thumbList.getBoundingClientRect();
  const edge = 48;
  const speed = state.lastY < box.top + edge
    ? -Math.ceil((box.top + edge - state.lastY) / 4)
    : state.lastY > box.bottom - edge ? Math.ceil((state.lastY - box.bottom + edge) / 4) : 0;

  if (speed) {
    thumbList.scrollTop += speed;
    reorderTo(state);
    followPointer(state);
  }

  state.scrollTimer = requestAnimationFrame(() => autoScroll(state));
}

function endDrag(cancelled = false): void {
  const state = drag;
  drag = null;

  if (!state) return;
  cancelAnimationFrame(state.scrollTimer);

  if (!state.active) return;

  justDragged = true;
  setTimeout(() => { justDragged = false; });
  const { item } = state;
  const from = item.style.transform;
  item.style.transform = '';
  item.classList.remove('is-lifted');
  thumbList.classList.remove('is-sorting');
  item.animate([{ transform: from }, { transform: 'none' }], { duration: 180, easing: 'cubic-bezier(0.2, 0.8, 0.2, 1)' });
  if (!cancelled) void savePages(railPages());
}

thumbList.addEventListener('pointerdown', (event) => {
  const item = (event.target as Element).closest<HTMLElement>('.spdf-thumb[data-sortable]');
  if (!item || savingPages || event.button !== 0 || event.pointerType === 'touch') return;
  drag = { item, pointerId: event.pointerId, startX: event.clientX, startY: event.clientY, grabY: 0, active: false, lastY: event.clientY, scrollTimer: 0 };
});

window.addEventListener('pointermove', (event) => {
  const state = drag;
  if (!state || event.pointerId !== state.pointerId) return;
  state.lastY = event.clientY;

  if (!state.active) {
    if (Math.hypot(event.clientX - state.startX, event.clientY - state.startY) < 6) return;
    state.active = true;
    state.grabY = state.startY - state.item.getBoundingClientRect().top;
    closeThumbMenu();
    state.item.classList.add('is-lifted');
    thumbList.classList.add('is-sorting');
    state.scrollTimer = requestAnimationFrame(() => autoScroll(state));
  }

  event.preventDefault();
  reorderTo(state);
  followPointer(state);
});

window.addEventListener('pointerup', (event) => {
  if (drag && event.pointerId === drag.pointerId) endDrag();
});
window.addEventListener('pointercancel', () => endDrag(true));
window.addEventListener('blur', () => endDrag(true));

function highlightThumbnail(number: number): void {
  document.querySelectorAll<HTMLElement>('.spdf-thumb').forEach((thumb) => {
    const active = Number(thumb.dataset.shown) === number;
    thumb.classList.toggle('is-current', active);
    if (active) thumb.setAttribute('aria-current', 'page'); else thumb.removeAttribute('aria-current');

    if (active && thumbsOpen) {
      thumb.scrollIntoView({ block: 'nearest' });
    }
  });
}

/* ------------------------------------------------------------------ */
/* Search                                                              */
/* ------------------------------------------------------------------ */

const searchBar = document.querySelector<HTMLElement>('#search-bar')!;
const searchInput = document.querySelector<HTMLInputElement>('#search-input')!;
const searchCount = document.querySelector<HTMLElement>('#search-count')!;
const matchCase = document.querySelector<HTMLButtonElement>('#search-case')!;

function find(query: string, again = false, previous = false): void {
  eventBus.dispatch('find', {
    source: null,
    type: again ? 'again' : '',
    query,
    caseSensitive: matchCase.getAttribute('aria-pressed') === 'true',
    entireWord: false,
    highlightAll: true,
    findPrevious: previous,
    matchDiacritics: false,
  });
}

function openSearch(query?: string): void {
  searchBar.hidden = false;
  document.querySelector('#toggle-search')?.setAttribute('aria-pressed', 'true');

  if (query !== undefined) {
    searchInput.value = query;
    find(query);
  }

  searchInput.focus();
  searchInput.select();
}

function closeSearch(): void {
  searchBar.hidden = true;
  document.querySelector('#toggle-search')?.setAttribute('aria-pressed', 'false');
  eventBus.dispatch('findbarclose', { source: null });
}

document.querySelector('#toggle-search')!.addEventListener('click', () => {
  if (searchBar.hidden) openSearch(); else closeSearch();
});
document.querySelector('#search-close')!.addEventListener('click', closeSearch);
searchInput.addEventListener('input', () => find(searchInput.value));
searchInput.addEventListener('keydown', (event) => {
  if (event.key === 'Enter') {
    event.preventDefault();
    find(searchInput.value, true, event.shiftKey);
  } else if (event.key === 'Escape') {
    closeSearch();
  }
});
document.querySelector('#search-next')!.addEventListener('click', () => find(searchInput.value, true));
document.querySelector('#search-prev')!.addEventListener('click', () => find(searchInput.value, true, true));
matchCase.addEventListener('click', () => {
  matchCase.setAttribute('aria-pressed', String(matchCase.getAttribute('aria-pressed') !== 'true'));
  find(searchInput.value);
});

eventBus.on('updatefindmatchescount', ({ matchesCount }: { matchesCount: { current: number; total: number } }) => {
  searchCount.textContent = matchesCount.total ? t('viewer.search.count', matchesCount.current, matchesCount.total) : '';
});

eventBus.on('updatefindcontrolstate', ({ state, matchesCount }: { state: number; matchesCount: { current: number; total: number } }) => {
  const notFound = state === 1;
  searchInput.classList.toggle('not-found', notFound && searchInput.value.length > 0);
  searchCount.textContent = notFound && searchInput.value
    ? t('viewer.search.none')
    : matchesCount.total ? t('viewer.search.count', matchesCount.current, matchesCount.total) : '';
});

/* ------------------------------------------------------------------ */
/* Selection menu and on-screen marks                                  */
/* ------------------------------------------------------------------ */

/*
 * Marks are kept per version of the file, since page numbers change when the
 * uploader removes or moves pages. The uploader's own marks move along.
 */
function markKey(): string {
  const version = new URL(doc.fileUrl, window.location.href).searchParams.get('v');
  return version ? `${doc.id}@${version}` : doc.id;
}

/** A copy keeps its marks on the server, so whoever opens it sees them. */
const isCopy = app.dataset.fork === 'true';
if (isCopy) {
  try {
    const stored = app.dataset.marks;
    if (stored) localStorage.setItem(`spdf:marks:${markKey()}`, stored);
    else localStorage.removeItem(`spdf:marks:${markKey()}`);
  } catch {
    /* storage disabled */
  }
}

/**
 * On a view only link, a visitor's first mark makes a copy of their own, like changing the pages does.
 * Marks on an editable link, and the uploader's own, stay on this device.
 */
const markForks = !uploader && !linkEditable && app.dataset.oneTime !== 'true';

let marksKey = markKey();
let marks = new MarkStore(marksKey);

if (isCopy && uploader) {
  let pending: Mark[] | null = null;
  let timer = 0;
  const flush = (keepalive = false) => {
    window.clearTimeout(timer);
    if (!pending) return;
    const body = JSON.stringify({ marks: pending });
    pending = null;
    request(`/api/v1/documents/${doc.id}/marks`, {
      method: 'PUT',
      keepalive,
      headers: { 'Content-Type': 'application/json', 'X-Delete-Token': uploader.deleteToken },
      body,
    }).catch((error) => {
      if (!keepalive) toast(error instanceof ApiError ? error.message : t('error.generic'), 'circle-x', 'error');
    });
  };
  MarkStore.onSave = (store) => {
    if (store !== marks) return;
    pending = store.all();
    window.clearTimeout(timer);
    timer = window.setTimeout(flush, 600);
  };
  window.addEventListener('pagehide', () => flush(true));
}

/** Carries the marks over to the new page numbers; a page that is gone takes its marks with it. */
function moveMarks(pageFor: (page: number) => number): void {
  if (markKey() === marksKey) return;
  const old = marks;
  marksKey = markKey();
  marks = new MarkStore(marksKey);
  marks.clear();

  for (const mark of old.all()) {
    const page = pageFor(mark.page);
    if (page > 0) marks.import({ ...mark, page });
  }

  old.clear();
  setSpotlight(null);
  renderMarkList();
}

function renderMarksForPage(pageNumber: number): void {
  const page = viewerElement.querySelector<HTMLElement>(`.page[data-page-number="${pageNumber}"]`);

  if (!page) return;

  let layer = page.querySelector<HTMLElement>('.spdf-mark-layer');

  if (!layer) {
    layer = document.createElement('div');
    layer.className = 'spdf-mark-layer';
    page.append(layer);
  }

  // Text colour marks blend differently (they tint dark ink only), so they get their own layer.
  let inkLayer = page.querySelector<HTMLElement>('.spdf-ink-layer');

  if (!inkLayer) {
    inkLayer = document.createElement('div');
    inkLayer.className = 'spdf-mark-layer spdf-ink-layer';
    page.append(inkLayer);
  }

  // Light letters on a dark background take the colour through the opposite blend.
  let darkInkLayer = page.querySelector<HTMLElement>('.spdf-ink-dark-layer');

  if (!darkInkLayer) {
    darkInkLayer = document.createElement('div');
    darkInkLayer.className = 'spdf-mark-layer spdf-ink-dark-layer';
    page.append(darkInkLayer);
  }

  layer.replaceChildren();
  inkLayer.replaceChildren();
  darkInkLayer.replaceChildren();

  const canvas = page.querySelector<HTMLCanvasElement>('.canvasWrapper canvas');

  page.querySelector('.spdf-spotlight')?.remove();

  for (const mark of marks.forPage(pageNumber)) {
    if (mark.hidden) continue;

    if (mark.style === 'text' && mark.onDark === undefined && canvas) {
      const onDark = isDarkBehind(canvas, mark.rects.map((stored) => rotateRect(stored, viewer.pagesRotation)));
      if (onDark !== null) {
        mark.onDark = onDark;
        marks.note(mark.id, { onDark });
      }
    }

    for (const stored of mark.rects) {
      const rect = rotateRect(stored, viewer.pagesRotation);
      const element = document.createElement('div');
      element.className = 'spdf-mark';
      element.dataset.style = mark.style;
      element.style.setProperty('--mark-color', mark.color);
      element.style.background = `${mark.color}66`;
      element.style.left = `${rect.x * 100}%`;
      element.style.top = `${rect.y * 100}%`;
      element.style.width = `${rect.w * 100}%`;
      element.style.height = `${rect.h * 100}%`;
      if (mark.style === 'text') element.style.background = mark.color;
      (mark.style === 'text' ? (mark.onDark ? darkInkLayer : inkLayer) : layer).append(element);
    }
  }
}

type Rect = Mark['rects'][number];

/**
 * Whether the page is dark behind the given areas (fractions of the shown page), from the rendered
 * canvas: most pixels in a line of text are background, so the median brightness is the background's.
 * Null when the canvas cannot be read yet.
 */
function isDarkBehind(canvas: HTMLCanvasElement, rects: Rect[]): boolean | null {
  const context = canvas.getContext('2d', { willReadFrequently: true });
  if (!context || !canvas.width || !canvas.height) return null;

  const levels: number[] = [];

  try {
    for (const rect of rects) {
      const x = Math.max(0, Math.floor(rect.x * canvas.width));
      const y = Math.max(0, Math.floor(rect.y * canvas.height));
      const w = Math.min(canvas.width - x, Math.ceil(rect.w * canvas.width));
      const h = Math.min(canvas.height - y, Math.ceil(rect.h * canvas.height));
      if (w <= 0 || h <= 0) continue;

      const { data } = context.getImageData(x, y, w, h);
      // Every few pixels is plenty for a median.
      for (let index = 0; index < data.length; index += 4 * 3) {
        if (data[index + 3] === 0) levels.push(255);
        else levels.push(0.2126 * data[index] + 0.7152 * data[index + 1] + 0.0722 * data[index + 2]);
      }
    }
  } catch {
    return null;
  }

  if (!levels.length) return null;
  levels.sort((a, b) => a - b);
  return levels[Math.floor(levels.length / 2)] < 110;
}

/**
 * Marks are stored on the page as it looks without the viewer's rotation, so
 * they stay on their words when the pages are turned (and in downloads).
 * Turns a rectangle by {@code degrees} clockwise, in page fractions.
 */
function rotateRect({ x, y, w, h }: Rect, degrees: number): Rect {
  switch (((degrees % 360) + 360) % 360) {
    case 90: return { x: 1 - y - h, y: x, w: h, h: w };
    case 180: return { x: 1 - x - w, y: 1 - y - h, w, h };
    case 270: return { x: y, y: 1 - x - w, w: h, h: w };
    default: return { x, y, w, h };
  }
}

/* Spotlight: a mark picked in the list stays bright, everything else dims. */
let spotlight: string | null = null;

function setSpotlight(id: string | null): void {
  spotlight = id;
  viewerElement.querySelectorAll('.spdf-spotlight').forEach((element) => element.remove());
  viewerElement.querySelectorAll('.page.is-spotlit').forEach((page) => page.classList.remove('is-spotlit'));
  viewerElement.classList.toggle('has-spotlight', id !== null);
  document.querySelectorAll<HTMLElement>('#mark-list .mark-item').forEach((item) => {
    item.classList.toggle('is-spotlit', item.dataset.id === id);
  });

  const mark = id ? marks.all().find((candidate) => candidate.id === id) : undefined;
  if (!mark) {
    spotlight = null;
    viewerElement.classList.remove('has-spotlight');
    return;
  }

  const page = viewerElement.querySelector<HTMLElement>(`.page[data-page-number="${mark.page}"]`);
  if (!page) return;
  page.classList.add('is-spotlit');

  // One dark sheet over the page with holes cut where the mark is.
  const pad = 0.004;
  const holes = mark.rects.map((stored) => {
    const r = rotateRect(stored, viewer.pagesRotation);
    const x = Math.max(0, r.x - pad);
    const y = Math.max(0, r.y - pad);
    const w = Math.min(1 - x, r.w + pad * 2);
    const hh = Math.min(1 - y, r.h + pad * 2);
    return `M${x} ${y}h${w}v${hh}h${-w}z`;
  }).join('');
  const overlay = document.createElement('div');
  overlay.className = 'spdf-spotlight';
  overlay.innerHTML = `<svg viewBox="0 0 1 1" preserveAspectRatio="none" aria-hidden="true"><path fill-rule="evenodd" d="M0 0h1v1h-1z${holes}"/></svg>`;
  page.append(overlay);
}

// Clicking anywhere else turns the spotlight off.
document.addEventListener('pointerdown', (event) => {
  if (!spotlight) return;
  const item = (event.target as Element).closest<HTMLElement>('#mark-list .mark-item');
  if (item?.dataset.id === spotlight) return;
  setSpotlight(null);
}, true);

eventBus.on('rotationchanging', () => requestAnimationFrame(() => {
  renderAllMarks();
  if (spotlight) setSpotlight(spotlight);
}));

function renderAllMarks(): void {
  viewerElement.querySelectorAll<HTMLElement>('.page[data-page-number]').forEach((page) => {
    renderMarksForPage(Number(page.dataset.pageNumber));
  });
  renderMarkList();
}

eventBus.on('pagerendered', ({ pageNumber }: { pageNumber: number }) => {
  renderMarksForPage(pageNumber);
  if (spotlight) setSpotlight(spotlight);
});

// One icon per mark style, the same in the toolbar, the list and the toasts.
const markIcon: Record<Mark['style'], string> = {
  highlight: 'highlighter',
  text: 'baseline',
  underline: 'underline',
  strike: 'strikethrough',
};

function renderMarkList(): void {
  const list = document.querySelector<HTMLElement>('#mark-list');
  const empty = document.querySelector<HTMLElement>('#mark-empty');
  const actions = document.querySelector<HTMLElement>('#mark-actions');

  if (!list) return;

  const all = marks.all();
  list.replaceChildren();
  if (empty) empty.hidden = all.length > 0;
  if (actions) actions.hidden = all.length === 0;

  // Grouped by page, in page order; within a page, in the order they were made.
  const pages = new Map<number, Mark[]>();
  for (const mark of all) pages.set(mark.page, [...(pages.get(mark.page) ?? []), mark]);

  for (const page of [...pages.keys()].sort((a, b) => a - b)) {
    const group = document.createElement('section');
    group.className = 'mark-group';
    const heading = document.createElement('h4');
    heading.textContent = t('viewer.marks.page', page);
    const items = document.createElement('ul');
    items.className = 'space-y-2';
    group.append(heading, items);

    for (const mark of pages.get(page)!) {
      const item = document.createElement('li');
      item.className = 'mark-item group';
      item.dataset.id = mark.id;
      item.classList.toggle('is-hidden', Boolean(mark.hidden));
      item.classList.toggle('is-spotlit', mark.id === spotlight);
      item.style.setProperty('--c', mark.color);
      item.innerHTML = `
        <button type="button" class="min-w-0 flex-1 cursor-pointer py-0.5 text-left" data-focus>
          <span class="line-clamp-3 text-[13px] leading-5 text-ink-800 dark:text-ink-100"><span class="rounded-sm px-0.5 box-decoration-clone" data-text></span></span>
        </button>
        <button type="button" class="mark-eye" data-eye aria-pressed="true">
          <svg class="eye-toggle size-3.5" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.9" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><g class="eye-ball"><path d="M2.06 12.35a1 1 0 0 1 0-.7 10.75 10.75 0 0 1 19.88 0 1 1 0 0 1 0 .7 10.75 10.75 0 0 1-19.88 0"/><circle cx="12" cy="12" r="3"/></g><path class="eye-slash" d="m3 3 18 18" pathLength="1"/></svg>
        </button>
        <button type="button" class="mark-remove" data-remove title="${t('viewer.marks.remove')}" aria-label="${t('viewer.marks.remove')}"><i data-lucide="x" class="size-3.5"></i></button>`;
      const text = item.querySelector<HTMLElement>('[data-text]')!;
      text.textContent = mark.text;
      if (mark.style === 'highlight') text.style.background = `color-mix(in oklab, ${mark.color} 28%, transparent)`;
      if (mark.style === 'underline') text.style.textDecoration = `underline 2px ${mark.color}`;
      if (mark.style === 'strike') text.style.textDecoration = `line-through 2px ${mark.color}`;
      if (mark.style === 'text') text.style.color = mark.color;
      const eye = item.querySelector<HTMLButtonElement>('[data-eye]')!;
      const syncEye = () => {
        // The slash is drawn in while the mark is hidden.
        eye.toggleAttribute('data-revealed', Boolean(mark.hidden));
        eye.setAttribute('aria-pressed', String(!mark.hidden));
        eye.title = t(mark.hidden ? 'viewer.marks.show' : 'viewer.marks.hide');
        eye.setAttribute('aria-label', eye.title);
      };
      syncEye();
      eye.addEventListener('animationend', () => eye.classList.remove('is-blinking'));
      eye.addEventListener('click', () => {
        mark.hidden = !marks.toggle(mark.id);
        syncEye();
        eye.classList.remove('is-blinking');
        void eye.offsetWidth;
        eye.classList.add('is-blinking');
        item.classList.toggle('is-hidden', Boolean(mark.hidden));
        if (mark.hidden && spotlight === mark.id) setSpotlight(null);
        renderMarksForPage(mark.page);
      });
      item.querySelector('[data-focus]')!.addEventListener('click', () => {
        if (spotlight === mark.id) {
          setSpotlight(null);
          return;
        }
        // Bring the mark itself into view, a third of the way down.
        const page = viewerElement.querySelector<HTMLElement>(`.page[data-page-number="${mark.page}"]`);
        const first = rotateRect(mark.rects[0], viewer.pagesRotation);
        if (page) {
          const top = page.getBoundingClientRect().top - container.getBoundingClientRect().top + container.scrollTop;
          container.scrollTo({ top: top + first.y * page.clientHeight - container.clientHeight / 3, behavior: 'smooth' });
        } else {
          viewer.currentPageNumber = mark.page;
        }
        if (!mark.hidden) setSpotlight(mark.id);
      });
      item.querySelector('[data-remove]')!.addEventListener('click', () => {
        if (spotlight === mark.id) setSpotlight(null);
        marks.remove(mark.id);
        renderAllMarks();
      });
      items.append(item);
    }

    list.append(group);
  }

  renderIcons(list);
}


document.querySelector('#mark-clear')?.addEventListener('click', async (event) => {
  if (await confirmDialog(t('viewer.marks.clear-confirm'), true, event.currentTarget as Element)) {
    marks.clear();
    renderAllMarks();
  }
});

/** The selected text as rectangles per page, upright and merged by line. */
function selectedRects(): Map<number, Mark['rects']> {
  const selection = window.getSelection();
  const result = new Map<number, Mark['rects']>();

  if (!selection || selection.isCollapsed || selection.rangeCount === 0) return result;

  const range = selection.getRangeAt(0);
  const byPage = new Map<number, Mark['rects']>();
  const pages = Array.from(viewerElement.querySelectorAll<HTMLElement>('.page[data-page-number]'));

  for (const rect of Array.from(range.getClientRects())) {
    if (rect.width < 1 || rect.height < 1) continue;
    const centerX = rect.left + rect.width / 2;
    const centerY = rect.top + rect.height / 2;
    const page = pages.find((candidate) => {
      const box = candidate.getBoundingClientRect();
      return centerX >= box.left && centerX <= box.right && centerY >= box.top && centerY <= box.bottom;
    });

    if (!page) continue;

    const box = page.getBoundingClientRect();
    const number = Number(page.dataset.pageNumber);
    const list = byPage.get(number) ?? [];
    list.push({
      x: (rect.left - box.left) / box.width,
      y: (rect.top - box.top) / box.height,
      w: rect.width / box.width,
      h: rect.height / box.height,
    });
    byPage.set(number, list);
  }

  for (const [page, rects] of byPage) {
    result.set(page, mergeRects(rects).map((rect) => rotateRect(rect, 360 - viewer.pagesRotation)));
  }

  return result;
}

function addMark(style: Mark['style'], color: string): void {
  const selection = window.getSelection();

  if (!selection || selection.isCollapsed) return;

  const text = selection.toString().trim();

  if (markForks) {
    const added: Mark[] = [...selectedRects()].map(([page, rects]) => ({
      page, rects, color, style, text: text.slice(0, 280), id: crypto.randomUUID(), createdAt: Date.now(),
    }));
    if (added.length) void forkWithMarks([...marks.all(), ...added]);
    return;
  }

  for (const [page, rects] of selectedRects()) {
    marks.add({ page, rects, color, style, text: text.slice(0, 280) });
  }

  selection.removeAllRanges();
  renderAllMarks();
  toast(t(`viewer.marks.added.${style}`), markIcon[style]);
}

let forking = false;

/** A visitor's mark on a view only link goes into a copy of their own; the link itself stays as it is. */
async function forkWithMarks(list: Mark[]): Promise<void> {
  if (forking || !(await confirmDialog(t('viewer.fork.confirm-marks'), false, viewerElement))) return;
  forking = true;
  window.getSelection()?.removeAllRanges();

  try {
    await openFork({ marks: list });
  } catch (error) {
    toast(error instanceof ApiError ? error.message : t('error.generic'), 'circle-x', 'error');
    forking = false;
  }
}

/* Erasing: the selected part comes off a mark, and what is left on either side stays. */

/** Whether two rectangles sit on the same line of text. */
function sameLine(a: Rect, b: Rect): boolean {
  const inset = Math.min(a.h, b.h) * 0.25;
  return a.y + inset < b.y + b.h && b.y + inset < a.y + a.h;
}

/** Height over width of a page as stored (upright), to compare widths with line heights. */
function pageAspect(page: number): number {
  const element = viewerElement.querySelector<HTMLElement>(`.page[data-page-number="${page}"]`);
  if (!element || !element.offsetWidth) return Math.SQRT2;
  const ratio = element.offsetHeight / element.offsetWidth;
  return viewer.pagesRotation % 180 ? 1 / ratio : ratio;
}

/**
 * Whether a selected rectangle really covers part of a marked one. Edges that
 * only touch (a letter right next to a highlight) do not count; one narrow
 * letter inside the mark does. Widths are page fractions, so the line height
 * is turned into one with the page's aspect.
 */
function covers(mark: Rect, selected: Rect, aspect = Math.SQRT2): boolean {
  const overlap = Math.min(mark.x + mark.w, selected.x + selected.w) - Math.max(mark.x, selected.x);
  return sameLine(mark, selected) && overlap > Math.min(mark.h, selected.h) * aspect * 0.1;
}

/** The shown marks that cover part of the selected text. */
function marksInSelection(selection = selectedRects()): Mark[] {
  const found: Mark[] = [];

  for (const [page, rects] of selection) {
    const aspect = pageAspect(page);
    for (const mark of marks.forPage(page)) {
      if (!mark.hidden && mark.rects.some((rect) => rects.some((selected) => covers(rect, selected, aspect)))) found.push(mark);
    }
  }

  return found;
}

/** Cuts the selected stretches out of one line rectangle; returns what is left. */
function cut(rect: Rect, selected: Rect[], aspect: number): Rect[] {
  let pieces = [rect];

  for (const hole of selected) {
    if (!covers(rect, hole, aspect)) continue;
    pieces = pieces.flatMap((piece) => {
      const left = { ...piece, w: Math.max(0, hole.x - piece.x) };
      const rightX = hole.x + hole.w;
      const right = { ...piece, x: rightX, w: Math.max(0, piece.x + piece.w - rightX) };
      return [left, right].filter((part) => part.w > 0.003);
    });
  }

  return pieces;
}

/**
 * The words of the page's text layer that sit inside the given upright
 * rectangles, letter by letter, so what is left of a mark is named by what it
 * really covers. Null when the page's text is not drawn.
 */
function textIn(page: number, rects: Rect[]): string | null {
  const element = viewerElement.querySelector<HTMLElement>(`.page[data-page-number="${page}"]`);
  const layer = element?.querySelector<HTMLElement>('.textLayer');
  if (!element || !layer || !rects.length) return null;

  const box = element.getBoundingClientRect();
  const areas = rects.map((rect) => rotateRect(rect, viewer.pagesRotation)).map((rect) => ({
    left: box.left + rect.x * box.width,
    top: box.top + rect.y * box.height,
    right: box.left + (rect.x + rect.w) * box.width,
    bottom: box.top + (rect.y + rect.h) * box.height,
  }));
  const inside = (x: number, y: number) => areas.some((area) => x >= area.left && x <= area.right && y >= area.top && y <= area.bottom);
  const touches = (other: DOMRect) => areas.some((area) => other.left < area.right && other.right > area.left && other.top < area.bottom && other.bottom > area.top);
  const range = document.createRange();
  const walker = document.createTreeWalker(layer, NodeFilter.SHOW_TEXT);
  let text = '';

  for (let node = walker.nextNode() as Text | null; node; node = walker.nextNode() as Text | null) {
    if (!node.parentElement || !touches(node.parentElement.getBoundingClientRect())) continue;
    let found = '';

    for (let index = 0; index < node.length; index++) {
      range.setStart(node, index);
      range.setEnd(node, index + 1);
      const letter = range.getBoundingClientRect();
      if (letter.width && inside(letter.left + letter.width / 2, letter.top + letter.height / 2)) found += node.data[index];
    }

    if (found) text += (text ? ' ' : '') + found;
  }

  return text.replace(/\s+/g, ' ').trim() || null;
}

function eraseMarks(): void {
  const selection = window.getSelection();
  const chosen = selectedRects();
  const found = marksInSelection(chosen);
  if (found.length === 0) return;

  const erased = (selection?.toString() ?? '').replace(/\s+/g, ' ').trim();

  for (const mark of found) {
    const selected = chosen.get(mark.page) ?? [];
    // Where the selection starts, in reading order: pieces before it and pieces after it become two marks.
    const start = [...selected].sort((a, b) => a.y - b.y || a.x - b.x)[0];
    const before: Rect[] = [];
    const after: Rect[] = [];

    for (const rect of mark.rects) {
      for (const piece of cut(rect, selected, pageAspect(mark.page))) {
        const isBefore = sameLine(piece, start) ? piece.x < start.x : piece.y + piece.h / 2 < start.y + start.h / 2;
        (isBefore ? before : after).push(piece);
      }
    }

    // Each part is named by the letters it covers; without the page's text,
    // the mark's text is split where the erased words were.
    const text = mark.text.replace(/\s+/g, ' ');
    const at = erased ? text.indexOf(erased) : -1;
    const textBefore = textIn(mark.page, before) ?? (at >= 0 ? text.slice(0, at).trim() : mark.text);
    const textAfter = textIn(mark.page, after) ?? (at >= 0 ? text.slice(at + erased.length).trim() : mark.text);
    const { page, color, style } = mark;

    marks.replace(mark.id, [
      ...(before.length ? [{ page, color, style, rects: before, text: textBefore || mark.text }] : []),
      ...(after.length ? [{ page, color, style, rects: after, text: textAfter || mark.text }] : []),
    ]);
  }

  if (spotlight && !marks.all().some((mark) => mark.id === spotlight)) setSpotlight(null);
  selection?.removeAllRanges();
  renderAllMarks();
  toast(t('viewer.marks.erased'), 'eraser');
}

/**
 * Text layers produce one rect per span; merge neighbours on the same line so
 * highlights look continuous.
 */
function mergeRects(rects: Mark['rects']): Mark['rects'] {
  const sorted = [...rects].sort((a, b) => a.y - b.y || a.x - b.x);
  const merged: Mark['rects'] = [];

  for (const rect of sorted) {
    const last = merged.at(-1);

    if (last && Math.abs(last.y - rect.y) < last.h * 0.5 && rect.x <= last.x + last.w + 0.01) {
      const right = Math.max(last.x + last.w, rect.x + rect.w);
      const bottom = Math.max(last.y + last.h, rect.y + rect.h);
      last.y = Math.min(last.y, rect.y);
      last.w = right - last.x;
      last.h = bottom - last.y;
    } else {
      merged.push({ ...rect });
    }
  }

  return merged;
}

const selectionMenu = new SelectionMenu(document.querySelector<HTMLElement>('#selection-menu')!, container, {
  copy: (text) => void copyText(text),
  mark: (style, color) => addMark(style, color),
  hasMarks: () => marksInSelection().length > 0,
  erase: () => eraseMarks(),
  find: (text) => openSearch(text),
  web: (text) => window.open(`https://www.google.com/search?q=${encodeURIComponent(text.slice(0, 500))}`, '_blank', 'noopener,noreferrer'),
  quote: (text) => void copyText(`${doc.shareUrl}#q=${encodeURIComponent(text.slice(0, 200))}`, t('viewer.quote-copied')),
  count: (text) => {
    const words = text.trim().split(/\s+/).filter(Boolean).length;
    toast(t('viewer.count', words, text.length), 'hash', 'info');
  },
});
void selectionMenu;

function applyQuoteFromHash(): void {
  const match = /[#&]q=([^&]+)/.exec(window.location.hash);

  if (match) {
    const quote = decodeURIComponent(match[1]);
    setTimeout(() => openSearch(quote), 300);
  }
}

renderMarkList();

/* ------------------------------------------------------------------ */
/* External links: confirm before leaving                              */
/* ------------------------------------------------------------------ */

const linkDialog = document.querySelector<HTMLDialogElement>('#link-dialog')!;
let pendingLink = '';

container.addEventListener('click', (event) => {
  const anchor = (event.target as Element).closest<HTMLAnchorElement>('.annotationLayer a[href]');

  if (!anchor) return;

  const href = anchor.getAttribute('href') ?? '';

  if (href.startsWith('#') || href === '') return;

  event.preventDefault();
  event.stopPropagation();
  pendingLink = anchor.href;
  const url = new URL(anchor.href, window.location.href);
  linkDialog.querySelector('[data-host]')!.textContent = url.host || url.protocol;
  linkDialog.querySelector('[data-url]')!.textContent = anchor.href;
  linkDialog.showModal();
}, true);

linkDialog.querySelector('[data-open]')!.addEventListener('click', () => {
  linkDialog.close();
  const url = new URL(pendingLink);

  if (url.protocol === 'http:' || url.protocol === 'https:' || url.protocol === 'mailto:') {
    window.open(pendingLink, '_blank', 'noopener,noreferrer');
  }
});

/* ------------------------------------------------------------------ */
/* Downloads and metadata                                              */
/* ------------------------------------------------------------------ */

/*
 * The reader's own changes (highlights, edited or removed metadata, a new page
 * order) stay in this browser and are applied to every download.
 */
interface MetadataEdit {
  strip?: boolean;
  fields?: Record<string, string>;
  /** ISO times; empty removes the creation date and stamps the download time as modified. */
  dates?: Record<MetaDate, string>;
}

type MetaDate = 'created' | 'modified';
const META_DATES: MetaDate[] = ['created', 'modified'];

const META_FIELDS = ['title', 'author', 'subject', 'keywords', 'creator', 'producer', 'language'];
const metaKey = `spdf:meta:${doc.id}`;

function savedMetadata(): MetadataEdit | null {
  try {
    const value = JSON.parse(localStorage.getItem(metaKey) ?? 'null') as MetadataEdit | null;
    return value && (value.strip || value.fields) ? value : null;
  } catch {
    return null;
  }
}

function saveMetadata(value: MetadataEdit | null): void {
  try {
    if (value) localStorage.setItem(metaKey, JSON.stringify(value));
    else localStorage.removeItem(metaKey);
  } catch {
    /* storage disabled */
  }
}

async function downloadCopy(button: HTMLButtonElement | null): Promise<void> {
  const visible = marks.all().filter((mark) => !mark.hidden);
  const metadata = savedMetadata();

  // Nothing changed: the stored copy as it is.
  if (visible.length === 0 && !metadata) {
    window.location.href = doc.downloadUrl;
    return;
  }

  const view = document.querySelector<HTMLElement>('#metadata-view');
  const dates = metadata?.dates ?? { created: view?.dataset.created ?? '', modified: '' };

  await withBusy(button, async () => {
    const response = await request(`/api/v1/documents/${doc.id}/export`, {
      method: 'POST',
      headers: { 'Content-Type': 'application/json', 'X-Access-Token': doc.token },
      body: JSON.stringify({
        marks: visible.map(({ page, style, color, rects, onDark }) => ({ page, style, color, rects, onDark })),
        stripMetadata: Boolean(metadata?.strip),
        metadata: metadata?.fields
          ? { ...metadata.fields, creationDate: dates.created || undefined, modificationDate: dates.modified || undefined }
          : undefined,
      }),
    });
    await saveResponse(response, doc.name);
    toast(t('viewer.download.edited'), 'download');
  });
}

document.querySelectorAll<HTMLButtonElement>('[data-download]').forEach((button) => button.addEventListener('click', () => {
  void downloadCopy(button);
}));

const metadataForm = document.querySelector<HTMLFormElement>('#metadata-form');
const metadataView = document.querySelector<HTMLElement>('#metadata-view');

/** Shows the saved metadata (or the file's own) in the Details tab. */
function renderMetadata(): void {
  if (!metadataView) return;
  const edit = savedMetadata();
  const rows = metadataView.querySelectorAll<HTMLElement>('[data-meta-field]');
  let shown = 0;

  rows.forEach((row) => {
    const field = row.dataset.metaField!;
    const value = row.querySelector('dd')!;
    value.dataset.original ??= value.textContent ?? '';
    const text = edit?.strip ? '' : edit?.fields ? (edit.fields[field] ?? '').trim() : value.dataset.original;
    value.textContent = text;
    row.hidden = !text;
    if (text) shown++;
  });

  for (const date of META_DATES) {
    const row = metadataView.querySelector<HTMLElement>(`[data-meta-date="${date}"]`)!;
    const value = edit?.strip ? '' : edit?.dates ? edit.dates[date] : originalDate(date);
    const time = row.querySelector('time')!;
    time.dateTime = value;
    time.textContent = value ? formatDate(value) : '';
    row.hidden = !value;
    if (value) shown++;
  }

  metadataView.querySelectorAll<HTMLElement>('[data-meta-extra]').forEach((row) => {
    // A new information dictionary has no custom keys.
    row.hidden = Boolean(edit);
    if (!edit) shown++;
  });

  document.querySelector<HTMLElement>('#metadata-list')!.classList.toggle('hidden', shown === 0);
  document.querySelector<HTMLElement>('#metadata-empty')!.classList.toggle('hidden', shown > 0);
  document.querySelector<HTMLElement>('#metadata-edited')!.hidden = !edit;
}

/** The file's own date, as ISO; empty when it has none. */
function originalDate(date: MetaDate): string {
  return (date === 'created' ? metadataView?.dataset.created : metadataView?.dataset.modified) ?? '';
}

/** An ISO time as the value of a datetime-local field, in local time. */
function toLocalInput(iso: string): string {
  if (!iso) return '';
  const date = new Date(iso);
  if (Number.isNaN(date.getTime())) return '';
  const pad = (value: number): string => String(value).padStart(2, '0');
  return `${date.getFullYear()}-${pad(date.getMonth() + 1)}-${pad(date.getDate())}T${pad(date.getHours())}:${pad(date.getMinutes())}:${pad(date.getSeconds())}`;
}

function fromLocalInput(value: string): string {
  const date = value ? new Date(value) : null;
  return date && !Number.isNaN(date.getTime()) ? date.toISOString() : '';
}

function closeMetadataForm(): void {
  metadataView!.hidden = false;
  metadataForm!.hidden = true;
}

document.querySelector('#metadata-edit')?.addEventListener('click', () => {
  // The form starts from what downloads would carry now.
  const edit = savedMetadata();
  metadataView!.querySelectorAll<HTMLElement>('[data-meta-field]').forEach((row) => {
    const input = metadataForm!.querySelector<HTMLInputElement>(`[name="${row.dataset.metaField}"]`);
    if (input) input.value = row.hidden ? '' : row.querySelector('dd')!.textContent ?? '';
  });
  for (const date of META_DATES) {
    const row = metadataView!.querySelector<HTMLElement>(`[data-meta-date="${date}"]`)!;
    metadataForm!.querySelector<HTMLInputElement>(`[name="${date}"]`)!.value = row.hidden ? '' : toLocalInput(row.querySelector('time')!.dateTime);
  }
  if (edit?.strip) metadataForm!.querySelectorAll('input').forEach((input) => { input.value = ''; });
  metadataView!.hidden = true;
  metadataForm!.hidden = false;
  metadataForm!.querySelector('input')?.focus();
});

document.querySelectorAll('#metadata-cancel, #metadata-back').forEach((button) => button.addEventListener('click', closeMetadataForm));

metadataForm?.addEventListener('submit', (event) => {
  event.preventDefault();
  const fields: Record<string, string> = {};
  META_FIELDS.forEach((field) => {
    fields[field] = (metadataForm.querySelector<HTMLInputElement>(`[name="${field}"]`)?.value ?? '').trim();
  });

  const dates = {} as Record<MetaDate, string>;
  META_DATES.forEach((date) => {
    dates[date] = fromLocalInput(metadataForm.querySelector<HTMLInputElement>(`[name="${date}"]`)?.value ?? '');
  });

  // Saving the file's own values is no change at all (dates compared to the second).
  const sameTime = (a: string, b: string): boolean => (a && b ? Math.floor(Date.parse(a) / 1000) === Math.floor(Date.parse(b) / 1000) : a === b);
  const unchanged = META_FIELDS.every((field) => {
    const row = metadataView!.querySelector<HTMLElement>(`[data-meta-field="${field}"] dd`);
    return (row?.dataset.original ?? row?.textContent ?? '').trim() === fields[field];
  }) && META_DATES.every((date) => sameTime(dates[date], originalDate(date)));

  saveMetadata(unchanged ? null : { fields, dates });
  renderMetadata();
  closeMetadataForm();
  toast(t('viewer.metadata.saved'), 'check');
});

document.querySelector('#metadata-clear')?.addEventListener('click', async (event) => {
  if (!await confirmDialog(t('viewer.metadata.clear-confirm'), true, event.currentTarget as Element)) return;
  saveMetadata({ strip: true });
  renderMetadata();
  closeMetadataForm();
  toast(t('viewer.metadata.cleared'), 'eraser');
});

document.querySelector('#metadata-reset')?.addEventListener('click', () => {
  saveMetadata(null);
  renderMetadata();
  toast(t('viewer.metadata.reset'), 'undo-2');
});

renderMetadata();

async function withBusy(button: HTMLButtonElement | null, task: () => Promise<void>): Promise<void> {
  const original = button?.innerHTML;

  if (button) {
    button.disabled = true;
    button.innerHTML = '<i data-lucide="loader-circle" class="size-4 animate-spin"></i>';
    renderIcons(button);
  }

  try {
    await task();
  } catch (error) {
    toast(error instanceof ApiError ? error.message : t('error.generic'), 'circle-x', 'error');
  } finally {
    if (button && original !== undefined) {
      button.disabled = false;
      button.innerHTML = original;
      renderIcons(button);
    }
  }
}

/* ------------------------------------------------------------------ */
/* Share, report, delete                                               */
/* ------------------------------------------------------------------ */

const reportForm = document.querySelector<HTMLFormElement>('#report-form');

const reportDetails = reportForm?.querySelector<HTMLTextAreaElement>('#report-details');
const reportCount = reportForm?.querySelector<HTMLElement>('[data-report-count]');

function updateReportCount(): void {
  if (reportDetails && reportCount) reportCount.textContent = `${reportDetails.value.length} / ${reportDetails.maxLength}`;
}

reportDetails?.addEventListener('input', updateReportCount);

reportForm?.addEventListener('submit', (event) => {
  event.preventDefault();
  const data = new FormData(reportForm);

  void withBusy(reportForm.querySelector('button[type=submit]'), async () => {
    await request(`/api/v1/documents/${doc.id}/reports`, {
      method: 'POST',
      headers: { 'Content-Type': 'application/json', 'Idempotency-Key': crypto.randomUUID() },
      body: JSON.stringify({ reason: data.get('reason'), details: data.get('details') }),
    });
    reportForm.closest('dialog')?.close();
    reportForm.reset();
    toast(t('viewer.report.sent'), 'check');
    updateReportCount();
  });
});

const openShare = initShareDialog({
  onChange: (_, state) => showExpiry(state.expiresAt),
  onDelete: () => {
    window.location.href = '/?deleted=1';
  },
});

document.querySelectorAll('[data-open-share]').forEach((button) => button.addEventListener('click', () => {
  void openShare({ id: doc.id, name: doc.name, url: doc.shareUrl });
}));

/* ------------------------------------------------------------------ */
/* Keyboard shortcuts                                                  */
/* ------------------------------------------------------------------ */

document.addEventListener('keydown', (event) => {
  const target = event.target as HTMLElement;
  const typing = target.closest('input, textarea, select, [contenteditable]');
  const mod = event.ctrlKey || event.metaKey;

  if (mod && event.key.toLowerCase() === 'f') {
    event.preventDefault();
    openSearch();
    return;
  }

  if (mod && (event.key === '=' || event.key === '+')) {
    event.preventDefault();
    zoom(1);
    return;
  }

  if (mod && event.key === '-') {
    event.preventDefault();
    zoom(-1);
    return;
  }

  if (mod && event.key === '0') {
    event.preventDefault();
    viewer.currentScaleValue = 'page-width';
    return;
  }

  if (event.key === 'F5' && !mod) {
    event.preventDefault();
    present();
    return;
  }

  if (stage.classList.contains('presenting') && !typing) {
    if (['ArrowRight', 'ArrowDown', 'PageDown', ' '].includes(event.key)) {
      event.preventDefault();
      viewer.nextPage();
      return;
    }

    if (['ArrowLeft', 'ArrowUp', 'PageUp'].includes(event.key)) {
      event.preventDefault();
      viewer.previousPage();
      return;
    }
  }

  if (typing || mod || event.altKey) return;

  switch (event.key) {
    case 'j':
    case 'n':
      viewer.nextPage();
      break;
    case 'k':
    case 'p':
      viewer.previousPage();
      break;
    case 'Home':
      viewer.currentPageNumber = 1;
      break;
    case 'End':
      viewer.currentPageNumber = viewer.pagesCount;
      break;
    case 'r':
      viewer.pagesRotation = (viewer.pagesRotation + 90) % 360;
      break;
    case 'i':
      if (!desktop.matches) setPanel(panel.hidden !== false);
      break;
    case 't':
      setThumbs(!thumbsOpen);
      break;
    case '?':
      document.querySelector<HTMLDialogElement>('#shortcuts-dialog')?.showModal();
      break;
    default:
      return;
  }

  event.preventDefault();
});

