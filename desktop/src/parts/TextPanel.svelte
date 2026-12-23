<script lang="ts">
  import type { Book, BookLook } from '../lib/api'
  import { familyOf, prefs, type LookKey } from '../lib/prefs.svelte'
  import { reader } from '../lib/reader.svelte'
  import { shelf } from '../lib/shelf.svelte'
  import Choices from './Choices.svelte'
  import OwnLook from './OwnLook.svelte'

  let { book }: { book: Book } = $props()

  const SIZES = ['小', '標準', '大'].map((label, value) => ({ label, value }))
  const look = $derived(reader.look)
  const font = $derived(prefs.fontOf(look.fontId))
  const change = (key: LookKey, to: BookLook) => prefs.change(book, key, to)
  const scale = (to: number) => change('fontScale', { fontScale: Math.max(50, Math.min(300, to)) })
</script>

<div class="rows">
  <span>行間</span>
  <Choices label="行間" options={SIZES} selected={look.lineSpacing} onselect={(lineSpacing) => change('lineSpacing', { lineSpacing })}>
    {#snippet children(i)}
      <!-- 縦書きの本では縦の線、横書きの本では横の線の間隔で示す -->
      <svg width="26" height="26" style:rotate={book.vertical ? null : '90deg'} aria-hidden="true">
        {#each [-1, 0, 1] as k}<path d="M{13 + k * (4 + 3 * i)} 3v20" stroke="currentColor" stroke-width="2" />{/each}
      </svg>
    {/snippet}
  </Choices>

  <span>フォント</span>
  <button class="font" onclick={() => (shelf.dialog = { kind: 'font', title: 'フォント', book: book.id })}>
    <span><b class="cut" style:font-family={familyOf(font)}>夜更けに、本をひらく。</b><small class="cut">{font.label}</small></span>›
  </button>

  <span>文字サイズ</span>
  <div class="sizes">
    <button title="文字を小さく" aria-label="文字を小さく" style:font-size="13px" onclick={() => scale(look.fontScale - 10)}>あ</button>
    <button title="標準に戻す" aria-label="文字の大きさ {look.fontScale}%。押すと標準に戻す" onclick={() => scale(100)}>{look.fontScale}%</button>
    <button title="文字を大きく" aria-label="文字を大きく" style:font-size="24px" onclick={() => scale(look.fontScale + 10)}>あ</button>
  </div>

  <span>上下余白</span>
  <Choices label="上下余白" options={SIZES} selected={look.marginV} onselect={(marginV) => change('margin', { marginV })}>
    {#snippet children(i)}{@render margin(5, 3 + 2 * i)}{/snippet}
  </Choices>

  <span>左右余白</span>
  <Choices label="左右余白" options={SIZES} selected={look.marginH} onselect={(marginH) => change('margin', { marginH })}>
    {#snippet children(i)}{@render margin(3 + 2 * i, 5)}{/snippet}
  </Choices>
</div>
<OwnLook {book} keys={['fontScale', 'lineSpacing', 'margin', 'font']} />

<!-- ページの枠の中で、本文の入る部分がどれだけ空くかで示す -->
{#snippet margin(x: number, y: number)}
  <svg width="24" height="24" aria-hidden="true">
    <rect x="2" y="2" width="20" height="20" fill="none" stroke="currentColor" stroke-width="1.200" />
    <rect {x} {y} width={24 - x * 2} height={24 - y * 2} fill="currentColor" opacity="0.450" />
  </svg>
{/snippet}

<style>
  .rows {
    display: grid;
    grid-template-columns: 76px 1fr;
    align-items: center;
    row-gap: 4px;
    padding-bottom: 8px;
  }
  .rows > span {
    font-size: 13px;
    color: var(--muted);
  }
  svg {
    display: block;
  }
  button {
    min-height: 44px;
    border-radius: 8px;
  }
  button:hover {
    background-color: rgb(237 230 214 / 0.05);
  }
  .font {
    display: flex;
    align-items: center;
    min-width: 0;
    min-height: 48px;
    padding: 0 14px;
    font-size: 20px;
    color: var(--muted);
  }
  .font span {
    flex: 1;
    min-width: 0;
  }
  b {
    font-size: 16px;
    font-weight: 400;
    line-height: 22px;
    color: var(--paper);
  }
  small {
    font-size: 11px;
    line-height: 14px;
  }
  .sizes {
    display: grid;
    grid-template-columns: repeat(3, 1fr);
  }
  .sizes button {
    text-align: center;
    font-size: 15px;
    line-height: 1;
  }
</style>
