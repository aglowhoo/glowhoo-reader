import { UNSORTED, type Book } from './api'
import { shelf } from './shelf.svelte'

type Target = { rowId: string; before: string | null; line: { x: number; y: number; h: number } }

/** 引き始めたとみなす動き */
const SLOP = 6
/** 長押しで選ぶモードに入るまでの時間 */
const LONG_PRESS_MS = 500
/** 端に近づいたらスクロールする幅と、1コマの速さ */
const EDGE = 56
const SPEED = 14

/** 引いている本。離すと、線の所に入る */
class Drag {
  book = $state.raw<Book | null>(null)
  x = $state(0)
  y = $state(0)
  /** つかんだ所（表紙の左上から）と、表紙の大きさ */
  grip = $state.raw({ x: 0, y: 0, w: 0, h: 0 })
  target = $state.raw<Target | null>(null)
  /** 指している左の本棚の id */
  shelf = $state<string | null>(null)
  /** 一緒に動かす本。選んでいる本をつかんだら、選んでいる本を全部。左の本棚へ落とすときだけ使う */
  ids = $state.raw<string[]>([])

  /** 表紙を押したとき。動かせば引く、動かさずに待てば選ぶモード、すぐ離せばふつうのクリック */
  press(e: PointerEvent, book: Book) {
    if (e.button !== 0) return
    const cover = e.currentTarget as HTMLElement
    const start = { x: e.clientX, y: e.clientY }
    let frame = 0
    let handled = false
    const hold = window.setTimeout(() => {
      if (shelf.picked.size) return
      handled = true
      shelf.pick([book.id])
    }, LONG_PRESS_MS)

    const move = (m: PointerEvent) => {
      this.x = m.clientX
      this.y = m.clientY
      if (this.book) return this.#aim()
      if (Math.hypot(m.clientX - start.x, m.clientY - start.y) < SLOP) return
      clearTimeout(hold)
      // 検索の結果は、いくつもの段の本が混ざっているので動かさない
      if (shelf.query) return
      const r = cover.getBoundingClientRect()
      this.grip = { x: start.x - r.left, y: start.y - r.top, w: r.width, h: r.height }
      this.book = book
      this.ids = shelf.picked.has(book.id) ? [...shelf.picked] : [book.id]
      handled = true
      shelf.selected = null
      const tick = () => {
        this.#scroll()
        frame = requestAnimationFrame(tick)
      }
      tick()
    }
    const end = (drop: boolean) => {
      clearTimeout(hold)
      cancelAnimationFrame(frame)
      stop.abort()
      // 離したときのクリックで、詳細が開かないように
      if (handled) {
        const swallow = (c: Event) => c.stopPropagation()
        window.addEventListener('click', swallow, { capture: true, once: true })
        setTimeout(() => window.removeEventListener('click', swallow, { capture: true }))
      }
      const { target, shelf: to } = this
      this.book = this.target = this.shelf = null
      if (drop && to) shelf.dropOn(to, this.ids, this.x + 14, this.y - 20)
      else if (drop && target) shelf.edit({ op: 'placeBook', id: book.id, rowId: target.rowId, before: target.before })
    }
    const stop = new AbortController()
    const { signal } = stop
    window.addEventListener('pointermove', move, { signal })
    window.addEventListener('pointerup', () => end(true), { signal })
    window.addEventListener('pointercancel', () => end(false), { signal })
    window.addEventListener('blur', () => end(false), { signal })
    window.addEventListener(
      'keydown',
      (k) => {
        if (k.key !== 'Escape' || !this.book) return
        k.stopPropagation()
        end(false)
      },
      { signal, capture: true },
    )
  }

  #rowAt() {
    return document.elementFromPoint(this.x, this.y)?.closest<HTMLElement>('[data-row]') ?? null
  }

  #sideAt() {
    return document.elementFromPoint(this.x, this.y)?.closest<HTMLElement>('[data-side]') ?? null
  }

  /** 今離したら入る場所を決める */
  #aim() {
    const over = document.elementFromPoint(this.x, this.y)?.closest<HTMLElement>('[data-shelf]')?.dataset.shelf ?? null
    // もう全部「未分類」にある本は、「未分類」に落としても変わらない
    this.shelf = over === UNSORTED && shelf.books.every((b) => !this.ids.includes(b.id) || b.rowId === UNSORTED) ? null : over
    const row = this.#rowAt()
    this.target = null
    if (!row?.dataset.row || !this.book) return
    const all = [...row.querySelectorAll<HTMLElement>('[data-book]')]
    const others = all.filter((c) => c.dataset.book !== this.book!.id).map((c) => ({ id: c.dataset.book!, r: c.getBoundingClientRect() }))
    const inGrid = row.dataset.grid !== undefined
    // 格子では、指している行より下の行に入ったら、そこで止める。行の下の端は題名の分だけ広く見る
    let line = others
    if (inGrid) {
      const bottoms = [...new Set(others.map((o) => Math.round(o.r.bottom)))].sort((a, b) => a - b)
      const bottom = bottoms.find((b) => this.y < b + GRID_TITLE) ?? bottoms.at(-1)
      line = others.filter((o) => Math.round(o.r.bottom) === bottom)
    }
    const next = line.find((o) => this.x < o.r.left + o.r.width / 2)
    const last = line.at(-1)
    const before = next ?? (last ? others[others.indexOf(last) + 1] : undefined)

    // 今ある所と同じなら、何もしない
    const from = all.findIndex((c) => c.dataset.book === this.book!.id)
    if (from >= 0 && (all[from + 1]?.dataset.book ?? null) === (before?.id ?? null)) return

    const box = (inGrid ? row : row.querySelector('[data-strip]')!).getBoundingClientRect()
    const { h } = this.grip
    let at = { x: box.left + 24, y: box.bottom - h, h }
    if (next) at = { x: next.r.left - 6, y: next.r.bottom - h, h }
    else if (last) at = { x: last.r.right + 3, y: last.r.bottom - h, h }
    this.target = { rowId: row.dataset.row, before: before?.id ?? null, line: at }
  }

  /** 画面や段の端に近づけたら、その向きへ送る */
  #scroll() {
    const push = (at: number, from: number, to: number) => (at < from + EDGE ? -SPEED : at > to - EDGE ? SPEED : 0)
    const side = this.#sideAt()
    const page = side ?? document.querySelector<HTMLElement>('[data-scroll]')
    const strip = this.#rowAt()?.querySelector<HTMLElement>('[data-strip]')
    let moved = false
    const scroll = (el: HTMLElement, left: number, top: number) => {
      const was = [el.scrollLeft, el.scrollTop]
      el.scrollBy({ left, top, behavior: 'instant' })
      moved ||= was[0] !== el.scrollLeft || was[1] !== el.scrollTop
    }
    if (page) {
      const r = page.getBoundingClientRect()
      scroll(page, 0, push(this.y, r.top + (side ? 0 : 40), r.bottom))
    }
    if (strip) {
      const r = strip.getBoundingClientRect()
      scroll(strip, push(this.x, r.left, r.right), 0)
    }
    if (moved) this.#aim()
  }
}

/** 格子で、表紙の下にある題名と行の間の高さ */
const GRID_TITLE = 60

export const drag = new Drag()
