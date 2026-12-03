/*
 * Generates the favicon set, PWA icons and the Open Graph image from the
 * brand SVG. Run with `npm run icons`; the output is committed so the build
 * itself does not depend on sharp.
 */
import { mkdirSync, writeFileSync } from 'node:fs';
import { dirname, resolve } from 'node:path';
import { fileURLToPath } from 'node:url';
import sharp from 'sharp';

const root = resolve(dirname(fileURLToPath(import.meta.url)), '../..');
const out = resolve(root, 'src/main/resources/static');
mkdirSync(out, { recursive: true });

/*
 * The brand mark: a shield holding a document with a tick on it. The same shape is used for the
 * favicon, the app icons, the Open Graph card and the logo in the page header.
 */
const mark = `
  <defs>
    <linearGradient id="g" x1="0" y1="0" x2="1" y2="1">
      <stop offset="0" stop-color="#2fcb9e"/>
      <stop offset="1" stop-color="#047a5d"/>
    </linearGradient>
  </defs>
  <path d="M16 1.5 3.5 6.2v9c0 7.6 5.2 13.5 12.5 15.3 7.3-1.8 12.5-7.7 12.5-15.3v-9L16 1.5Z" fill="url(#g)"/>
  <path d="M12 7.5h6.3l3.7 3.7v11.3a1.5 1.5 0 0 1-1.5 1.5H12a1.5 1.5 0 0 1-1.5-1.5V9a1.5 1.5 0 0 1 1.5-1.5Z" fill="#fff"/>
  <path d="M18.3 7.5v2.7a1 1 0 0 0 1 1H22Z" fill="#a7f3d0"/>
  <path d="m13.3 17.4 2.1 2.1 3.9-4.2" fill="none" stroke="#059669" stroke-width="2.1" stroke-linecap="round" stroke-linejoin="round"/>`;

const iconSvg = `<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 32 32">${mark}</svg>`;
writeFileSync(resolve(out, 'icon.svg'), iconSvg.replace(/\n\s*/g, ''));

/* Maskable and touch icons sit on a solid tile with safe-area padding. */
function tile(size, padding, background) {
  const inner = size - padding * 2;
  return `<svg xmlns="http://www.w3.org/2000/svg" width="${size}" height="${size}" viewBox="0 0 ${size} ${size}">
    <rect width="${size}" height="${size}" fill="${background}"/>
    <svg x="${padding}" y="${padding}" width="${inner}" height="${inner}" viewBox="0 0 32 32">${mark}</svg>
  </svg>`;
}

async function png(svg, size, file) {
  const buffer = await sharp(Buffer.from(svg), { density: 384 }).resize(size, size).png({ compressionLevel: 9 }).toBuffer();
  if (file) writeFileSync(resolve(out, file), buffer);
  return buffer;
}

const transparent = (size, art = mark) => `<svg xmlns="http://www.w3.org/2000/svg" width="${size}" height="${size}" viewBox="0 0 32 32">${art}</svg>`;

const ico16 = await png(transparent(16), 16, 'favicon-16x16.png');
const ico24 = await png(transparent(24), 24);
const ico32 = await png(transparent(32), 32, 'favicon-32x32.png');
const ico48 = await png(transparent(48), 48);
const ico64 = await png(transparent(64), 64);
await png(tile(180, 22, '#ffffff'), 180, 'apple-touch-icon.png');
await png(transparent(192), 192, 'icon-192.png');
await png(transparent(512), 512, 'icon-512.png');
await png(tile(512, 96, '#0b0e16'), 512, 'icon-maskable-512.png');

/* ICO container holding PNG images (supported by every current browser). */
function ico(images) {
  const header = Buffer.alloc(6 + images.length * 16);
  header.writeUInt16LE(0, 0);
  header.writeUInt16LE(1, 2);
  header.writeUInt16LE(images.length, 4);
  let offset = header.length;

  images.forEach(({ size, data }, index) => {
    const entry = 6 + index * 16;
    header.writeUInt8(size >= 256 ? 0 : size, entry);
    header.writeUInt8(size >= 256 ? 0 : size, entry + 1);
    header.writeUInt8(0, entry + 2);
    header.writeUInt8(0, entry + 3);
    header.writeUInt16LE(1, entry + 4);
    header.writeUInt16LE(32, entry + 6);
    header.writeUInt32LE(data.length, entry + 8);
    header.writeUInt32LE(offset, entry + 12);
    offset += data.length;
  });

  return Buffer.concat([header, ...images.map((image) => image.data)]);
}

writeFileSync(resolve(out, 'favicon.ico'), ico([
  { size: 16, data: ico16 },
  { size: 24, data: ico24 },
  { size: 32, data: ico32 },
  { size: 48, data: ico48 },
  { size: 64, data: ico64 },
]));

writeFileSync(resolve(out, 'site.webmanifest'), JSON.stringify({
  name: 'SecurePDF',
  short_name: 'SecurePDF',
  description: 'Open any PDF without the risk.',
  start_url: '/',
  display: 'standalone',
  background_color: '#0b0e16',
  theme_color: '#04785c',
  icons: [
    { src: '/icon-192.png', sizes: '192x192', type: 'image/png' },
    { src: '/icon-512.png', sizes: '512x512', type: 'image/png' },
    { src: '/icon-maskable-512.png', sizes: '512x512', type: 'image/png', purpose: 'maskable' },
  ],
}, null, 2) + '\n');

/* Open Graph card, 1200 x 630. */
const og = `<svg xmlns="http://www.w3.org/2000/svg" width="1200" height="630" viewBox="0 0 1200 630">
  <defs>
    <radialGradient id="glow" cx="0.78" cy="0.2" r="0.7">
      <stop offset="0" stop-color="#10b981" stop-opacity="0.45"/>
      <stop offset="1" stop-color="#10b981" stop-opacity="0"/>
    </radialGradient>
    <linearGradient id="text" x1="0" y1="0" x2="1" y2="0">
      <stop offset="0" stop-color="#6ee7c5"/>
      <stop offset="1" stop-color="#5eead4"/>
    </linearGradient>
    <pattern id="grid" width="40" height="40" patternUnits="userSpaceOnUse">
      <path d="M40 0H0V40" fill="none" stroke="#ffffff" stroke-opacity="0.05"/>
    </pattern>
  </defs>
  <rect width="1200" height="630" fill="#0b0e16"/>
  <rect width="1200" height="630" fill="url(#grid)"/>
  <rect width="1200" height="630" fill="url(#glow)"/>
  <svg x="80" y="86" width="96" height="96" viewBox="0 0 32 32">${mark}</svg>
  <text x="196" y="150" font-family="Inter, Segoe UI, Helvetica, Arial, sans-serif" font-size="44" font-weight="700" fill="#ffffff">Secure<tspan fill="#34d3a6">PDF</tspan></text>
  <text x="80" y="322" font-family="Inter, Segoe UI, Helvetica, Arial, sans-serif" font-size="76" font-weight="800" fill="#ffffff" letter-spacing="-2">Open any PDF.</text>
  <text x="80" y="410" font-family="Inter, Segoe UI, Helvetica, Arial, sans-serif" font-size="76" font-weight="800" fill="url(#text)" letter-spacing="-2">Leave the malware behind.</text>
  <text x="80" y="500" font-family="Inter, Segoe UI, Helvetica, Arial, sans-serif" font-size="30" fill="#9aa3b5">Scripts, attachments and booby-trapped actions removed before you read.</text>
  <text x="80" y="566" font-family="JetBrains Mono, Consolas, monospace" font-size="24" fill="#5c6477">pdf.despical.dev</text>
</svg>`;
writeFileSync(resolve(out, 'og-image.png'), await sharp(Buffer.from(og)).png({ compressionLevel: 9 }).toBuffer());

console.log('Icons written to', out);
