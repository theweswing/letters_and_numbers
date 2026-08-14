/// <reference types="vitest/config" />
import tailwindcss from '@tailwindcss/vite'
import react from '@vitejs/plugin-react'
import { defineConfig } from 'vite'

// https://vite.dev/config/
export default defineConfig({
  plugins: [react(), tailwindcss()],
  server: {
    host: true,
    proxy: {
      // Dev-time only. docs/06-SECURITY.md §6: the SPA is same-origin in every real
      // environment; this proxy is what makes that true in `npm run dev` too, instead of
      // reaching for a permissive CORS config. Overridable because the target differs
      // between running on bare metal (`localhost:8080`) and inside the compose network
      // (`api:8080`, set via VITE_API_PROXY_TARGET in docker-compose.yml).
      '/api': process.env.VITE_API_PROXY_TARGET ?? 'http://localhost:8080',
    },
  },
  test: {
    environment: 'jsdom',
    setupFiles: ['./src/test/setup.ts'],
    globals: false,
  },
})
