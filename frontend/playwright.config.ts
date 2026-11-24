import { defineConfig, devices } from '@playwright/test'

const PORT = 5179

/** 역할별 화면 시험 (5-5 P6). API 는 e2e/mock.ts 가 역할별 정책 결과로 흉내 낸다(클러스터 없이 돈다) */
export default defineConfig({
  testDir: './e2e',
  fullyParallel: true,
  forbidOnly: Boolean(process.env.CI),
  reporter: [['list']],
  use: {
    baseURL: `http://127.0.0.1:${PORT}`,
    locale: 'ko-KR',
    timezoneId: 'Asia/Seoul',
    trace: 'retain-on-failure',
  },
  projects: [
    { name: 'desktop', use: { ...devices['Desktop Chrome'], viewport: { width: 1280, height: 860 } } },
    { name: 'mobile', use: { ...devices['Pixel 7'] }, grep: /@mobile/ },
  ],
  webServer: {
    command: 'npx vite',
    env: { TELOS_PORTAL_WEB_PORT: String(PORT), TELOS_PORTAL_API: 'http://127.0.0.1:9' },
    url: `http://127.0.0.1:${PORT}`,
    reuseExistingServer: !process.env.CI,
    timeout: 60_000,
  },
})
