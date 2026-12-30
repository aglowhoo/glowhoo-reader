<script lang="ts">
  import { sizeText, UNSORTED, type Book, type Row, type Shelf } from '../lib/api'
  import { prefs, type FontChoice } from '../lib/prefs.svelte'
  import { shelf, type Dialog } from '../lib/shelf.svelte'
  import Chip from './Chip.svelte'
  import FontRow from './FontRow.svelte'
  import Icon from './Icon.svelte'
  import MarkForm from './MarkForm.svelte'

  let { dialog }: { dialog: Dialog } = $props()

  // 開いているあいだに中身は変わらない（別のものを出すときは、App が作り直す）
  // svelte-ignore state_referenced_locally
  const d = dialog
  const unsorted = shelf.shelves.at(-1)!
  const current = d.kind === 'move' ? new Set(shelf.books.filter((b) => d.ids.includes(b.id)).map((b) => b.rowId)) : new Set<string>()

  let name = $state(d.kind === 'name' ? d.initial : d.kind === 'page' ? String(d.page) : '')
  /** 打ったページ番号（全角の数字も受ける）。数字でなければ 0 */
  const number = $derived(/^\d+$/.test(name.normalize('NFKC').trim()) ? Number(name.normalize('NFKC')) : 0)
  /** 移す先の本棚。null なら、まだ本棚を選んでいない */
  let target = $state<Shelf | null>(null)
  let row = $state(d.kind === 'import' ? UNSORTED : '')
  let adding = $state(false)

  const title = $derived.by(() => {
    if (d.kind === 'info') return 'この本の詳細情報'
    if (d.kind === 'import') return `置き場所を選ぶ（${d.paths.length}冊）`
    if (d.kind !== 'move') return d.title
    if (target) return target.name
    const only = d.ids.length === 1 && shelf.books.find((b) => b.id === d.ids[0])
    return only ? `「${only.title}」の置き場所を選ぶ` : `${d.ids.length}冊の置き場所を選ぶ`
  })

  function close() {
    if (shelf.dialog !== dialog) return
    shelf.dialog = null
    // 選ばずに閉じたら「このまま」
    if (d.kind === 'position') d.answer(false)
  }
  const open = (el: HTMLDialogElement) => el.showModal()
  const select = (el: HTMLInputElement) => el.select()

  function submit(e: SubmitEvent) {
    e.preventDefault()
    if (!name.trim() || d.kind !== 'name') return
    close()
    d.ok(name.trim())
  }

  function openShelf(s: Shelf) {
    if (s.id === UNSORTED) return place(UNSORTED)
    target = s
    // 今ある段を最初から選んでおく。段が1つだけなら、その段
    row = s.rows.find((r) => current.has(r.id))?.id ?? (s.rows.length === 1 ? s.rows[0].id : '')
  }

  async function place(rowId: string) {
    close()
    if (d.kind === 'import') return shelf.import(d.paths, rowId)
    if (d.kind !== 'move') return
    shelf.picked = new Set()
    await shelf.edit({ op: 'moveBooks', ids: d.ids, rowId })
  }

  function jump(e: SubmitEvent) {
    e.preventDefault()
    if (!number || d.kind !== 'page') return
    close()
    d.ok(Math.min(number, d.total))
  }

  /** 段を作って、そのままそこへ移す */
  async function addAndPlace(e: SubmitEvent) {
    e.preventDefault()
    if (!name.trim() || !target) return
    const id = await shelf.edit({ op: 'addRow', shelfId: target.id, name: name.trim() })
    if (id) place(id)
  }

  /** フォントを選ぶ本。選ぶたびに、後ろの本文にも映る */
  const fontBook = $derived(d.kind === 'font' ? shelf.books.find((b) => b.id === d.book) : undefined)
  const fontId = $derived(fontBook && prefs.forBook(fontBook.look).fontId)
  const setFont = (font?: FontChoice) => font && fontBook && prefs.change(fontBook, 'font', { fontId: font.id })
  async function deleteFont(font: FontChoice) {
    const using = fontId === font.id
    await prefs.deleteFont(font)
    if (using) setFont(prefs.fonts[0])
  }

  const facts = (b: Book) =>
    [
      ['タイトル', b.title],
      ['著者', b.author],
      ['出版社', b.publisher],
      ['言語', b.language],
      ['書字方向', b.vertical ? '縦書き（右とじ）' : '横書き（左とじ）'],
      ['ファイル名', b.fileName],
      ['サイズ', sizeText(b.fileSize)],
      ['置き場所', shelf.placeLabel(b.rowId)],
    ].filter(([, v]) => v)
</script>

<dialog
  class="grain"
  {@attach open}
  onclose={close}
  oncancel={(e) => {
    // Esc：段の一覧からは、本棚の一覧へ戻る
    if (!target) return
    e.preventDefault()
    target = null
    adding = false
  }}
  onpointerdown={(e) => e.target === e.currentTarget && close()}
>
  <div class="body">
    <h2>
      {#if target}<button class="icon" title="本棚の一覧へ戻る" aria-label="本棚の一覧へ戻る" onclick={() => { target = null; adding = false }}><Icon name="back" /></button>{/if}
      <span class="cut">{title}</span>
    </h2>
    {#if d.kind === 'name'}
      <form onsubmit={submit}>
        <!-- svelte-ignore a11y_autofocus -->
        <input bind:value={name} placeholder="名前" aria-label="名前" autofocus {@attach select} />
        <footer>
          <button type="button" class="quiet" onclick={close}>キャンセル</button>
          <button class="strong" disabled={!name.trim()}>OK</button>
        </footer>
      </form>
    {:else if d.kind === 'page'}
      <form onsubmit={jump}>
        <div class="number">
          <!-- svelte-ignore a11y_autofocus -->
          <input bind:value={name} inputmode="numeric" aria-label="ページ" autofocus {@attach select} />
          <span>/ {d.total}</span>
        </div>
        <footer>
          <button type="button" class="quiet" onclick={close}>キャンセル</button>
          <button class="strong" disabled={!number}>移動</button>
        </footer>
      </form>
    {:else if d.kind === 'confirm'}
      <p>{d.text}</p>
      <footer>
        <!-- svelte-ignore a11y_autofocus -->
        <button class="quiet" onclick={close} autofocus>キャンセル</button>
        <button class="danger" onclick={() => { close(); d.ok() }}>{d.label}</button>
      </footer>
    {:else if d.kind === 'position'}
      <p>ほかの端末で {d.page + 1} ページを開いていました。<br />そこへ移動しますか？</p>
      <footer>
        <button class="quiet" onclick={close}>このまま</button>
        <!-- svelte-ignore a11y_autofocus -->
        <button class="strong" autofocus onclick={() => { shelf.dialog = null; d.answer(true) }}>移動する</button>
      </footer>
    {:else if d.kind === 'choice'}
      <div class="options">
        {#each d.options as o, i}
          <!-- svelte-ignore a11y_autofocus -->
          <button class={['line', { on: i === d.selected }]} aria-pressed={i === d.selected} autofocus={i === d.selected} onclick={() => { close(); d.ok(i) }}>
            <span class="dot"></span>{o}
          </button>
        {/each}
      </div>
      <footer><button class="quiet" onclick={close}>閉じる</button></footer>
    {:else if d.kind === 'font'}
      <div class="choices thin">
        {#each prefs.fonts as font (font.id)}
          <FontRow {font} on={font.id === fontId} onclick={() => setFont(font)} ondelete={font.file ? () => deleteFont(font) : undefined} />
        {/each}
      </div>
      <footer>
        <button class="quiet" onclick={async () => setFont(await prefs.addFont())}>TTF/OTFを追加</button>
        <button class="strong" onclick={close}>閉じる</button>
      </footer>
    {:else if d.kind === 'mark'}
      <MarkForm mark={d.mark} {close} />
    {:else if d.kind === 'info'}
      <dl>
        {#each facts(d.book) as [label, value]}<dt>{label}</dt><dd>{value}</dd>{/each}
      </dl>
      <footer><button class="strong" onclick={close}>閉じる</button></footer>
    {:else if d.kind === 'import'}
      <div class="choices thin">
        {#each [shelf.shelf!, unsorted] as s}
          <h3>{s.name}</h3>
          {@render rows(s.rows)}
        {/each}
      </div>
      <button class="go wide" onclick={() => place(row)}>取り込む</button>
    {:else if !target}
      <div class="choices thin">
        {#each shelf.shelves as s (s.id)}
          {const count = $derived(shelf.inShelf(s).length)}
          {const here = $derived(s.rows.some((r) => current.has(r.id)))}
          <button class="place" onclick={() => openShelf(s)}>
            <Chip kind={s.wood} {count} lit={here} />
            <span>
              <b class="cut">{s.name}</b>
              <small class={{ here }}>{s.id === UNSORTED ? `${count}冊` : s.rows.length ? `${s.rows.length}段・${count}冊` : 'まだ段がありません'}{here ? '・今の置き場所' : ''}</small>
            </span>
            {#if s.id !== UNSORTED}<Icon name="right" size={18} />{/if}
          </button>
        {/each}
      </div>
    {:else}
      <div class="choices thin">
        {#if !target.rows.length}<p>まだ段がありません。「段を追加」で作ると、そのまま移します</p>{/if}
        {@render rows(target.rows)}
        {#if adding}
          <form class="new" onsubmit={addAndPlace}>
            <!-- svelte-ignore a11y_autofocus -->
            <input bind:value={name} placeholder="名前" aria-label="段の名前" autofocus />
            <button class="strong" disabled={!name.trim()}>OK</button>
          </form>
        {:else}
          <button class="line" onclick={() => { name = ''; adding = true }}><Icon name="add" size={18} />段を追加</button>
        {/if}
      </div>
      <button class="go wide" disabled={!row} onclick={() => place(row)}>{row ? 'ここに置く' : target.rows.length ? '段を選んでください' : '段を追加してください'}</button>
    {/if}
  </div>
</dialog>

{#snippet rows(list: Row[])}
  {#each list as r (r.id)}
    <label class={['line', { on: row === r.id }]}>
      <input type="radio" name="row" value={r.id} bind:group={row} />
      <span class="cut">{r.name}</span>
      {#if current.has(r.id)}<small>今の段</small>{/if}
    </label>
  {/each}
{/snippet}

<style>
  dialog {
    margin: auto;
    width: 420px;
    padding: 0;
    border: 0;
    border-radius: 20px;
    background-color: var(--night);
    color: var(--paper);
    box-shadow:
      0 0 0 1px rgb(var(--tint) / 0.08),
      0 16px 48px rgb(0 0 0 / 0.5);
    animation: open 0.2s var(--out);
  }
  dialog::backdrop {
    background: rgb(0 0 0 / 0.45);
  }
  @keyframes open {
    from {
      opacity: 0;
      translate: 0 12px;
    }
  }
  @media (prefers-reduced-motion: reduce) {
    dialog {
      animation: none;
    }
  }
  .body {
    padding: 20px 24px 16px;
  }
  h2 {
    display: flex;
    align-items: center;
    min-height: 28px;
    margin-bottom: 12px;
    font-size: 16px;
    font-weight: 600;
  }
  h2 .icon {
    margin: -8px 0 -8px -14px;
    color: var(--muted);
  }
  h3 {
    padding: 12px 0 2px;
    font-size: 13px;
    font-weight: 600;
    color: var(--muted);
  }
  p {
    line-height: 1.6;
  }
  input:not([type='radio']) {
    width: 100%;
    height: 44px;
    padding: 0 12px;
    border: 1px solid var(--line);
    border-radius: 6px;
    background: var(--deep);
    color: inherit;
    font: inherit;
    font-size: 15px;
    outline: 0;
  }
  input:not([type='radio']):focus {
    border-color: var(--lamp-ink);
  }
  .number {
    display: flex;
    align-items: center;
    gap: 12px;
  }
  .number input:not([type='radio']) {
    width: 140px;
  }
  input[type='radio'] {
    accent-color: var(--lamp-ink);
    width: 18px;
    height: 18px;
    margin: 0;
  }
  footer {
    display: flex;
    justify-content: flex-end;
    gap: 4px;
    margin: 16px -8px 0;
  }
  .quiet,
  .strong,
  .danger {
    flex: none;
    min-height: 40px;
    padding: 0 16px;
    border-radius: 20px;
    font-weight: 500;
  }
  .quiet {
    color: var(--muted);
  }
  .strong {
    color: var(--lamp-ink);
  }
  .danger {
    color: var(--danger);
  }
  dl {
    display: grid;
    grid-template-columns: auto 1fr;
    gap: 8px 18px;
    user-select: text;
  }
  dt {
    color: var(--muted);
  }
  dd {
    overflow-wrap: anywhere;
  }
  .choices {
    max-height: min(420px, 60vh);
    margin: 0 -24px;
    padding: 0 24px;
    overflow-y: auto;
    border-block: 1px solid var(--hair);
  }
  .place,
  .line {
    display: flex;
    align-items: center;
    gap: 14px;
    width: calc(100% + 48px);
    margin: 0 -24px;
    padding: 6px 24px;
    cursor: pointer;
  }
  .place:hover,
  .line:hover {
    background: rgb(var(--tint) / 0.05);
  }
  .place {
    min-height: 60px;
  }
  .place span {
    flex: 1;
    min-width: 0;
  }
  .place b {
    font-weight: 400;
    font-size: 15px;
  }
  .line {
    min-height: 48px;
    font-size: 15px;
  }
  .options .line {
    color: var(--paper);
  }
  .options .on {
    color: var(--lamp-ink);
  }
  .dot {
    flex: none;
    width: 18px;
    height: 18px;
    border: 2px solid var(--muted);
    border-radius: 50%;
  }
  .on .dot {
    border-color: var(--lamp-ink);
    background: radial-gradient(circle, var(--lamp-ink) 4px, transparent 4.5px);
  }
  button.line {
    color: var(--muted);
  }
  .on {
    color: var(--lamp-ink);
  }
  small {
    flex: none;
    font-size: 12px;
    color: var(--muted);
  }
  small.here {
    color: var(--lamp-ink);
  }
  .choices p {
    padding: 14px 0;
    font-size: 13px;
    color: var(--muted);
  }
  .new {
    display: flex;
    align-items: center;
    padding: 6px 0;
  }
  .wide {
    width: 100%;
    margin-top: 14px;
  }
</style>
