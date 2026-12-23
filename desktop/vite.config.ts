import { svelte } from '@sveltejs/vite-plugin-svelte'
import { defineConfig } from 'vite'

// 組み立てた画面は dist/ に置き、Rust が exe に組み込む
export default defineConfig({
  plugins: [svelte()],
  build: { target: 'esnext' },
})
