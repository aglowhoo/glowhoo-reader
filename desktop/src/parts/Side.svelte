<script lang="ts">
  import { UNSORTED, type Shelf } from '../lib/api'
  import { drag } from '../lib/drag.svelte'
  import { drive } from '../lib/drive.svelte'
  import { shelf } from '../lib/shelf.svelte'
  import Chip from './Chip.svelte'
  import Cover from './Cover.svelte'
  import Icon from './Icon.svelte'

  function about(s: Shelf, books: number) {
    if (s.id === UNSORTED) return `${books}冊`
    if (books) return `${books}冊・${s.rows.length}段`
    return s.rows.length ? `まだ本がありません・${s.rows.length}段` : 'まだ本がありません'
  }
</script>

<nav class="side grain">
  <div class="brand">
    <svg viewBox="22 26 64 60" width="28" height="26" aria-hidden="true">
      <rect class="ground" x="22" y="24" width="64" height="64" rx="12" fill="#1B2438" />
      <g class="books">
      <rect x="28" y="42" width="11" height="36" rx="2.500" fill="#CFC5B1" />
      <rect x="42" y="30" width="11" height="48" rx="2.500" fill="#F0B54A" />
      <rect x="56" y="46" width="11" height="32" rx="2.500" fill="#EDE6D6" />
      <rect x="70" y="40" width="11" height="38" rx="2.500" fill="#A69F92" transform="rotate(14 75.500 78)" />
      <rect x="24" y="79" width="60" height="4" rx="2" fill="#8A5A36" />
      </g>
    </svg>
    Glowhoo Reader
    <button class={['icon', { lit: shelf.settings }]} title="設定" aria-label="設定" aria-expanded={!!shelf.settings} onclick={() => shelf.openSettings()}><Icon name="gear" /></button>
  </div>
  <div class="list thin" data-side>
    {#if shelf.recent.length}
      <h2>最近読んだ本</h2>
      {#each shelf.recent as book (book.id)}
        <button class="recent" onclick={() => drive.read(book)}>
          <Cover {book} height={43} maxWidth={30} badges={false} />
          <span><b class="cut">{book.title}</b><small>{Math.round(book.progress * 100)}%</small></span>
        </button>
      {/each}
    {/if}
    <h2>
      本棚
      <button class="icon" title="本棚を追加" aria-label="本棚を追加" onclick={shelf.addShelf}><Icon name="add" size={18} /></button>
    </h2>
    {#each shelf.shelves as s (s.id)}
      {const count = $derived(shelf.inShelf(s).length)}
      {const on = $derived(s.id === shelf.shelf?.id)}
      <div class={['shelf', { on, aimed: (drag.shelf ?? shelf.menu?.shelf) === s.id }]} data-shelf={s.id}>
        <button class="name" aria-current={on} onclick={() => shelf.select(s.id)}>
          <Chip kind={s.wood} {count} lit={on} />
          <span><b class="cut">{s.name}</b><small class="cut">{about(s, count)}</small></span>
        </button>
        {#if s.id !== UNSORTED}
          <button class="icon dots" title="本棚を編集" aria-label="「{s.name}」を編集" onclick={(e) => shelf.openMenu(e, shelf.shelfMenu(s))}><Icon name="dots" size={18} /></button>
        {/if}
      </div>
    {/each}
  </div>
  <div class="foot">
    <button onclick={() => drive.open()}><Icon name="cloud" />Google ドライブ</button>
    <button onclick={() => shelf.chooseFiles()}><Icon name="file" />パソコンから取り込む</button>
  </div>
</nav>

<style>
  .side {
    position: relative;
    flex: none;
    width: 248px;
    display: flex;
    flex-direction: column;
    background-color: var(--night);
  }
  .side::before {
    content: '';
    position: absolute;
    inset: 0;
    pointer-events: none;
    background: radial-gradient(circle 420px at 20% 0, rgb(240 181 74 / calc(0.24 * var(--glow))), rgb(240 181 74 / calc(0.08 * var(--glow))) 45%, transparent);
  }
  .side > * {
    position: relative;
  }
  .brand {
    display: flex;
    align-items: center;
    gap: 10px;
    height: 56px;
    padding: 0 6px 0 14px;
    font-size: 16px;
    font-weight: 600;
  }
  .ground {
    display: none;
  }
  :global(:root[data-theme='light']) .ground {
    display: inline;
  }
  :global(:root[data-theme='light']) .books {
    transform: scale(0.74);
    transform-origin: 54px 56px;
  }
  .brand .icon {
    margin-left: auto;
    color: var(--muted);
  }
  .brand .lit {
    color: var(--lamp-ink);
  }
  .list {
    flex: 1;
    min-height: 0;
    overflow-y: auto;
  }
  h2 {
    display: flex;
    align-items: center;
    justify-content: space-between;
    min-height: 40px;
    padding: 0 6px 0 16px;
    font-size: 12px;
    font-weight: 400;
    color: var(--muted);
  }
  .recent,
  .name {
    display: flex;
    align-items: center;
    gap: 12px;
    min-width: 0;
  }
  .recent {
    width: 100%;
    padding: 6px 16px;
  }
  .recent:hover:not(:disabled) {
    background-color: rgb(var(--tint) / 0.05);
  }
  .recent span,
  .name span {
    min-width: 0;
  }
  b {
    font-weight: 500;
  }
  .recent b {
    font-size: 13px;
  }
  small {
    font-size: 12px;
    color: var(--muted);
  }
  .shelf {
    display: flex;
    align-items: center;
    padding-right: 6px;
    border-left: 3px solid transparent;
  }
  .shelf:hover {
    background-color: rgb(var(--tint) / 0.05);
  }
  .shelf.on {
    border-color: var(--lamp-ink);
    background-image: linear-gradient(90deg, rgb(240 181 74 / 0.14), transparent 70%);
  }
  .aimed,
  .aimed:hover {
    background-color: rgb(240 181 74 / 0.16);
    box-shadow: inset 0 0 0 2px var(--lamp-ink);
  }
  .on b {
    color: var(--lamp-ink);
  }
  .name {
    flex: 1;
    min-height: 58px;
    padding: 6px 4px 6px 14px;
  }
  .name b {
    font-size: 15px;
  }
  .dots {
    width: 32px;
    color: var(--muted);
  }
  .foot {
    padding: 8px 12px 12px;
    border-top: 1px solid var(--hair);
  }
  .foot button {
    display: flex;
    align-items: center;
    gap: 12px;
    width: 100%;
    min-height: 44px;
    padding: 0 4px;
    border-radius: 6px;
  }
  .foot button:hover:not(:disabled) {
    background-color: rgb(var(--tint) / 0.05);
  }
  .foot :global(svg) {
    color: var(--muted);
  }
</style>
