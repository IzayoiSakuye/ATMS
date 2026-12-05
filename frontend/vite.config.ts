import vue from '@vitejs/plugin-vue'
import { defineConfig } from 'vite'
import { config } from './src/config/index.ts'

export default defineConfig({
  plugins: [vue()],
  server: {
    proxy: {
      [`^${config.apiBaseUrl}(?:[/?]|$)`]: {
        target: config.devProxyTarget,
        changeOrigin: true,
      },
    },
  },
})
