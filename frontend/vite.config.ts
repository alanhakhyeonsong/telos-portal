/// <reference types="vitest/config" />
import { fileURLToPath, URL } from 'node:url'
import react from '@vitejs/plugin-react'
import { defineConfig } from 'vite'

// 로컬 개발(make portal-dev WEB=true): 브라우저는 Vite(127.0.0.1:18080) 한 곳만 본다. BFF 경로는 portal-app 으로 넘긴다.
// Management 배포의 Gateway 와 같은 모양이다(/api·로그인·로그아웃은 BE, 나머지는 FE). Host 를 바꾸지 않아야(changeOrigin false)
// BE 가 OIDC redirect_uri 를 브라우저가 보는 주소(Keycloak 에 등록된 127.0.0.1:18080)로 만든다
const api = process.env.TELOS_PORTAL_API ?? 'http://127.0.0.1:18081'
const bff = ['/api', '/oauth2', '/login', '/logout', '/swagger-ui', '/v3/api-docs']

export default defineConfig({
  plugins: [react()],
  resolve: { alias: { '@': fileURLToPath(new URL('./src', import.meta.url)) } },
  server: {
    host: '127.0.0.1',
    port: Number(process.env.TELOS_PORTAL_WEB_PORT ?? 5173),
    strictPort: true,
    proxy: Object.fromEntries(bff.map((path) => [path, { target: api, changeOrigin: false, ws: false }])),
  },
  // 첫 묶음은 react-dom·router·Radix 가 대부분이다(gzip 약 160 kB). 화면은 경로별로 나눠 받는다
  build: { sourcemap: false, target: 'es2023', chunkSizeWarningLimit: 600 },
  test: {
    environment: 'jsdom',
    setupFiles: ['./src/test/setup.ts'],
    include: ['src/**/*.test.{ts,tsx}'],
    css: false,
  },
})
