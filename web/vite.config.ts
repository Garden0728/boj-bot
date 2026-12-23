import { defineConfig } from 'vite'
import react from '@vitejs/plugin-react'

// 개발할 때는 /api 요청을 Spring 서버(8080)로 넘긴다. CORS 설정이 필요 없다.
export default defineConfig({
  plugins: [react()],
  server: {
    port: 5173,
    // docs/records/records.json을 읽으려고 레포 루트까지 허용한다.
    fs: { allow: ['..'] },
    proxy: {
      '/api': 'http://localhost:8080',
    },
  },
})
