<script lang="ts">
  import { fade } from 'svelte/transition'
  import { rise } from '../lib/motion'
  import { reader, type Panel } from '../lib/reader.svelte'
  import Icon, { type IconName } from './Icon.svelte'
  import OtherPanel from './OtherPanel.svelte'
  import PagingPanel from './PagingPanel.svelte'
  import TextPanel from './TextPanel.svelte'
  import ThemePanel from './ThemePanel.svelte'
  import TocPanel from './TocPanel.svelte'

  const PANELS: { id: Panel; label: string; icon?: IconName }[] = [
    { id: 'toc', label: '目次・しおり・ハイライト', icon: 'toc' },
    { id: 'text', label: '文字' },
    { id: 'theme', label: 'テーマ', icon: 'theme' },
    { id: 'paging', label: 'ページ送り', icon: 'turn' },
    { id: 'other', label: 'その他の設定', icon: 'tune' },
  ]

  /** スライダーを動かしているあいだの、動かした先のページ */
  let preview = $state<number | null>(null)

  const max = $derived(reader.total - 1)
  const at = $derived(preview ?? reader.page)
  const label = $derived(preview === null && reader.last > reader.page ? `${reader.page + 1}-${reader.last + 1}` : `${at + 1}`)
  const marked = $derived(reader.here.length > 0)

  // 離したところで移る。キーでは動かさない（めくるキーと同じなので）
  function release() {
    if (preview !== null) reader.jump(preview)
    preview = null
  }
</script>

<div class="bottom" in:fade={{ duration: 140 }} out:fade={{ duration: 90 }}>
  {#if reader.panel && reader.book}
    <!-- パネルどうしの切り替えは動かさず、中身だけ入れ替える -->
    <section class="grain" aria-label={PANELS.find((p) => p.id === reader.panel)?.label} in:rise out:rise>
      {#if reader.panel === 'toc'}<TocPanel />
      {:else if reader.panel === 'text'}<TextPanel book={reader.book} />
      {:else if reader.panel === 'theme'}<ThemePanel book={reader.book} />
      {:else if reader.panel === 'paging'}<PagingPanel book={reader.book} />
      {:else}<OtherPanel />{/if}
    </section>
  {/if}
  <footer class="grain">
    <div class="tabs">
      {#each PANELS as p}
        {const on = $derived(reader.panel === p.id)}
        <button class={{ on, a: !p.icon }} title={p.label} aria-label={p.label} aria-expanded={on} onclick={() => (reader.panel = on ? null : p.id)}>
          {#if p.icon}<Icon name={p.icon} />{:else}A{/if}
        </button>
      {/each}
    </div>
    <div class="page">
      <span>{label}/{reader.total}</span>
      <button class={{ marked }} title={marked ? 'しおりを外す' : 'しおりを挟む'} aria-label={marked ? 'しおりを外す' : 'しおりを挟む'} onclick={() => reader.toggleBookmark()}>
        <Icon name={marked ? 'marked' : 'bookmark'} size={20} />
      </button>
    </div>
    <!-- 縦書き（右とじ）は、右から左へ進む -->
    <div class="slide" dir={reader.vertical ? 'rtl' : 'ltr'}>
      <button title="ジャンプ前に戻る" aria-label="ジャンプ前に戻る" disabled={!reader.before.length} onclick={() => reader.goBack()}><Icon name="undo" size={20} /></button>
      <input
        type="range"
        min="0"
        {max}
        value={at}
        disabled={max < 1 || reader.loading}
        aria-label="ページ"
        aria-valuetext="{label}/{reader.total}"
        style:--at="{max > 0 ? (at / max) * 100 : 0}%"
        style:--to={reader.vertical ? 'left' : 'right'}
        oninput={(e) => (preview = e.currentTarget.valueAsNumber)}
        onchange={release}
        onkeydown={(e) => e.key !== 'Tab' && e.preventDefault()}
      />
      <button title="ジャンプ後に進む" aria-label="ジャンプ後に進む" disabled={!reader.after.length} onclick={() => reader.goForward()}><Icon name="redo" size={20} /></button>
    </div>
  </footer>
</div>

<style>
  .bottom {
    position: absolute;
    inset: auto 0 0;
    color: var(--paper);
  }
  section {
    /* 中身の下の余白が外へはみ出して、すき間ができないように */
    display: flow-root;
    width: min(792px, 100%);
    margin: 0 auto;
    padding: 6px 16px 0;
    border-radius: 14px 14px 0 0;
    border-top: 1px solid rgb(237 230 214 / 0.1);
    background-color: var(--night);
    box-shadow: 0 -4px 14px rgb(0 0 0 / 0.16);
  }
  footer {
    position: relative;
    padding: 4px 16px 8px;
    background-color: var(--night);
  }
  /* 広い窓で間が空きすぎないように、真ん中に寄せる */
  footer > div {
    display: flex;
    align-items: center;
    max-width: 760px;
    margin: 0 auto;
  }
  button {
    display: grid;
    place-items: center;
    border-radius: 10px;
  }
  button:hover:not(:disabled) {
    background-color: rgb(237 230 214 / 0.07);
  }
  .tabs {
    justify-content: space-evenly;
  }
  .tabs button {
    width: 64px;
    height: 42px;
  }
  .on {
    color: var(--lamp);
  }
  .a {
    font-size: 23px;
    font-weight: 700;
  }
  .page {
    justify-content: center;
    gap: 12px;
    padding-left: 52px;
    font-size: 15px;
  }
  .page button {
    width: 40px;
    height: 34px;
  }
  .page .marked {
    color: var(--ribbon);
  }
  .slide button {
    flex: none;
    width: 40px;
    height: 36px;
  }
  .slide button:disabled {
    color: var(--line);
    opacity: 0.7;
  }
  input {
    flex: 1;
    min-width: 0;
    height: 32px;
    margin: 0 8px;
    appearance: none;
    background: linear-gradient(to var(--to), var(--lamp) var(--at), var(--line) var(--at)) center / 100% 4px no-repeat;
    cursor: pointer;
  }
  input::-webkit-slider-thumb {
    appearance: none;
    width: 18px;
    height: 18px;
    border-radius: 50%;
    background: var(--lamp);
    box-shadow: 0 1px 4px rgb(0 0 0 / 0.4);
  }
</style>
