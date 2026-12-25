import tailwindcss from '@tailwindcss/vite';
import react from '@vitejs/plugin-react';
import type { ProxyOptions } from 'vite';
import { defineConfig } from 'vitest/config';

// Pages and API share one address in production, so the dev proxy drops the browser's Origin header
// and the API doesn't need to allow the dev server as another site.
const backend: ProxyOptions = {
  target: process.env.BACKEND_URL ?? 'http://localhost:8080',
  // For live tracking.
  ws: true,
  configure: (proxy) => proxy.on('proxyReq', (request) => request.removeHeader('origin')),
};

export default defineConfig({
  plugins: [react(), tailwindcss()],
  server: { port: 5173, proxy: { '/api': backend, '/media': backend } },
  build: { sourcemap: true },
  test: { environment: 'jsdom', setupFiles: './src/test/setup.ts', css: false },
});
