# frontend

React 19 + TypeScript (strict) + Vite + Tailwind v4. See the repo root
[`README.md`](../README.md) and [`CLAUDE.md`](../CLAUDE.md) for how this fits together.

```bash
npm install
npm run dev      # dev server, proxies /api to localhost:8080
npm test         # Vitest
npm run lint      # Biome
npm run format    # Biome, writes
npm run build     # tsc -b && vite build
```

No design has been chosen yet (`docs/08-DESIGN.md`, landing in M3) and no game UI exists yet
(`src/games/*`, also M3). `src/api/schema.d.ts` will be generated from the backend's OpenAPI
spec once real endpoints exist — never hand-write it.
