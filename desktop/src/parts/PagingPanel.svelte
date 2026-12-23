<script lang="ts">
  import type { Book } from '../lib/api'
  import { CLICKS, prefs, type Click, type Settings } from '../lib/prefs.svelte'
  import { shelf } from '../lib/shelf.svelte'
  import Choices from './Choices.svelte'

  let { book }: { book: Book } = $props()

  const DIRECTIONS: { value: Book['direction']; label: string }[] = [
    { value: 'horizontal', label: '左とじ（横書き）' },
    { value: 'vertical', label: '右とじ（縦書き）' },
  ]
  const TURNS: { value: Settings['pageTurn']; label: string }[] = [
    { value: 'slide', label: 'スライド' },
    { value: 'fade', label: 'フェード' },
  ]
  const clicks = $derived(book.vertical ? 'clickVertical' : 'clickHorizontal')
  const ORDER = Object.keys(CLICKS) as Click[]
  /** 押すたびに 次へ → 前へ → メニュー → なし と切り替える */
  const step = (i: number) =>
    prefs.update({ [clicks]: prefs.now[clicks].map((c, k) => (k === i ? ORDER[(ORDER.indexOf(c) + 1) % ORDER.length] : c)) })

  const setDirection = (direction: Book['direction']) => shelf.edit({ op: 'setDirection', id: book.id, direction })
</script>

<Choices label="綴じ方向" options={DIRECTIONS} selected={book.vertical ? 'vertical' : 'horizontal'} onselect={setDirection} />
<div class="auto">
  {book.direction === 'auto' ? '本の向きから自動で判定しています' : 'この本だけ手動で切り替えています'}
  {#if book.direction !== 'auto'}<button onclick={() => setDirection('auto')}>自動判定に戻す</button>{/if}
</div>
<div class="turn">
  ページ送り
  <Choices label="ページ送り" options={TURNS} selected={prefs.now.pageTurn} onselect={(pageTurn) => prefs.update({ pageTurn })} />
</div>
<div class="head">
  クリック（{book.vertical ? '縦書き' : '横書き'}の本・押して切り替え）
  <button onclick={() => prefs.resetClicks(clicks)}>元に戻す</button>
</div>
<!-- 窓を左・中央・右の3つに分けた図 -->
<div class="zones">
  {#each prefs.now[clicks] as c, i}
    <button class={c} aria-label="{['左', '中央', '右'][i]}：{CLICKS[c]}" onclick={() => step(i)}>{CLICKS[c]}</button>
  {/each}
</div>

<style>
  .auto {
    display: flex;
    align-items: center;
    justify-content: space-between;
    min-height: 40px;
    font-size: 12px;
    color: var(--muted);
  }
  .auto button,
  .head button {
    min-height: 36px;
    padding: 0 8px;
    border-radius: 8px;
    font-size: 13px;
    color: var(--lamp);
  }
  button:hover {
    background-color: rgb(237 230 214 / 0.05);
  }
  .head {
    display: flex;
    align-items: center;
    justify-content: space-between;
    min-height: 40px;
  }
  .zones {
    display: grid;
    grid-template-columns: 3fr 4fr 3fr;
    height: 50px;
    margin-bottom: 14px;
    border: 1px solid var(--line);
    border-radius: 6px;
    overflow: hidden;
  }
  .zones button {
    text-align: center;
    font-size: 15px;
    font-weight: 700;
  }
  .zones button:active {
    scale: 1;
  }
  .zones button:focus-visible {
    outline-offset: -3px;
  }
  .zones button + button {
    border-left: 1px solid var(--line);
  }
  .zones .menu {
    background-color: rgb(237 230 214 / 0.2);
  }
  .zones .none {
    color: var(--muted);
  }
  .turn {
    display: grid;
    grid-template-columns: 96px 1fr;
    align-items: center;
    padding-bottom: 10px;
  }
</style>
