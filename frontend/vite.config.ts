import { loadEnv } from 'vite';
import { defineConfig } from 'vitest/config';
import react from '@vitejs/plugin-react';

export default defineConfig(({ mode }) => {
  const env = loadEnv(mode, process.cwd(), 'VITE_');
  const apiProxy = env.VITE_API_PROXY ?? 'http://localhost:8080';
  return {
    plugins: [react()],
    server: {
      proxy: {
        '/api': { target: apiProxy, changeOrigin: true },
        '/actuator': { target: apiProxy, changeOrigin: true },
      },
    },
    test: {
      environment: 'jsdom',
      globals: false,
      setupFiles: ['./src/test/setup.ts'],
      include: ['src/**/*.test.{ts,tsx}'],
    },
  };
});
