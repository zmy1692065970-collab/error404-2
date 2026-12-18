import { defineConfig } from 'vite'
import vue from '@vitejs/plugin-vue'

export default defineConfig({
  plugins: [vue()],
  server: {
    host: '127.0.0.1', port: 5174, strictPort: true,
    // 编辑器的原子写入会在 src 下留下临时目录，watch 它们会触发 EBUSY 把 dev server 带崩
    watch: { ignored: ['**/.*.tmpdir/**', '**/.*.tmp', '**/node_modules/**', '**/dist/**'] },
    proxy: { '/api': 'http://127.0.0.1:18081' }
  }
})
