import { SvelteMap } from 'svelte/reactivity'

// 木目は作るのに時間がかかるので、画面を止めないように裏で作り、届くまでは地の色だけを見せる
const worker = new Worker(new URL('./wood.worker.ts', import.meta.url), { type: 'module' })
const asked = new Set<string>()
const made = new SvelteMap<string, string>()
worker.onmessage = ({ data }: MessageEvent<{ key: string; blob: Blob }>) => made.set(data.key, `url(${URL.createObjectURL(data.blob)})`)

export function wood(what: 'wall' | 'chip' | 'plank', i: number) {
  const key = `${what}-${i}`
  if (!asked.has(key)) {
    asked.add(key)
    worker.postMessage(key)
  }
  return made.get(key) ?? 'none'
}

/** 面に敷く紙の目。ダークは白、ライトは茶の点 */
export function grain(light: boolean) {
  const canvas = Object.assign(document.createElement('canvas'), { width: 96, height: 96 })
  const cx = canvas.getContext('2d')!
  const image = cx.createImageData(96, 96)
  for (let i = 0; i < image.data.length; i += 4) image.data.set(light ? [58, 46, 32, Math.random() * Math.random() * 14] : [255, 255, 255, Math.random() * Math.random() * 22], i)
  cx.putImageData(image, 0, 0)
  return `url(${canvas.toDataURL()})`
}
