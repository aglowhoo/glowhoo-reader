<script lang="ts">
  import type { Book, Row } from '../lib/api'
  import { unfold } from '../lib/motion'
  import { shelf } from '../lib/shelf.svelte'
  import BookButton from './BookButton.svelte'
  import Detail from './Detail.svelte'

  /** 段の本を、題名つきの格子に並べる（「すべて ›」と未分類） */
  let { row, books }: { row: Row; books: Book[] } = $props()

  const CELL = 105
  const HEIGHT = 150
  const GAP = 18
  const PAD = 24

  let width = $state(0)
  let detail = $state<HTMLElement>()
  const columns = $derived(Math.max(1, Math.floor((width - PAD * 2 + GAP) / (CELL + GAP))))
  const cell = $derived((width - PAD * 2 - GAP * (columns - 1)) / columns)
  const at = $derived(books.findIndex((b) => b.id === shelf.selected))
  /** 詳細を入れる所：押した本の行の、最後の本のあと */
  const after = $derived(at < 0 ? -1 : Math.min(books.length, (Math.floor(at / columns) + 1) * columns) - 1)
  const arrow = $derived((at % columns) * (cell + GAP) + CELL / 2)
  const left = $derived(Math.max(0, Math.min(arrow - 380, width - PAD * 2 - 760)))
  const show = () => detail?.scrollIntoView({ block: 'nearest', behavior: 'smooth' })
</script>

<div class="grid" data-row={row.id} data-grid bind:clientWidth={width} style:grid-template-columns="repeat({columns}, minmax(0, 1fr))" style:gap="0 {GAP}px" style:padding="20px {PAD}px 40px">
  {#each books as book, i (book.id)}
    <div class="cell" style:width="{CELL}px">
      <div class="stand" style:height="{HEIGHT}px"><BookButton {book} height={HEIGHT} maxWidth={CELL} /></div>
      <p>{book.title}</p>
    </div>
    {#if i === after}
      <div class="wide" in:unfold out:unfold onintroend={show} bind:this={detail}><Detail book={books[at]} {arrow} {left} outlined /></div>
    {/if}
  {/each}
</div>

<style>
  .grid {
    display: grid;
    align-content: start;
    min-height: 100%;
  }
  .stand {
    display: flex;
    align-items: flex-end;
  }
  p {
    margin: 8px 0 18px;
    height: 34px;
    font-size: 12px;
    line-height: 17px;
    display: -webkit-box;
    -webkit-line-clamp: 2;
    line-clamp: 2;
    -webkit-box-orient: vertical;
    overflow: hidden;
  }
  .wide {
    grid-column: 1 / -1;
    margin-top: -18px;
  }
</style>
