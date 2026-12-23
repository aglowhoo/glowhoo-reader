<script lang="ts">
  import { onMount, tick } from 'svelte'
  import { prefersReducedMotion } from 'svelte/motion'
  import { reader } from '../lib/reader.svelte'

  // 挿絵の拡大。大きさと位置の決め方は、スマホ版の ImageZoom.kt と同じ。
  // 画面に収まる大きさを 1 とした倍率 s と、窓の真ん中からのずれ x・y で持つ
  type View = { s: number; x: number; y: number }
  const ZOOM_MS = 280
  const MAX = 6

  const from = reader.image!
  let w = $state(innerWidth)
  let h = $state(innerHeight)
  let size = $state({ w: 1, h: 1 })
  let view = $state<View>({ s: 1, x: 0, y: 0 })
  let ready = $state(false)
  /** 背景を敷いているか */
  let open = $state(false)
  let moving = $state(false)
  /** 開いたあとに窓の大きさが変わった（本文の挿絵の位置も変わっている） */
  let resized = $state(false)
  let grip = $state<{ x: number; y: number } | null>(null)
  let img: HTMLImageElement
  let timer = 0

  const fit = $derived(Math.min(w / size.w, h / size.h))
  const base = $derived({ w: size.w * fit, h: size.h * fit })
  const fill = $derived(Math.max(w / base.w, h / base.h, 2))

  /** 絵の端が窓の内側に入らないように収める（窓より小さい向きは真ん中にそろえる） */
  function clamp({ s, x, y }: View): View {
    const mx = Math.max(0, (base.w * s - w) / 2)
    const my = Math.max(0, (base.h * s - h) / 2)
    return { s, x: Math.min(mx, Math.max(-mx, x)), y: Math.min(my, Math.max(-my, y)) }
  }

  /** 本文の中で見えていた位置と大きさ */
  function place(): View {
    if (!from.rect || resized) return { s: 1, x: 0, y: 0 }
    const [x, y, rw, rh] = from.rect
    return { s: Math.min((rw * w) / base.w, (rh * h) / base.h) || 1, x: (x + rw / 2 - 0.5) * w, y: (y + rh / 2 - 0.5) * h }
  }

  function move(to: View, then?: () => void) {
    clearTimeout(timer)
    moving = true
    view = to
    timer = setTimeout(() => {
      moving = false
      then?.()
    }, prefersReducedMotion.current ? 0 : ZOOM_MS)
  }

  /** 窓の中の点 px・py にある絵の所を動かさずに、倍率を変えた形 */
  function zoomAt(px: number, py: number, s: number): View {
    const cx = px - w / 2
    const cy = py - h / 2
    return clamp({ s, x: cx - ((cx - view.x) * s) / view.s, y: cy - ((cy - view.y) * s) / view.s })
  }

  async function loaded() {
    size = { w: img.naturalWidth || w, h: img.naturalHeight || h }
    view = place()
    ready = true
    await tick()
    img.getBoundingClientRect() // ここから動き始めるように、いちど置く
    open = true
    move(zoomAt(from.x * w, from.y * h, fill))
  }

  $effect(() => {
    if (!reader.imageClosing) return
    if (!ready) return void (reader.image = null)
    open = false
    move(place(), () => (reader.image = null))
  })

  onMount(() => () => clearTimeout(timer))

  function wheel(e: WheelEvent) {
    e.preventDefault()
    if (!ready || reader.imageClosing) return
    moving = false
    view = zoomAt(e.clientX, e.clientY, Math.min(Math.max(MAX, fill), Math.max(1, view.s * Math.exp(-e.deltaY * 0.002))))
  }

  function down(e: PointerEvent & { currentTarget: HTMLElement }) {
    if (e.button !== 0 || !ready || reader.imageClosing) return
    e.currentTarget.setPointerCapture(e.pointerId)
    grip = { x: e.clientX - view.x, y: e.clientY - view.y }
  }

  function drag(e: PointerEvent) {
    if (!grip || reader.imageClosing) return
    const to = clamp({ s: view.s, x: e.clientX - grip.x, y: e.clientY - grip.y })
    if (to.x === view.x && to.y === view.y) return
    moving = false
    view = to
  }

  function resize() {
    w = innerWidth
    h = innerHeight
    resized = true
    moving = false
    view = clamp(view)
  }
</script>

<svelte:window onresize={resize} />

<!-- svelte-ignore a11y_no_static_element_interactions -->
<div
  class={['zoom', { open, moving, held: grip }]}
  aria-label="挿絵の拡大"
  style:--bg={reader.theme.bg}
  onwheel={wheel}
  onpointerdown={down}
  onpointermove={drag}
  onlostpointercapture={() => (grip = null)}
  ondblclick={() => reader.closeImage()}
>
  <img
    class={{ ready, gone: resized && reader.imageClosing }}
    src={from.src}
    alt=""
    draggable="false"
    bind:this={img}
    onload={loaded}
    onerror={() => (reader.image = null)}
    style:width="{base.w}px"
    style:height="{base.h}px"
    style:transform="translate(-50%, -50%) translate({view.x}px, {view.y}px) scale({view.s})"
  />
</div>

<style>
  .zoom {
    position: absolute;
    inset: 0;
    overflow: hidden;
    cursor: grab;
    touch-action: none;
  }
  .held {
    cursor: grabbing;
  }
  .zoom::before {
    content: '';
    position: absolute;
    inset: 0;
    background: var(--bg);
    opacity: 0;
    transition: opacity 0.28s var(--out);
  }
  .open::before {
    opacity: 1;
  }
  img {
    position: absolute;
    left: 50%;
    top: 50%;
    max-width: none;
    visibility: hidden;
  }
  .ready {
    visibility: visible;
  }
  .moving img {
    transition:
      transform 0.28s var(--out),
      opacity 0.28s var(--out);
  }
  .gone {
    opacity: 0;
  }
</style>
