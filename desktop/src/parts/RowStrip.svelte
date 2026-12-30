<script lang="ts">
  import type { Book, Row } from '../lib/api'
  import { shelf } from '../lib/shelf.svelte'
  import { unfold } from '../lib/motion'
  import { wood } from '../lib/wood.svelte'
  import BookButton from './BookButton.svelte'
  import Detail from './Detail.svelte'
  import Icon from './Icon.svelte'

  let { row, books, index }: { row: Row; books: Book[]; index: number } = $props()

  const HEIGHT = 150
  /** これより多い段に「すべて ›」を出す（スマホ版と同じ） */
  const MANY = 6
  const PAD = 20
  /** ▲がカードの角にかからない、端からの幅 */
  const EDGE = PAD + 28

  let strip: HTMLElement
  let detail = $state<HTMLElement>()
  let width = $state(0)
  let before = $state(false)
  let after = $state(false)
  let arrow = $state(0)
  const open = $derived(books.find((b) => b.id === shelf.selected))
  // カードは▲を真ん中に置き、両端からはみ出さない
  const left = $derived(Math.max(PAD, Math.min(arrow - 380, width - 760 - PAD)))

  function measure() {
    before = strip.scrollLeft > 2
    after = strip.scrollWidth - strip.clientWidth - strip.scrollLeft > 2
  }
  $effect(() => {
    void [width, books]
    measure()
  })
  // 段の左端に本が入ったとき、左端を見ていたなら、入った本を見せる
  $effect.pre(() => {
    void books[0]?.id
    if (strip && strip.scrollLeft < 2) requestAnimationFrame(() => strip?.scrollTo({ left: 0 }))
  })
  // ▲は押した本の下に置く。段を横に送ったら付いていき、本が画面の外へ出たら端で止める
  function point() {
    const r = open && strip.querySelector(`[data-book="${open.id}"]`)?.getBoundingClientRect()
    if (r) arrow = Math.max(EDGE, Math.min(r.left + r.width / 2 - strip.getBoundingClientRect().left, width - EDGE))
  }
  $effect(point)

  const page = (way: 1 | -1) => strip.scrollBy({ left: way * strip.clientWidth * 0.8, behavior: 'smooth' })
  // パソコン版は、スクロールしても詳細を閉じない（スマホ版は閉じる）
  function scrolled() {
    measure()
    point()
  }
  const show = () => detail?.scrollIntoView({ block: 'nearest', behavior: 'smooth' })
</script>

<section class={['row', { before, after }]} data-row={row.id} bind:clientWidth={width} style:--h="{HEIGHT}px">
  <div class="strip" data-strip bind:this={strip} onscroll={scrolled}>
    {#each books as book (book.id)}
      <BookButton {book} height={HEIGHT} />
    {:else}
      {#if row.id}<div class="empty"></div>{/if}
    {/each}
  </div>
  {#if before}<button class="page back" aria-label="前の本" onclick={() => page(-1)}><Icon name="left" /></button>{/if}
  {#if after}<button class="page" aria-label="次の本" onclick={() => page(1)}><Icon name="right" /></button>{/if}
  <div class="board"></div>
  <!-- svelte-ignore a11y_click_events_have_key_events, a11y_no_static_element_interactions -->
  <div class="plank" style:background-image={wood('plank', index % 4)} onclick={() => shelf.picked.size && books.length && shelf.pick(books.map((b) => b.id))}>
    <span class="tag cut">{row.name}</span>
    <span class="count">{books.length}冊</span>
    {#if !shelf.picked.size && row.id}
      {#if books.length >= MANY}
        <button class="more" onclick={() => { shelf.selected = null; shelf.openRow = row.id }}>すべて ›</button>
      {/if}
      <button class="dots" title="段の操作" aria-label="段「{row.name}」の操作" onclick={(e) => shelf.openMenu(e, shelf.rowMenu(row))}><Icon name="dots" size={18} /></button>
    {/if}
  </div>
</section>
{#if open}
  <div in:unfold out:unfold onintroend={show} bind:this={detail}><Detail book={open} {arrow} {left} /></div>
{/if}

<style>
  .row {
    position: relative;
  }
  .strip {
    display: flex;
    align-items: flex-end;
    gap: 10px;
    height: calc(var(--h) + 18px);
    padding: 0 24px;
    overflow-x: auto;
    overflow-y: hidden;
    scrollbar-width: none;
  }
  .after .strip {
    mask: linear-gradient(90deg, #000 calc(100% - 40px), transparent);
  }
  .before .strip {
    mask: linear-gradient(90deg, transparent, #000 40px);
  }
  .before.after .strip {
    mask: linear-gradient(90deg, transparent, #000 40px calc(100% - 40px), transparent);
  }
  .page {
    position: absolute;
    right: 10px;
    top: calc(var(--h) / 2 - 2px);
    width: 40px;
    height: 40px;
    display: grid;
    place-items: center;
    border-radius: 20px;
    background: rgb(20 27 43 / 0.86);
    color: var(--on-wood);
    z-index: 1;
  }
  .page.back {
    right: auto;
    left: 10px;
  }
  .empty {
    flex: none;
    width: calc(var(--h) * 0.7);
    height: var(--h);
    border: 1px dashed rgb(237 230 214 / 0.2);
    border-radius: 3px;
  }
  .board {
    height: 5px;
    background: linear-gradient(#6e4428, #9a6840);
    border-top: 1px solid rgb(0 0 0 / 0.25);
  }
  .plank {
    display: flex;
    align-items: center;
    gap: 10px;
    height: 28px;
    padding: 0 12px 0 20px;
    font-size: 12px;
    color: var(--on-wood);
    background: #7e4f2e;
    background-size: 100% 100%;
    border-top: 1px solid rgb(255 225 180 / 0.45);
    box-shadow:
      inset 0 -10px 12px -6px rgb(0 0 0 / 0.4),
      0 20px 20px -14px rgb(0 0 0 / 0.6);
  }
  .tag {
    padding: 1px 8px;
    border-radius: 4px;
    background: var(--tag);
    color: var(--paper);
    font-weight: 500;
  }
  .count {
    margin-left: auto;
    flex: none;
    font-size: 11px;
  }
  .more {
    flex: none;
    height: 28px;
    padding: 0 6px;
    font-size: 11px;
    font-weight: 500;
  }
  .dots {
    width: 40px;
    height: 28px;
    display: grid;
    place-items: center;
  }
</style>
