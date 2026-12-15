import { defineConfig } from 'vite';
import react from '@vitejs/plugin-react';

// Builds straight into Spring Boot's static folder, so `./gradlew bootRun` serves the UI with no Node at runtime.
// `npm run dev` runs a hot-reloading dev server on :5173 that forwards /api to the Java app on :8080.
export default defineConfig({
  plugins: [react()],
  build: { outDir: '../src/main/resources/static', emptyOutDir: true },
  server: { proxy: { '/api': 'http://localhost:8080' } },
});
