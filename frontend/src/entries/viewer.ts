import '../styles/app.css';
import '../styles/viewer.css';
import * as pdfjs from 'pdfjs-dist';
import { EventBus, LinkTarget, PDFFindController, PDFLinkService, PDFViewer } from 'pdfjs-dist/web/pdf_viewer.mjs';
import workerUrl from 'pdfjs-dist/build/pdf.worker.min.mjs?url';
import { initCommon, toast, copyText, confirmDialog } from '../lib/ui';
import { t } from '../lib/i18n';
import { request, saveResponse, ApiError, findUpload, forgetUpload } from '../lib/api';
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
const loading = pdfjs.getDocument({
  url: doc.fileUrl,
  cMapUrl: `${assets}cmaps/`,
  cMapPacked: true,
  standardFontDataUrl: `${assets}standard_fonts/`,
  wasmUrl: `${assets}wasm/`,
  iccUrl: `${assets}iccs/`,
  enableXfa: false,
  disableAutoFetch: true,
  rangeChunkSize: 256 * 1024,
});

const pageInput = document.querySelector<HTMLInputElement>('#page-number')!;
const pageCount = document.querySelector<HTMLElement>('#page-count')!;
const zoomSelect = document.querySelector<HTMLSelectElement>('#zoom-select')!;
const progress = document.querySelector<HTMLElement>('#load-progress')!;

loading.onProgress = ({ loaded, total }: { loaded: number; total: number }) => {
  if (total) progress.style.width = `${Math.min(100, (loaded / total) * 100)}%`;
};

loading.promise.then((pdf) => {
  viewer.setDocument(pdf);
  linkService.setDocument(pdf, null);
  pageCount.textContent = String(pdf.numPages);
  pageInput.max = String(pdf.numPages);
  document.querySelector('#viewer-loading')?.remove();
  progress.parentElement?.classList.add('opacity-0');
  buildThumbnails(pdf);
}).catch((error: Error) => {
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
pageInput.addEventListener('change', () => {
  const page = Math.min(Math.max(1, Number(pageInput.value) || 1), viewer.pagesCount);
  viewer.currentPageNumber = page;
});

document.querySelector('#rotate')?.addEventListener('click', () => {
  viewer.pagesRotation = (viewer.pagesRotation + 90) % 360;
});

document.querySelector('#invert-pages')?.addEventListener('click', (event) => {
  const enabled = document.documentElement.classList.toggle('invert-pages');
  (event.currentTarget as HTMLElement).setAttribute('aria-pressed', String(enabled));
});

document.querySelector('#fullscreen')?.addEventListener('click', () => {
  if (document.fullscreenElement) void document.exitFullscreen();
  else void document.documentElement.requestFullscreen();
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

function setPanel(open: boolean): void {
  panel.hidden = !open;
  document.querySelector('#toggle-panel')?.setAttribute('aria-pressed', String(open));
}

function setThumbs(open: boolean): void {
  thumbs.hidden = !open;
  document.querySelector('#toggle-thumbs')?.setAttribute('aria-pressed', String(open));
}

document.querySelector('#toggle-panel')!.addEventListener('click', () => setPanel(panel.hidden !== false));
document.querySelector('#toggle-thumbs')?.addEventListener('click', () => setThumbs(thumbs.hidden !== false));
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
}

document.querySelectorAll<HTMLElement>('[data-tab]').forEach((tab) => {
  tab.addEventListener('click', () => showTab(tab.dataset.tab!));
});

document.querySelectorAll<HTMLElement>('[data-open-tab]').forEach((button) => {
  button.addEventListener('click', () => showTab(button.dataset.openTab!));
});

/* ------------------------------------------------------------------ */
/* Thumbnails                                                          */
/* ------------------------------------------------------------------ */

function buildThumbnails(pdf: pdfjs.PDFDocumentProxy): void {
  const list = document.querySelector<HTMLElement>('#thumbnail-list')!;
  const count = Math.min(pdf.numPages, 500);
  const fragment = document.createDocumentFragment();

  for (let number = 1; number <= count; number++) {
    const button = document.createElement('button');
    button.type = 'button';
    button.className = 'spdf-thumb group block w-full rounded-lg p-1.5 text-center transition hover:bg-ink-100 dark:hover:bg-ink-800';
    button.dataset.page = String(number);
    button.innerHTML = `<div class="aspect-[3/4] overflow-hidden rounded-md bg-white shadow-sm ring-1 ring-ink-200 dark:ring-ink-700"></div>
      <span class="mt-1 block text-[11px] font-medium text-ink-500">${number}</span>`;
    button.addEventListener('click', () => {
      viewer.currentPageNumber = number;
    });
    fragment.append(button);
  }

  list.append(fragment);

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
}

function highlightThumbnail(number: number): void {
  document.querySelectorAll<HTMLElement>('.spdf-thumb').forEach((thumb) => {
    const active = Number(thumb.dataset.page) === number;
    thumb.classList.toggle('bg-brand-50', active);
    thumb.classList.toggle('dark:bg-brand-500/10', active);

    if (active && !thumbs.hidden) {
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
  searchInput.classList.toggle('!border-rose-400', notFound && searchInput.value.length > 0);
  searchCount.textContent = notFound && searchInput.value
    ? t('viewer.search.none')
    : matchesCount.total ? t('viewer.search.count', matchesCount.current, matchesCount.total) : '';
});

/* ------------------------------------------------------------------ */
/* Selection menu and on-screen marks                                  */
/* ------------------------------------------------------------------ */

const marks = new MarkStore(doc.id);

function renderMarksForPage(pageNumber: number): void {
  const page = viewerElement.querySelector<HTMLElement>(`.page[data-page-number="${pageNumber}"]`);

  if (!page) return;

  let layer = page.querySelector<HTMLElement>('.spdf-mark-layer');

  if (!layer) {
    layer = document.createElement('div');
    layer.className = 'spdf-mark-layer';
    page.append(layer);
  }

  layer.replaceChildren();

  for (const mark of marks.forPage(pageNumber)) {
    for (const rect of mark.rects) {
      const element = document.createElement('div');
      element.className = 'spdf-mark';
      element.dataset.style = mark.style;
      element.style.setProperty('--mark-color', mark.color);
      element.style.background = `${mark.color}66`;
      element.style.left = `${rect.x * 100}%`;
      element.style.top = `${rect.y * 100}%`;
      element.style.width = `${rect.w * 100}%`;
      element.style.height = `${rect.h * 100}%`;
      layer.append(element);
    }
  }
}

function renderAllMarks(): void {
  viewerElement.querySelectorAll<HTMLElement>('.page[data-page-number]').forEach((page) => {
    renderMarksForPage(Number(page.dataset.pageNumber));
  });
  renderMarkList();
}

eventBus.on('pagerendered', ({ pageNumber }: { pageNumber: number }) => renderMarksForPage(pageNumber));

function renderMarkList(): void {
  const list = document.querySelector<HTMLElement>('#mark-list');
  const empty = document.querySelector<HTMLElement>('#mark-empty');
  const clear = document.querySelector<HTMLElement>('#mark-clear');

  if (!list) return;

  const all = marks.all();
  list.replaceChildren();
  if (empty) empty.hidden = all.length > 0;
  if (clear) clear.hidden = all.length === 0;

  for (const mark of all) {
    const item = document.createElement('li');
    item.className = 'group flex items-start gap-2 rounded-lg p-2 hover:bg-ink-50 dark:hover:bg-ink-800/60';
    item.innerHTML = `
      <span class="mt-1 size-2.5 shrink-0 rounded-full"></span>
      <button type="button" class="min-w-0 flex-1 text-left">
        <span class="line-clamp-2 text-xs text-ink-700 dark:text-ink-200"></span>
        <span class="mt-0.5 block text-[11px] text-ink-400"></span>
      </button>
      <button type="button" class="icon-btn size-7 opacity-0 group-hover:opacity-100" data-remove><i data-lucide="x" class="size-3.5"></i></button>`;
    (item.firstElementChild as HTMLElement).style.background = mark.color;
    item.querySelector('button span')!.textContent = mark.text;
    item.querySelectorAll('button span')[1].textContent = t('viewer.marks.page', mark.page);
    item.querySelector('button')!.addEventListener('click', () => {
      viewer.currentPageNumber = mark.page;
    });
    item.querySelector('[data-remove]')!.addEventListener('click', () => {
      marks.remove(mark.id);
      renderAllMarks();
    });
    list.append(item);
  }

  renderIcons(list);
}

document.querySelector('#mark-clear')?.addEventListener('click', async () => {
  if (await confirmDialog(t('viewer.marks.clear-confirm'))) {
    marks.clear();
    renderAllMarks();
  }
});

function addMark(style: Mark['style'], color: string): void {
  const selection = window.getSelection();

  if (!selection || selection.isCollapsed) return;

  const range = selection.getRangeAt(0);
  const text = selection.toString().trim();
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
    marks.add({ page, rects: mergeRects(rects), color, style, text: text.slice(0, 280) });
  }

  selection.removeAllRanges();
  renderAllMarks();
  toast(t(`viewer.marks.added.${style}`), style === 'highlight' ? 'highlighter' : style);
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
  highlight: (color) => addMark('highlight', color),
  underline: (color) => addMark('underline', color),
  strike: (color) => addMark('strike', color),
  find: (text) => openSearch(text),
  web: (text) => window.open(`https://duckduckgo.com/?q=${encodeURIComponent(text)}`, '_blank', 'noopener,noreferrer'),
  quote: (text) => void copyText(`${doc.shareUrl}#q=${encodeURIComponent(text.slice(0, 200))}`, t('viewer.quote-copied')),
  count: (text) => {
    const words = text.trim().split(/\s+/).filter(Boolean).length;
    toast(t('viewer.count', words, text.length), 'type', 'info');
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

document.querySelectorAll('[data-download]').forEach((button) => button.addEventListener('click', () => {
  window.location.href = doc.downloadUrl;
}));

const metadataForm = document.querySelector<HTMLFormElement>('#metadata-form');

document.querySelector('#metadata-edit')?.addEventListener('click', () => {
  document.querySelector<HTMLElement>('#metadata-view')!.hidden = true;
  metadataForm!.hidden = false;
  metadataForm!.querySelector('input')?.focus();
});

document.querySelector('#metadata-cancel')?.addEventListener('click', () => {
  document.querySelector<HTMLElement>('#metadata-view')!.hidden = false;
  metadataForm!.hidden = true;
});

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

metadataForm?.addEventListener('submit', (event) => {
  event.preventDefault();
  const data = Object.fromEntries(new FormData(metadataForm).entries());

  void withBusy(metadataForm.querySelector('button[type=submit]'), async () => {
    const response = await request(`/api/v1/documents/${doc.id}/metadata`, {
      method: 'POST',
      headers: { 'Content-Type': 'application/json', 'X-Access-Token': doc.token },
      body: JSON.stringify(data),
    });
    await saveResponse(response, doc.name);
    toast(t('viewer.metadata.downloaded'), 'download');
  });
});

document.querySelector<HTMLButtonElement>('#metadata-strip')?.addEventListener('click', (event) => {
  void withBusy(event.currentTarget as HTMLButtonElement, async () => {
    const response = await request(`/api/v1/documents/${doc.id}/metadata/strip`, {
      method: 'POST',
      headers: { 'X-Access-Token': doc.token },
    });
    await saveResponse(response, doc.name);
    toast(t('viewer.metadata.stripped'), 'eraser');
  });
});

/* ------------------------------------------------------------------ */
/* Share, report, delete                                               */
/* ------------------------------------------------------------------ */

document.querySelector('#native-share')?.addEventListener('click', () => {
  if (navigator.share) {
    void navigator.share({ title: doc.name, url: doc.shareUrl }).catch(() => undefined);
  } else {
    void copyText(doc.shareUrl);
  }
});

const reportForm = document.querySelector<HTMLFormElement>('#report-form');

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
    toast(t('viewer.report.sent'), 'flag');
  });
});

const ownUpload = findUpload(doc.id);
const deleteSection = document.querySelector<HTMLElement>('#owner-tools');

if (ownUpload && deleteSection) {
  deleteSection.hidden = false;
  const deleteLink = `${doc.shareUrl}/delete#${ownUpload.deleteToken}`;
  deleteSection.querySelector<HTMLInputElement>('[data-delete-link]')!.value = deleteLink;

  deleteSection.querySelector('[data-delete-now]')!.addEventListener('click', async (event) => {
    if (!(await confirmDialog(t('viewer.delete.confirm'), true))) return;

    void withBusy(event.target as HTMLButtonElement, async () => {
      await request(`/api/v1/documents/${doc.id}`, {
        method: 'DELETE',
        headers: { 'X-Delete-Token': ownUpload.deleteToken, 'Idempotency-Key': `del-${doc.id}` },
      });
      forgetUpload(doc.id);
      window.location.href = '/?deleted=1';
    });
  });
}

/* First visit right after uploading: show the share sheet once. */
if (new URLSearchParams(window.location.search).has('new')) {
  history.replaceState(null, '', window.location.pathname + window.location.hash);
  const dialog = document.querySelector<HTMLDialogElement>('#created-dialog');

  if (dialog) {
    if (ownUpload) {
      dialog.querySelector<HTMLInputElement>('[data-delete-link]')!.value =
        `${doc.shareUrl}/delete#${ownUpload.deleteToken}`;
    } else {
      dialog.querySelector<HTMLElement>('[data-delete-row]')!.hidden = true;
    }

    dialog.showModal();
  }
}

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
      setPanel(panel.hidden !== false);
      break;
    case 't':
      setThumbs(thumbs.hidden !== false);
      break;
    case '?':
      document.querySelector<HTMLDialogElement>('#shortcuts-dialog')?.showModal();
      break;
    default:
      return;
  }

  event.preventDefault();
});

