import { SvelteMap } from 'svelte/reactivity'

// 表紙の縦横の比を覚えておき、次からは読み込む前に並びを決める（本棚が横にずれないように）
const KEY = 'coverRatios'
const saved = new SvelteMap<string, number>(JSON.parse(localStorage.getItem(KEY) ?? '[]'))

export const NO_COVER_RATIO = 0.7

export const ratioOf = (id: string) => saved.get(id) ?? NO_COVER_RATIO

/** 比は 0.5〜1.6 に収める。それより細い・横に長い絵は切り取る */
export function rememberRatio(id: string, img: HTMLImageElement) {
  const ratio = Math.min(1.6, Math.max(0.5, img.naturalWidth / img.naturalHeight || NO_COVER_RATIO))
  if (saved.get(id) === ratio) return
  saved.set(id, ratio)
  localStorage.setItem(KEY, JSON.stringify([...saved]))
}
