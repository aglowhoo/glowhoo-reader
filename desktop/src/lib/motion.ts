import { prefersReducedMotion } from 'svelte/motion'
import { quintOut } from 'svelte/easing'
import { fade, slide, type TransitionConfig } from 'svelte/transition'

// quintOut は DESIGN.md の EaseOutStrong とほぼ同じ曲線

/** 本の詳細：下へ広がりながら浮かぶ */
export function unfold(node: Element, _?: unknown, side?: { direction: string }): TransitionConfig {
  const duration = side?.direction === 'out' ? 160 : 220
  if (prefersReducedMotion.current) return fade(node, { duration })
  const { css } = slide(node, {})
  return { duration, easing: quintOut, css: (t, u) => `${css!(t, u)};opacity:${t}` }
}

/** 下からせり上がる（知らせ、選ぶモードのバー） */
export function rise(_: Element, __?: unknown, side?: { direction: string }): TransitionConfig {
  const move = prefersReducedMotion.current ? 0 : 12
  return { duration: side?.direction === 'out' ? 140 : 200, easing: quintOut, css: (t, u) => `opacity:${t};translate:0 ${u * move}px` }
}

/** 右の端から入る（検索のパネル） */
export function slideIn(_: Element, __?: unknown, side?: { direction: string }): TransitionConfig {
  const move = prefersReducedMotion.current ? 0 : 24
  return { duration: side?.direction === 'out' ? 140 : 200, easing: quintOut, css: (t, u) => `opacity:${t};translate:${u * move}px 0` }
}
