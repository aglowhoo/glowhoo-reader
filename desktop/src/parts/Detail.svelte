<script lang="ts">
  import type { Book } from '../lib/api'
  import { drive } from '../lib/drive.svelte'
  import { shelf } from '../lib/shelf.svelte'
  import Icon from './Icon.svelte'

  /** arrow は▲の左からの位置（px）。left はカードの左端 */
  let { book, arrow, left, outlined = false }: { book: Book; arrow: number; left: number; outlined?: boolean } = $props()

  const percent = $derived(Math.round(book.progress * 100))
  const grey = $derived(book.isDrive && !book.downloaded)
  const loading = $derived(drive.downloads[book.id])
</script>

<div class="room">
  <span class={['arrow', { outlined }]} style:left="{arrow}px"></span>
  <section class={['card grain', { outlined }]} style:margin-left="{left}px" aria-label={book.title}>
    <h2 class="cut">{book.title}</h2>
    <p class="by cut">
      {book.author}{#if book.author && book.publisher}<i></i>{/if}{book.publisher}
    </p>
    <div class="progress">
      {#if book.unread}{grey ? 'ドライブの本（まだダウンロードしていません）' : '未読'}{:else}<div><i style:width="{percent}%"></i></div>{percent}%{/if}
    </div>
    <div class="acts">
      <button class="go" onclick={() => drive.read(book)}>
        {#if !grey}{book.unread ? '読みはじめる' : '続きから'}{:else if loading === undefined}ダウンロード{:else}ダウンロード中 {Math.round(loading * 100)}%{/if}
      </button>
      {#if !book.unread && !grey}<button class="ghost" onclick={() => drive.read(book, true)}>はじめから</button>{/if}
      <span class="gap"></span>
      <button class="icon" title="この本の詳細情報" aria-label="この本の詳細情報" onclick={() => (shelf.dialog = { kind: 'info', book })}><Icon name="info" /></button>
      {#if !grey}<button class="icon" title="共有" aria-label="共有" disabled><Icon name="share" /></button>{/if}
      <button class="icon" title="本の操作" aria-label="本の操作" onclick={(e) => shelf.openMenu(e, shelf.bookMenu(book))}><Icon name="more" /></button>
    </div>
  </section>
</div>

<style>
  .room {
    position: relative;
    padding: 12px 20px 10px 0;
  }
  .arrow {
    position: absolute;
    top: 1px;
    width: 22px;
    height: 12px;
    translate: -50% 0;
    background: var(--detail);
    clip-path: polygon(50% 0, 100% 100%, 0 100%);
    z-index: 1;
  }
  .arrow.outlined {
    background: var(--line);
  }
  .arrow.outlined::after {
    content: '';
    position: absolute;
    inset: 1.5px 0 -1px;
    background: var(--detail);
    clip-path: polygon(50% 0, 100% 100%, 0 100%);
  }
  .card {
    max-width: 760px;
    padding: 16px 20px;
    border-radius: 16px;
    background-color: var(--detail);
    color: var(--paper);
    box-shadow: 0 8px 14px rgb(0 0 0 / 0.35);
  }
  .card.outlined {
    box-shadow: 0 0 0 1px var(--line);
  }
  h2 {
    font-size: 16px;
    font-weight: 600;
    line-height: 1.4;
    user-select: text;
  }
  .by {
    font-size: 13px;
    color: var(--muted);
    min-height: 20px;
  }
  .by i {
    display: inline-block;
    width: 1px;
    height: 11px;
    background: var(--line);
    margin: 0 9px;
    vertical-align: -1px;
  }
  .progress {
    display: flex;
    align-items: center;
    gap: 10px;
    margin: 10px 0 14px;
    font-size: 12px;
    color: var(--muted);
  }
  .progress div {
    flex: 1;
    height: 3px;
    border-radius: 2px;
    background: var(--hair);
    overflow: hidden;
  }
  .progress div i {
    display: block;
    height: 100%;
    background: var(--lamp-ink);
  }
  .acts {
    display: flex;
    align-items: center;
    gap: 10px;
  }
  .gap {
    flex: 1;
  }
  .icon {
    color: var(--muted);
  }
</style>
