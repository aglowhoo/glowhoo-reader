<script lang="ts">
  import { drive } from '../lib/drive.svelte'
  import { shelf } from '../lib/shelf.svelte'
  import Icon from './Icon.svelte'
  import Work from './Work.svelte'

  const count = $derived(shelf.openRow !== null ? shelf.shown.length : shelf.inShelf(shelf.shelf).length)
  const all = $derived(shelf.shown.length > 0 && shelf.shown.every((b) => shelf.picked.has(b.id)))
  const focus = (input: HTMLInputElement) => input.focus()
</script>

<header class={['grain', { picking: shelf.picked.size }]}>
  {#if shelf.picked.size}
    <button class="icon" title="選ぶのをやめる" aria-label="選ぶのをやめる" onclick={() => (shelf.picked = new Set())}><Icon name="close" /></button>
    <h1>{shelf.picked.size}冊を選択</h1>
    <button class="all" onclick={() => shelf.pick(shelf.shown.map((b) => b.id))}>{all ? 'すべて外す' : 'すべて選ぶ'}</button>
  {:else if shelf.query !== null}
    <button class="icon" title="検索を閉じる" aria-label="検索を閉じる" onclick={() => shelf.reset()}><Icon name="back" /></button>
    <input placeholder="タイトル・著者で検索" aria-label="タイトル・著者で検索" bind:value={shelf.query} oninput={() => (shelf.selected = shelf.openRow = null)} {@attach focus} />
  {:else}
    {#if shelf.openRow !== null}
      <button class="icon" title="本棚に戻る" aria-label="本棚に戻る" onclick={() => shelf.reset()}><Icon name="back" /></button>
    {/if}
    <h1 class={['cut', { first: shelf.openRow === null }]}>{shelf.openRow !== null ? shelf.grid?.row.name : shelf.shelf?.name}<small>{count}冊</small></h1>
    {#if shelf.openRow === null}
      <Work />
      <button class={['icon', { syncing: drive.syncing }]} title={drive.syncing ? 'ほかの端末と同期しています' : '同期'} aria-label="同期" onclick={() => drive.syncNow()}><Icon name="sync" /></button>
      <button class="icon" title="検索" aria-label="検索" onclick={() => { shelf.reset(); shelf.query = '' }}><Icon name="search" /></button>
      <button class="icon" title="その他" aria-label="その他" onclick={(e) => shelf.openMenu(e, shelf.topMenu())}><Icon name="more" /></button>
    {/if}
  {/if}
</header>

<style>
  header {
    position: absolute;
    inset: 0 0 auto;
    z-index: 2;
    height: 56px;
    display: flex;
    align-items: center;
    gap: 2px;
    padding: 0 10px 0 8px;
    background-color: var(--bar);
    backdrop-filter: blur(16px);
    border-bottom: 1px solid rgb(var(--tint) / 0.08);
  }
  /* ライトで本を選んでいるときは不透明にする（暗い表紙が透けると「すべて選ぶ」が読めないため） */
  :global(:root[data-theme='light']) header.picking {
    background-color: var(--night);
  }
  header::before {
    content: '';
    position: absolute;
    inset: 0;
    pointer-events: none;
    background: radial-gradient(circle 1500px at 15% 0, rgb(240 181 74 / calc(0.18 * var(--glow))), rgb(240 181 74 / calc(0.06 * var(--glow))) 40%, transparent);
  }
  header > * {
    position: relative;
  }
  .syncing {
    color: var(--lamp-ink);
  }
  .syncing > :global(svg) {
    animation: turn 1.4s linear infinite;
  }
  @keyframes turn {
    to {
      rotate: 360deg;
    }
  }
  h1 {
    flex: 1;
    font-size: 19px;
    font-weight: 700;
    padding-left: 4px;
  }
  h1.first {
    padding-left: 12px;
  }
  small {
    margin-left: 12px;
    font-size: 12px;
    font-weight: 400;
    color: var(--muted);
  }
  .all {
    min-height: 44px;
    padding: 0 12px;
    color: var(--lamp-ink);
    font-weight: 500;
  }
  input {
    flex: 1;
    height: 44px;
    border: 0;
    outline: 0;
    background: none;
    color: var(--paper);
    font: inherit;
    font-size: 16px;
    user-select: text;
  }
  input::placeholder {
    color: var(--muted);
  }
</style>
