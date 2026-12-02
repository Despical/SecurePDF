import { defineConfig, type Plugin } from 'vite';
import tailwindcss from '@tailwindcss/vite';
import { copyFileSync, existsSync, mkdirSync, readdirSync } from 'node:fs';
import { resolve } from 'node:path';

const outDir = resolve(__dirname, '../build/frontend/static/dist');

/**
 * Copies the PDF.js runtime assets (CMaps, standard fonts, image decoders)
 * next to the bundle. The QuickJS sandbox is deliberately left out: PDF
 * JavaScript must never run, so its engine is never even served.
 */
/**
 * Recursive copy without fs.cpSync, whose native implementation crashes Node 22
 * on Windows when the path contains non-ASCII characters.
 */
function copyDir(from: string, to: string): void {
  mkdirSync(to, { recursive: true });
  for (const entry of readdirSync(from, { withFileTypes: true })) {
    const source = resolve(from, entry.name);
    const target = resolve(to, entry.name);
    if (entry.isDirectory()) {
      copyDir(source, target);
    } else {
      copyFileSync(source, target);
    }
  }
}

function pdfjsAssets(): Plugin {
  const source = resolve(__dirname, 'node_modules/pdfjs-dist');
  return {
    name: 'securepdf-pdfjs-assets',
    apply: 'build',
    closeBundle() {
      const target = resolve(outDir, 'pdfjs');
      mkdirSync(target, { recursive: true });
      for (const dir of ['cmaps', 'standard_fonts', 'iccs']) {
        copyDir(resolve(source, dir), resolve(target, dir));
      }
      const wasm = resolve(target, 'wasm');
      mkdirSync(wasm, { recursive: true });
      for (const file of readdirSync(resolve(source, 'wasm'))) {
        if (!file.startsWith('quickjs') && !file.startsWith('LICENSE_PDFJS_QUICKJS') && !file.startsWith('LICENSE_QUICKJS')) {
          copyFileSync(resolve(source, 'wasm', file), resolve(wasm, file));
        }
      }
      if (!existsSync(resolve(target, 'cmaps'))) {
        throw new Error('PDF.js assets were not copied');
      }
    },
  };
}

export default defineConfig({
  base: '/dist/',
  publicDir: false,
  plugins: [tailwindcss(), pdfjsAssets()],
  build: {
    outDir,
    emptyOutDir: true,
    manifest: true,
    target: 'es2022',
    sourcemap: false,
    cssCodeSplit: true,
    assetsInlineLimit: 0,
    chunkSizeWarningLimit: 1500,
    rollupOptions: {
      input: {
        home: resolve(__dirname, 'src/entries/home.ts'),
        viewer: resolve(__dirname, 'src/entries/viewer.ts'),
        page: resolve(__dirname, 'src/entries/page.ts'),
        remove: resolve(__dirname, 'src/entries/delete.ts'),
        admin: resolve(__dirname, 'src/entries/admin.ts'),
      },
    },
  },
});
