<script lang="ts">
  import { reader, type Tab } from '../lib/reader.svelte'
  import { shelf } from '../lib/shelf.svelte'
  import Icon from './Icon.svelte'
  import MarkedText from './MarkedText.svelte'

  const TABS: { id: Tab; label: string }[] = [
    { id: 'toc', label: '目次' },
    { id: 'bookmarks', label: 'しおり' },
    { id: 'marks', label: 'ハイライト' },
  ]

  /** いま読んでいる章：見えているページより前にある、いちばん近い目次の項目 */
  const current = $derived(reader.toc?.findLastIndex((e) => e.page >= 0 && e.page <= reader.last) ?? -1)
  const pageOf = (id: string) => reader.bookmarkPages.get(id) ?? -1
  const bookmarks = $derived(reader.bookmarks.toSorted((a, b) => (pageOf(a.id) >>> 0) - (pageOf(b.id) >>> 0)))
  const marks = $derived(reader.marks.toSorted((a, b) => a.start.spine - b.start.spine || a.start.offset - b.start.offset))
  const counts = $derived({ toc: 0, bookmarks: bookmarks.length, marks: marks.length })
  const book = $derived(shelf.books.find((b) => b.id === reader.id))

  function go(page: number) {
    reader.hide()
    reader.jump(page)
  }

  /** 開いたとき、いま読んでいる章が上のほうに見えるようにし、キーでも選べるようにする */
  function showCurrent(list: HTMLElement) {
    const row = list.querySelector<HTMLElement>('[aria-current="true"]') ?? list.querySelector<HTMLElement>('.item')
    if (!row) return
    if (reader.tab === 'toc') list.scrollTop = row.offsetTop - row.offsetHeight * 2
    row.focus({ preventScroll: true })
  }

  function keydown(e: KeyboardEvent) {
    const d = { ArrowDown: 1, ArrowUp: -1 }[e.key]
    if (!d) return
    e.preventDefault()
    const rows = [...(e.currentTarget as HTMLElement).querySelectorAll<HTMLElement>('.item:not(:disabled)')]
    // ゴミ箱に焦点があるときは、その行から動く
    const at = rows.findIndex((r) => r === document.activeElement || (r.matches('.mark .item') && r.nextElementSibling === document.activeElement))
    rows[Math.max(0, Math.min(rows.length - 1, at + d))]?.focus()
  }
</script>

<div class="panel">
  <div class="head">
    <div class="tabs" role="tablist" style:--at={TABS.findIndex((t) => t.id === reader.tab)}>
      {#each TABS as t}
        <button role="tab" class={{ on: reader.tab === t.id }} aria-selected={reader.tab === t.id} onclick={() => (reader.tab = t.id)}>
          {t.label}{#if counts[t.id]}<small>{counts[t.id]}</small>{/if}
        </button>
      {/each}
    </div>
    {#if marks.length}
      <!-- ほかのタブでは隠すだけにして、タブの幅が変わらないようにする -->
      <button class={['icon export', { off: reader.tab !== 'marks' }]} disabled={reader.tab !== 'marks'} title="ハイライトを書き出す" aria-label="ハイライトを書き出す" onclick={(e) => book && shelf.openMenu(e, shelf.exportMenu(book.id))}><Icon name="share" /></button>
    {/if}
    <button class="icon" title="この本の詳細情報" aria-label="この本の詳細情報" onclick={() => book && (shelf.dialog = { kind: 'info', book })}><Icon name="info" /></button>
  </div>
  {#key reader.tab}
    <!-- svelte-ignore a11y_no_static_element_interactions -->
    <div class="list thin" onkeydown={keydown} {@attach showCurrent}>
      {#if reader.tab === 'toc'}
        {#each reader.toc ?? [] as e, i}
          <button class={['item toc', { on: i === current }]} aria-current={i === current} disabled={e.page < 0} style:padding-left="{14 + 14 * e.level}px" onclick={() => go(e.page)}>
            <span><b>{e.label}</b></span>{#if e.page >= 0}<i>{e.page + 1}</i>{/if}
          </button>
        {:else}
          <p>{reader.toc ? '目次がありません' : '読み込み中…'}</p>
        {/each}
      {:else if reader.tab === 'bookmarks'}
        {#each bookmarks as b (b.id)}
          {const page = $derived(pageOf(b.id))}
          <div class="mark">
            <button class="item" disabled={page < 0} onclick={() => go(page)}>
              <svg width="10" height="16" aria-hidden="true"><path d="M0 0h10v16l-5-4-5 4z" fill="var(--ribbon)" /></svg>
              <span>{b.snippet.trim() || '（本文のないページ）'}</span>{#if page >= 0}<i>{page + 1}</i>{/if}
            </button>
            <button class="icon" title="しおりを削除" aria-label="しおりを削除" onclick={() => reader.removeBookmarks([b.id])}><Icon name="trash" size={18} /></button>
          </div>
        {:else}
          <p>上のバーのしおりボタンで挟めます</p>
        {/each}
      {:else}
        {#each marks as m (m.id)}
          {const page = $derived(reader.markPages.get(m.id) ?? -1)}
          <div class="mark">
            <button class="item" disabled={page < 0} onclick={() => go(page)}>
              <div><span><MarkedText mark={m} /></span>{#if m.note}<small class="note">{m.note}</small>{/if}</div>{#if page >= 0}<i>{page + 1}</i>{/if}
            </button>
            <button class="icon" title="ハイライトを直す" aria-label="ハイライトを直す" onclick={() => reader.editMark(m)}><Icon name="edit" size={18} /></button>
          </div>
        {:else}
          <p>文字を選んで右クリックすると、ハイライトを付けられます</p>
        {/each}
      {/if}
    </div>
  {/key}
</div>

<style>
  .panel {
    display: flex;
    flex-direction: column;
    height: 50vh;
    max-height: 460px;
  }
  .head {
    display: flex;
    align-items: center;
    border-bottom: 1px solid var(--hair);
  }
  .tabs {
    position: relative;
    flex: 1;
    display: grid;
    grid-template-columns: repeat(3, 1fr);
  }
  .tabs::after {
    content: '';
    position: absolute;
    left: 0;
    bottom: 0;
    width: calc(100% / 3);
    height: 2px;
    background: var(--lamp-ink);
    translate: calc(var(--at) * 100%) 0;
    transition: translate 0.2s var(--out);
  }
  .tabs button {
    min-height: 44px;
    text-align: center;
    font-size: 15px;
    color: var(--muted);
  }
  .tabs .on {
    color: var(--lamp-ink);
    font-weight: 600;
  }
  small {
    margin-left: 5px;
    font-size: 12px;
    font-weight: 400;
    color: var(--muted);
  }
  .icon {
    color: var(--muted);
  }
  .export {
    transition: opacity 0.2s var(--out);
  }
  .off {
    opacity: 0;
  }
  .list {
    position: relative;
    flex: 1;
    min-height: 0;
    overflow-y: auto;
    padding: 6px 0;
  }
  .item {
    display: flex;
    width: 100%;
    line-height: 21px;
  }
  .item:hover:not(:disabled) {
    background-color: rgb(var(--tint) / 0.05);
  }
  .item:focus-visible {
    outline-offset: -2px;
  }
  .item:active:not(:disabled) {
    scale: 1;
  }
  .item span {
    flex: 1;
    min-width: 0;
  }
  .item i {
    flex: none;
    margin-left: 6px;
    font-size: 13px;
    font-style: normal;
    color: var(--muted);
  }
  .toc {
    position: relative;
    align-items: last baseline;
    padding: 9px 10px 9px 14px;
    font-size: 15px;
    color: var(--weak2);
  }
  .toc.on {
    color: var(--paper);
  }
  .toc.on::before {
    content: '';
    position: absolute;
    inset: 6px auto 6px 2px;
    width: 3px;
    background: var(--lamp-ink);
  }
  /* 章名の終わりからページ番号まで、点線でつなぐ */
  .toc span {
    overflow: hidden;
  }
  .toc b {
    font-weight: 400;
  }
  .toc:has(i) b::after {
    content: '';
    display: inline-block;
    width: 100%;
    height: 2px;
    margin: 0 -100% 1px 6px;
    background: radial-gradient(circle, var(--leader) 0.8px, transparent 1px) 0 0 / 4.2px 2px repeat-x;
  }
  .mark {
    display: flex;
    align-items: center;
  }
  .mark .item {
    align-items: center;
    padding: 9px 4px 9px 10px;
    font-size: 14px;
  }
  .mark span {
    display: -webkit-box;
    -webkit-box-orient: vertical;
    -webkit-line-clamp: 2;
    line-clamp: 2;
    overflow: hidden;
    margin: 0 4px 0 10px;
  }
  .mark div {
    flex: 1;
    min-width: 0;
  }
  .mark div span {
    margin: 0 4px 0 4px;
    line-height: 22px;
  }
  .note {
    display: -webkit-box;
    -webkit-box-orient: vertical;
    -webkit-line-clamp: 2;
    line-clamp: 2;
    overflow: hidden;
    margin: 4px 4px 0 14px;
    padding-left: 8px;
    border-left: 2px solid var(--line);
    line-height: 17px;
    white-space: pre-line;
  }
  .mark svg {
    flex: none;
  }
  p {
    padding: 8px 14px 12px;
    color: var(--muted);
  }
</style>
