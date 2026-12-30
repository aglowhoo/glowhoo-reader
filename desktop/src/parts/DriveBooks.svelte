<script lang="ts">
  import { onMount, tick } from 'svelte'
  import { api, sizeText, type DriveFile } from '../lib/api'
  import { boxOrder, drive, ROOT_NAME, shownName } from '../lib/drive.svelte'
  import { shelf } from '../lib/shelf.svelte'
  import DriveExport from './DriveExport.svelte'
  import Icon from './Icon.svelte'

  /** 引き始めたとみなす動きと、端に近づいたらスクロールする幅・1コマの速さ */
  const SLOP = 6
  const EDGE = 48
  const SPEED = 12

  /** 今見ているフォルダ。いちばん上は空文字 */
  let folder = $state('')
  /** チェックした本。フォルダを移っても残る */
  let selected = $state.raw<ReadonlySet<string>>(new Set())
  /** 移動先を選んでいるとき、移すもの */
  let moving = $state.raw<DriveFile[] | null>(null)
  /** 検索の言葉。null なら検索していない */
  let query = $state<string | null>(null)
  /** 書き出しの画面を重ねているとき、書き出すもの */
  let exporting = $state.raw<DriveFile[] | null>(null)
  let busy = $state(false)
  /** 引いている本やフォルダと、今離したら入るフォルダ */
  let carried = $state.raw<{ files: DriveFile[]; x: number; y: number; to: string | null } | null>(null)

  let list = $state<HTMLElement>()
  let crumbs = $state<HTMLElement>()
  /** 下のフォルダに入るときに覚えておく位置：いちばん上に見えていた行と、その行の上の端までの距離 */
  type Place = { row: string; top: number }
  const remembered = new Map<string, Place>()

  const tree = $derived(drive.tree)
  const root = $derived(tree?.root ?? '')
  // ほかの端末で消されたフォルダを見ていたら、いちばん上を出す
  const current = $derived(tree?.file(folder) ? folder : root)
  const path = $derived(tree?.path(current) ?? [])
  const here = $derived(path.at(-1)?.name ?? ROOT_NAME)
  const have = $derived(new Set(shelf.books.filter((b) => b.isDrive).map((b) => b.driveId)))
  const picked = $derived([...selected].flatMap((id) => tree?.file(id) ?? []))
  const toAdd = $derived(picked.filter((f) => !have.has(f.id)))
  const waiting = $derived(query === null && !moving ? drive.uploads.filter((u) => u.parent === current) : [])

  // 全角と半角、大文字と小文字は区別しない
  const plain = (s: string) => s.normalize('NFKC').toLowerCase()
  const shown = $derived.by(() => {
    if (!tree) return []
    let files = tree.children(current)
    if (query !== null) {
      const words = plain(query).split(/\s+/).filter(Boolean)
      files = words.length ? tree.files.filter((f) => words.every((w) => plain(shownName(f)).includes(w))) : []
    }
    if (moving) files = files.filter((f) => f.isFolder && !moving!.some((m) => m.id === f.id))
    return [...files].sort(boxOrder)
  })
  const books = $derived(moving ? [] : shown.filter((f) => !f.isFolder))
  const all = $derived(books.every((b) => selected.has(b.id)))
  /** 検索の結果に添える、フォルダの場所 */
  const place = (f: DriveFile) => (query === null ? [] : [[ROOT_NAME, ...tree!.path(f.parent).map((p) => p.name)].join(' › ')])

  /** 行の上の端が、一覧の上の端からどれだけ下にあるか */
  const topOf = (row: Element) => row.getBoundingClientRect().top - list!.getBoundingClientRect().top

  async function show(id: string, at?: Place) {
    query = null
    folder = id
    await tick()
    list?.scrollTo(0, 0)
    crumbs?.scrollTo({ left: crumbs.scrollWidth })
    // まだ描いていない行の高さは見積もりなので、描かれてから合わせ直す
    for (let i = 0; at && i < 3 && current === id; i++) {
      const row = list?.querySelector(`[data-row="${CSS.escape(at.row)}"]`)
      if (row) list!.scrollTop += topOf(row) - at.top
      await new Promise(requestAnimationFrame)
    }
  }
  function enter(f: DriveFile) {
    const row = query === null && [...(list?.querySelectorAll<HTMLElement>('[data-row]') ?? [])].find((r) => topOf(r) + r.offsetHeight > 0)
    if (row) remembered.set(current, { row: row.dataset.row!, top: topOf(row) })
    show(f.id)
  }
  function jump(id: string) {
    remembered.clear()
    show(id)
  }

  /** Esc とマウスの横のボタン：開いているものを1つ閉じるか、1つ上のフォルダへ。いちばん上なら、前の画面へ（左上の ← は、フォルダの深さによらず前の画面へ） */
  function back() {
    if (query !== null) query = null
    else if (path.length) {
      const parent = path.at(-2)?.id ?? root
      show(parent, remembered.get(parent))
    } else if (moving) moving = null
    else shelf.drivePage = null
  }
  function check(ids: string[], on: boolean) {
    const next = new Set(selected)
    ids.forEach((id) => (on ? next.add(id) : next.delete(id)))
    selected = next
  }

  /** ドライブの操作をする。終わるまで次の操作は受けない */
  async function run(f: () => Promise<void>) {
    if (busy) return
    busy = true
    try {
      await f()
    } catch (e) {
      drive.fail(e)
    }
    busy = false
  }

  onMount(() => {
    drive.page = {
      back,
      find: () => {
        if (tree && !moving) query ??= ''
      },
      dropTo: () => (tree && !moving && query === null ? here : null),
      drop: (paths) => drive.upload(paths, current),
    }
    // 送り終えた本はチェックしておき、続けて本棚に加えられるようにする
    drive.onsent = (f) => check([f.id], true)
    drive.refresh()
    return () => (drive.page = drive.onsent = null)
  })

  async function again() {
    if (drive.expired) await drive.connect()
    if (!drive.expired) drive.refresh()
  }

  async function chooseFiles() {
    const to = current
    const paths = await api.pickEpubs()
    if (paths.length) drive.upload(paths, to)
  }
  function newFolder() {
    const parent = current
    // 作ったら、その中を開く（続けてアップロードしたり、移したりできるように）
    shelf.dialog = { kind: 'name', title: '新しいフォルダ', initial: '', ok: (name) => run(async () => enter(await drive.createFolder(name, parent))) }
  }
  function move(files: DriveFile[], to: string) {
    return run(async () => {
      await drive.move(files, to)
      shelf.say(files.length === 1 ? `「${shownName(files[0])}」を移しました` : `${files.length}冊を移しました`)
      check(files.map((f) => f.id), false)
      moving = null
    })
  }
  function startMoving(files: DriveFile[]) {
    query = null
    moving = files
  }
  function confirmDelete(files: DriveFile[]) {
    const inside = tree!.booksIn(files)
    const onShelf = inside.filter((f) => have.has(f.id)).length
    const [one] = files
    const what = files.length > 1 ? `${inside.length}冊` : one.isFolder ? `フォルダ「${one.name}」と中の本 ${inside.length}冊` : `「${shownName(one)}」`
    const shelved = `${inside.length === 1 ? 'この本は' : `このうち${onShelf}冊は`}本棚にあり、すべての端末の本棚からも外れます。読書位置・しおり・ハイライトも消えます。`
    shelf.dialog = {
      kind: 'confirm',
      title: 'ドライブから完全に削除',
      text: `${what}をドライブから消します。元に戻せません。${onShelf ? shelved : ''}アップロードするときに選んだ、もとの EPUB は消えません。`,
      label: '削除',
      ok: () =>
        run(async () => {
          await drive.delete(files)
          check(inside.map((f) => f.id), false)
          shelf.say('ドライブから削除しました')
        }),
    }
  }
  const add = () =>
    run(async () => {
      const n = await drive.add(toAdd)
      shelf.say(`${n}冊をダウンロードしています。本棚の「未分類」に並びます`, 4000)
      shelf.drivePage = null
    })

  const addMenu = () => [
    { label: 'EPUB をアップロード', run: chooseFiles },
    { label: '新しいフォルダ', run: newFolder },
  ]
  const folderMenu = (f: DriveFile) => [
    {
      label: '名前を変える',
      run: () => (shelf.dialog = { kind: 'name', title: 'フォルダの名前', initial: f.name, ok: (name) => run(() => drive.rename(f, name)) }),
    },
    { label: '移動', run: () => startMoving([f]) },
    { label: '書き出す', run: () => (exporting = [f]) },
    { label: '完全に削除', danger: true, run: () => confirmDelete([f]) },
  ]

  // ---- 引いて移す ----

  /** 行を引いて、フォルダの行か、上の道すじのフォルダに落とす。チェックした本を引いたら、チェックした本をまとめて */
  function press(e: PointerEvent, f: DriveFile) {
    if (e.button !== 0 || moving || busy) return
    const files = selected.has(f.id) ? picked : [f]
    const start = { x: e.clientX, y: e.clientY }
    let frame = 0
    const aim = (x: number, y: number) => {
      const to = document.elementFromPoint(x, y)?.closest<HTMLElement>('[data-folder]')?.dataset.folder ?? null
      // もう入っているフォルダと、移すフォルダ自身やその中には落とせない
      const inside = to !== null && [to, ...tree!.path(to).map((p) => p.id)].some((id) => files.some((m) => m.id === id))
      carried = { files, x, y, to: to !== null && !inside && files.some((m) => m.parent !== to) ? to : null }
    }
    const scroll = () => {
      const r = list!.getBoundingClientRect()
      const { x, y } = carried!
      const top = list!.scrollTop
      if (y > r.top && y < r.top + EDGE) list!.scrollTop -= SPEED
      else if (y > r.bottom - EDGE && y < r.bottom + EDGE) list!.scrollTop += SPEED
      if (list!.scrollTop !== top) aim(x, y)
      frame = requestAnimationFrame(scroll)
    }
    const end = (drop: boolean) => {
      stop.abort()
      cancelAnimationFrame(frame)
      if (!carried) return
      const { to } = carried
      carried = null
      // 離したときのクリックで、フォルダが開いたりチェックが付いたりしないように
      const swallow = (c: Event) => c.stopPropagation()
      window.addEventListener('click', swallow, { capture: true, once: true })
      setTimeout(() => window.removeEventListener('click', swallow, { capture: true }))
      if (drop && to !== null) move(files, to)
    }
    const stop = new AbortController()
    const { signal } = stop
    window.addEventListener(
      'pointermove',
      (m) => {
        if (!carried) {
          if (Math.hypot(m.clientX - start.x, m.clientY - start.y) < SLOP) return
          frame = requestAnimationFrame(scroll)
        }
        aim(m.clientX, m.clientY)
      },
      { signal },
    )
    window.addEventListener('pointerup', () => end(true), { signal })
    window.addEventListener('pointercancel', () => end(false), { signal })
    window.addEventListener('blur', () => end(false), { signal })
    window.addEventListener(
      'keydown',
      (k) => {
        if (k.key !== 'Escape' || !carried) return
        k.stopPropagation()
        end(false)
      },
      { signal, capture: true },
    )
  }

  const focus = (input: HTMLInputElement) => input.focus()
</script>

{#if exporting}
  <DriveExport files={exporting} onback={() => (exporting = null)} />
{:else}
  <main class={['grain', { carrying: carried }]}>
    <header>
      {#if moving}
        <button class="icon" title="移動をやめる" aria-label="移動をやめる" onclick={() => (moving = null)}><Icon name="close" /></button>
        <h1>{moving.length === 1 ? '移す先を選ぶ' : `${moving.length}冊を移す先を選ぶ`}</h1>
        <button class="text" disabled={busy} onclick={newFolder}>新しいフォルダ</button>
      {:else if query !== null}
        <button class="icon" title="検索を閉じる" aria-label="検索を閉じる" onclick={back}><Icon name="back" /></button>
        <input placeholder="ドライブの本を検索" aria-label="ドライブの本を検索" bind:value={query} {@attach focus} />
      {:else}
        <button class="icon" title="戻る" aria-label="戻る" onclick={() => (shelf.drivePage = null)}><Icon name="back" /></button>
        <h1>ドライブの本</h1>
        {#if tree && !busy}
          <button class="icon" title="検索" aria-label="検索" onclick={() => (query = '')}><Icon name="search" /></button>
          <button class="icon" title="加える" aria-label="加える" onclick={(e) => shelf.openMenu(e, addMenu())}><Icon name="add" /></button>
        {/if}
      {/if}
    </header>

    {#if query === null}
      <nav class="crumbs" aria-label="フォルダの道すじ" bind:this={crumbs}>
        {#each [{ id: root, name: ROOT_NAME }, ...path] as f, i (f.id)}
          {#if i}<span>›</span>{/if}
          {#if i === path.length}<b>{f.name}</b>
          {:else}<button data-folder={f.id} class={{ aimed: carried?.to === f.id }} onclick={() => jump(f.id)}>{f.name}</button>{/if}
        {/each}
      </nav>
    {/if}

    <div class="list thin" bind:this={list}>
      <div class="column">
        {#if !tree}
          {#if drive.waiting}
            <p>ブラウザーでログインしてください</p>
            <button class="text" onclick={() => api.driveCancel()}>やめる</button>
          {:else if drive.error}
            <p class="error">{drive.error}</p>
            <button class="text" onclick={again}>{drive.expired ? 'つなぎ直す' : 'もう一度'}</button>
          {:else}<p>読み込んでいます…</p>{/if}
        {:else}
          {#each waiting as u (u.id)}
            {const part = $derived((u.sent ?? 0) / Math.max(1, u.size))}
            <div class="row">
              <span class="words">
                <span class="cut faint">{shownName(u)}</span>
                <small class={{ error: u.error }}>{u.error || (u.sent ? `アップロード中 ${Math.floor(part * 100)}%` : 'アップロード待ち')}</small>
                <span class="bar"><i style:width="{part * 100}%"></i></span>
              </span>
              {#if u.error}<button class="text" onclick={() => drive.sendUploads(true)}>もう一度</button>{/if}
              <button class="icon" title="アップロードをやめる" aria-label="アップロードをやめる" onclick={() => drive.cancelUpload(u.id)}><Icon name="close" size={18} /></button>
            </div>
          {/each}
          {#if books.length >= 2}
            <div class="all">
              <button class="text" onclick={() => check(books.map((b) => b.id), !all)}>{query === null ? 'このフォルダの' : '見つかった'}{all ? '選択を外す' : '本をすべて選ぶ'}</button>
            </div>
          {/if}
          {#each shown as f (f.id)}
            {#if f.isFolder}
              <div class={['row', { aimed: carried?.to === f.id }]} data-folder={f.id} data-row={f.id}>
                <button class="main" onclick={() => enter(f)} onpointerdown={(e) => press(e, f)} oncontextmenu={(e) => !moving && !busy && shelf.openMenu(e, folderMenu(f))}>
                  <span class="lamp"><Icon name="folder" /></span>
                  <span class="words"><span class="two">{f.name}</span><small class="cut">{[`${tree.booksIn([f]).length}冊`, ...place(f)].join('・')}</small></span>
                  {#if moving}<Icon name="right" size={18} />{/if}
                </button>
                {#if !moving}
                  <button class="icon" title="「{f.name}」の操作" aria-label="「{f.name}」の操作" disabled={busy} onclick={(e) => shelf.openMenu(e, folderMenu(f))}><Icon name="more" size={20} /></button>
                {/if}
              </div>
            {:else}
              <label class="row" data-row={f.id} onpointerdown={(e) => press(e, f)}>
                <span class="words">
                  <span class={['two', { faint: have.has(f.id) }]}>{shownName(f)}</span>
                  <small class="cut">{[...(have.has(f.id) ? ['本棚にあります'] : []), sizeText(f.size), ...place(f)].join('・')}</small>
                </span>
                <input type="checkbox" checked={selected.has(f.id)} onchange={(e) => check([f.id], e.currentTarget.checked)} />
              </label>
            {/if}
          {:else}
            {#if query !== null}{#if query.trim()}<p>見つかりませんでした</p>{/if}
            {:else if moving}<p>この中にフォルダはありません</p>
            {:else if !waiting.length}<p>このフォルダには、まだ何もありません。右上の＋から EPUB をアップロードできます</p>{/if}
          {/each}
        {/if}
      </div>
    </div>

    <footer>
      <div class="column">
        {#if moving}
          {const can = $derived(!!tree && moving.some((m) => m.parent !== current))}
          <button class="go" disabled={!can || busy} onclick={() => move(moving!, current)}>{can ? `「${here}」に移す` : '移すフォルダを開いてください'}</button>
        {:else}
          {#if picked.length}
            <button class="act" disabled={busy} onclick={() => startMoving(picked)}><Icon name="move" />移動</button>
            <button class="act" disabled={busy} onclick={() => (exporting = picked)}><Icon name="share" />書き出す</button>
            <button class="act danger" disabled={busy} onclick={() => confirmDelete(picked)}><Icon name="trash" />削除</button>
          {/if}
          <button class="go" disabled={!toAdd.length || busy} onclick={add}>
            {!picked.length ? '本を選んでください' : toAdd.length ? `${toAdd.length}冊をダウンロード` : '本棚にあります'}
          </button>
        {/if}
      </div>
    </footer>
  </main>
{/if}

{#if carried}
  <div class="carried" style:left="{carried.x + 14}px" style:top="{carried.y + 10}px">
    {carried.files.length === 1 ? shownName(carried.files[0]) : `${carried.files.length}冊`}
  </div>
{/if}

<style>
  main {
    flex: 1;
    min-width: 0;
    display: flex;
    flex-direction: column;
    background-color: var(--grid);
  }
  .carrying,
  .carrying :global(*) {
    cursor: grabbing;
  }
  header {
    flex: none;
    display: flex;
    align-items: center;
    height: 56px;
    padding: 0 10px 0 8px;
    border-bottom: 1px solid var(--hair);
  }
  h1 {
    flex: 1;
    padding-left: 4px;
    font-size: 19px;
    font-weight: 600;
  }
  header input {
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
  header input::placeholder {
    color: var(--muted);
  }
  .crumbs {
    flex: none;
    display: flex;
    align-items: center;
    height: 48px;
    padding: 0 10px;
    border-bottom: 1px solid var(--hair);
    overflow-x: auto;
    scrollbar-width: none;
    white-space: nowrap;
  }
  .crumbs span {
    color: var(--muted);
  }
  .crumbs b,
  .crumbs button {
    flex: none;
    padding: 6px 10px;
    border-radius: 8px;
  }
  .crumbs button {
    color: var(--lamp-ink);
    font-weight: 500;
  }
  .crumbs button:hover {
    background-color: rgb(var(--tint) / 0.05);
  }
  .list {
    flex: 1;
    min-height: 0;
    overflow-y: auto;
  }
  .column {
    max-width: 760px;
    margin: 0 auto;
    padding: 8px 16px;
  }
  .row {
    display: flex;
    align-items: center;
    min-height: 56px;
    padding: 0 6px 0 16px;
    border-radius: 8px;
    /* 本が多いフォルダでも、見えているところだけを描く */
    content-visibility: auto;
    contain-intrinsic-height: auto 56px;
  }
  label.row {
    padding-right: 19px;
    cursor: pointer;
  }
  .row[data-folder]:hover,
  label.row:hover {
    background-color: rgb(var(--tint) / 0.05);
  }
  .main {
    flex: 1;
    min-width: 0;
    display: flex;
    align-items: center;
    gap: 12px;
    min-height: 56px;
  }
  .main:active:not(:disabled) {
    scale: 1;
  }
  .aimed,
  .row.aimed:hover {
    background-color: rgb(240 181 74 / 0.16);
    box-shadow: inset 0 0 0 2px var(--lamp-ink);
  }
  .lamp {
    color: var(--lamp-ink);
  }
  .words {
    flex: 1;
    min-width: 0;
    padding: 8px 12px 8px 0;
    font-size: 15px;
  }
  .two {
    display: -webkit-box;
    -webkit-box-orient: vertical;
    -webkit-line-clamp: 2;
    line-clamp: 2;
    overflow: hidden;
    overflow-wrap: anywhere;
  }
  .faint {
    color: var(--muted);
  }
  small {
    margin-top: 2px;
    font-size: 12px;
    line-height: 17px;
    color: var(--muted);
  }
  .row .icon {
    color: var(--muted);
  }
  label input {
    flex: none;
    width: 18px;
    height: 18px;
    margin: 0;
    accent-color: var(--lamp-ink);
    cursor: pointer;
  }
  .bar {
    display: block;
    height: 3px;
    margin-top: 6px;
    border-radius: 2px;
    background: var(--hair);
    overflow: hidden;
  }
  .bar i {
    display: block;
    height: 100%;
    background: var(--lamp-ink);
  }
  .all {
    text-align: right;
  }
  .text {
    min-height: 44px;
    padding: 0 12px;
    color: var(--lamp-ink);
  }
  p {
    padding: 16px;
    line-height: 22px;
    color: var(--muted);
  }
  .error {
    color: var(--danger);
  }
  footer {
    flex: none;
    border-top: 1px solid var(--hair);
  }
  footer .column {
    display: flex;
    align-items: center;
    gap: 8px;
    padding-block: 12px;
  }
  .go {
    flex: 1;
    min-height: 48px;
    border-radius: 8px;
  }
  .act {
    display: grid;
    justify-items: center;
    gap: 2px;
    min-width: 60px;
    padding: 6px 4px 4px;
    border-radius: 8px;
    font-size: 11px;
  }
  .act:hover:not(:disabled) {
    background-color: rgb(var(--tint) / 0.06);
  }
  .danger {
    color: var(--danger);
  }
  .carried {
    position: fixed;
    z-index: 10;
    max-width: 320px;
    padding: 8px 14px;
    border-radius: 8px;
    background: var(--detail);
    box-shadow:
      0 0 0 1px var(--line),
      0 8px 20px rgb(0 0 0 / 0.45);
    white-space: nowrap;
    overflow: hidden;
    text-overflow: ellipsis;
    pointer-events: none;
  }
</style>
