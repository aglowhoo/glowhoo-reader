import { api, UNSORTED, type Book, type BookLook, type Edit, type Mark, type Row, type Shelf, type View } from './api'

/** note は、右に小さく添える文字 */
export type MenuItem = { label: string; note?: string; danger?: boolean; disabled?: boolean; run: () => void }
export type Dialog =
  | { kind: 'name'; title: string; initial: string; ok: (name: string) => void }
  | { kind: 'confirm'; title: string; text: string; label: string; ok: () => void }
  | { kind: 'position'; title: string; page: number; answer: (move: boolean) => void }
  | { kind: 'info'; book: Book }
  | { kind: 'move'; ids: string[] }
  | { kind: 'import'; paths: string[] }
  | { kind: 'choice'; title: string; options: string[]; selected: number; ok: (index: number) => void }
  | { kind: 'font'; title: string; book: string }
  | { kind: 'mark'; title: string; mark: Mark }
  | { kind: 'page'; title: string; page: number; total: number; ok: (page: number) => void }

/** まとめて削除したあと、「元に戻す」を出しておく長さ */
const UNDO_MS = 5000

/** 本棚の画面の状態と操作。本棚の中身は Rust が持ち、変えるたびに新しい中身が返る */
class ShelfStore {
  view = $state.raw<View | null>(null)
  /** 本棚を読めなかったときの文 */
  failed = $state('')

  /** 詳細を開いている本 */
  selected = $state<string | null>(null)
  /** 選ぶモードで選んでいる本。空なら選ぶモードではない */
  picked = $state.raw<ReadonlySet<string>>(new Set())
  /** 「すべて ›」で開いている段 */
  openRow = $state<string | null>(null)
  /** 検索の言葉。null なら検索していない */
  query = $state<string | null>(null)

  /** 開いている設定のページ */
  settings = $state<'main' | 'perBook' | 'fonts' | 'licenses' | null>(null)

  /** 開いているドライブのページ。設定や本棚の上に重ねる */
  drivePage = $state<'books' | 'export' | null>(null)

  /** title があれば、上に出す。shelf は、本を落とした左の本棚の id */
  menu = $state.raw<{ x: number; y: number; title?: string; shelf?: string; items: MenuItem[] } | null>(null)
  dialog = $state.raw<Dialog | null>(null)
  notice = $state('')
  importing = $state(0)
  /** 「元に戻す」を出しているあいだの本。隠すだけで、まだ消していない */
  deleting = $state.raw<string[]>([])

  #menuAt = { x: 0, y: 0 }
  #noticeTimer = 0
  #edits = 0
  #deleteTimer = 0

  shelves = $derived(this.view?.shelves ?? [])
  shelf = $derived(this.shelves.find((s) => s.id === this.view?.currentShelfId) ?? this.shelves.at(-1))
  books = $derived((this.view?.books ?? []).filter((b) => !this.deleting.includes(b.id)))
  recent = $derived(
    this.books
      .filter((b) => !b.unread && b.lastReadAt > 0)
      .sort((a, b) => b.lastReadAt - a.lastReadAt)
      .slice(0, 3),
  )
  #found = $derived.by(() => {
    const word = plain(this.query ?? '')
    if (!word) return null
    return this.inShelf(this.shelf).filter((b) => plain(b.title).includes(word) || plain(b.author).includes(word))
  })
  /** 並べる段と、その本 */
  rows = $derived.by((): { row: Row; books: Book[] }[] => {
    if (this.#found) return [{ row: { id: '', name: '検索結果' }, books: this.#found }]
    return (this.shelf?.rows ?? []).map((row) => ({ row, books: this.books.filter((b) => b.rowId === row.id) }))
  })
  /** 格子で見せる段（「すべて ›」か、未分類）。null なら棚で見せる */
  grid = $derived.by(() => {
    if (this.openRow !== null) return this.rows.find((r) => r.row.id === this.openRow) ?? null
    return this.shelf?.id === UNSORTED ? (this.rows[0] ?? null) : null
  })
  /** 今見えている本（「すべて選ぶ」の相手） */
  shown = $derived(this.grid ? this.grid.books : this.rows.flatMap((r) => r.books))

  inShelf(shelf?: Shelf) {
    return this.books.filter((b) => shelf?.rows.some((r) => r.id === b.rowId))
  }

  async load() {
    try {
      this.view = await api.view()
      if (this.view.warning) this.say(this.view.warning, 12000)
    } catch (e) {
      this.failed = String(e)
    }
  }

  /** 本を閉じたあと、読んだ位置を本棚に映す */
  async refresh() {
    try {
      this.view = await api.view()
    } catch (e) {
      this.say(String(e), 4000)
    }
  }

  /** 本棚を変える。加えた本棚・段の id を返す。できなかったら知らせを出して undefined */
  async edit(edit: Edit) {
    const turn = ++this.#edits
    try {
      const { view, added } = await api.edit(edit)
      // 続けて変えたときに、先に出した返事で画面を戻さない
      if (turn === this.#edits) this.view = view
      return added
    } catch (e) {
      this.say(String(e), 4000)
    }
  }

  /** この本だけの見た目を変える。続けて押しても1つずつ進むように、返事を待たずに画面に映す */
  setLook(book: Book, look: BookLook) {
    this.view = { ...this.view!, books: this.view!.books.map((b) => (b.id === book.id ? { ...b, look } : b)) }
    this.edit({ op: 'setLook', id: book.id, look }).then((done) => {
      if (done === undefined) this.refresh()
    })
  }

  say(text: string, ms = 2500) {
    clearTimeout(this.#noticeTimer)
    this.notice = text
    this.#noticeTimer = window.setTimeout(() => (this.notice = ''), ms)
  }

  /** 開いている詳細・選ぶモード・格子・検索・設定を閉じる */
  reset() {
    this.selected = this.openRow = this.query = this.settings = this.drivePage = null
    this.picked = new Set()
  }

  /** 歯車：設定を出す。出ていれば閉じる */
  openSettings() {
    const open = !this.settings || !!this.drivePage
    this.reset()
    if (open) this.settings = 'main'
  }

  async select(shelfId: string) {
    this.reset()
    await this.finishDelete()
    await this.edit({ op: 'selectShelf', id: shelfId })
  }

  // ---- 選ぶモード ----

  pick(ids: string[]) {
    this.selected = null
    // 全部選んであれば外し、1冊でも選んでいなければ全部選ぶ
    const all = ids.every((id) => this.picked.has(id))
    const next = new Set(this.picked)
    ids.forEach((id) => (all ? next.delete(id) : next.add(id)))
    this.picked = next
  }

  // ---- 削除 ----

  /** まとめて削除する。5秒は隠すだけにして、「元に戻す」で戻せるようにする */
  async deleteSoon(ids: string[]) {
    await this.finishDelete()
    this.picked = new Set()
    this.deleting = ids
    this.#deleteTimer = window.setTimeout(() => this.finishDelete(), UNDO_MS)
  }

  undoDelete() {
    clearTimeout(this.#deleteTimer)
    this.deleting = []
  }

  async finishDelete() {
    clearTimeout(this.#deleteTimer)
    const ids = this.deleting
    if (!ids.length) return
    await this.edit({ op: 'deleteBooks', ids })
    this.deleting = []
  }

  // ---- 取り込み ----

  async chooseFiles() {
    const paths = await api.pickEpubs()
    if (paths.length) this.takeIn(paths)
  }

  /** 段を選ぶまでもないとき（段のない本棚、未分類）は、未分類へ */
  takeIn(paths: string[]) {
    if (this.shelf?.id === UNSORTED || !this.shelf?.rows.length) this.import(paths, UNSORTED)
    else this.dialog = { kind: 'import', paths }
  }

  async import(paths: string[], rowId: string) {
    this.importing += paths.length
    try {
      const { view, ok, failed, reason } = await api.importBooks(paths, rowId)
      this.view = view
      if (!failed) this.say(`${ok}冊取り込みました`, 4000)
      else if (!ok) this.say(reason ?? '取り込めませんでした', 4000)
      else this.say(`${ok}冊取り込みました。${failed}冊は取り込めませんでした`, 4000)
    } catch (e) {
      this.say(String(e), 4000)
    }
    this.importing -= paths.length
  }

  // ---- メニュー ----

  /** 押したボタンの下か、右クリックした所にメニューを出す */
  openMenu(e: MouseEvent, items: MenuItem[]) {
    e.preventDefault()
    e.stopPropagation()
    let { clientX: x, clientY: y } = e
    if (e.type === 'click') {
      const r = (e.currentTarget as HTMLElement).getBoundingClientRect()
      x = r.right
      y = r.bottom
    }
    this.#menuAt = { x, y }
    this.menu = { x, y, items }
  }

  /** ハイライトの書き出し */
  exportMenu(id: string): MenuItem[] {
    return [
      { label: 'コピー', run: () => this.#export(async () => navigator.clipboard.writeText(await api.highlightsText(id)), 'ハイライトをコピーしました') },
      { label: 'TXTファイルで保存', run: () => this.#export(() => api.saveHighlights(id), 'ハイライトを保存しました') },
    ]
  }

  async #export(run: () => Promise<boolean | void>, done: string) {
    try {
      if ((await run()) !== false) this.say(done)
    } catch (e) {
      this.say(String(e), 4000)
    }
  }

  addShelf = () =>
    (this.dialog = {
      kind: 'name',
      title: '本棚を追加',
      initial: '',
      ok: (name) => {
        this.reset()
        this.edit({ op: 'addShelf', name })
      },
    })

  addRow = () => {
    const shelfId = this.shelf!.id
    this.dialog = { kind: 'name', title: '段を追加', initial: '', ok: (name) => this.edit({ op: 'addRow', shelfId, name }) }
  }

  #renameShelf(s: Shelf) {
    this.dialog = { kind: 'name', title: '本棚の名前を変更', initial: s.name, ok: (name) => this.edit({ op: 'renameShelf', id: s.id, name }) }
  }

  #deleteShelf(s: Shelf) {
    this.dialog = {
      kind: 'confirm',
      title: '本棚を削除',
      text: `「${s.name}」を削除します。中の本は「未分類」の左端に移ります。`,
      label: '削除',
      ok: () => {
        this.reset()
        this.edit({ op: 'deleteShelf', id: s.id })
      },
    }
  }

  /** 上のバーの ⋮ */
  topMenu(): MenuItem[] {
    const s = this.shelf!
    if (s.id === UNSORTED) return [{ label: 'パソコンから取り込む', run: () => this.chooseFiles() }]
    return [
      { label: 'パソコンから取り込む', run: () => this.chooseFiles() },
      { label: '段を追加', run: this.addRow },
      { label: '本棚の名前を変更', run: () => this.#renameShelf(s) },
      { label: '本棚を削除', danger: true, run: () => this.#deleteShelf(s) },
    ]
  }

  shelfMenu(s: Shelf): MenuItem[] {
    const own = this.shelves.slice(0, -1)
    return [
      { label: '名前を変更', run: () => this.#renameShelf(s) },
      ...this.#moves('moveShelf', s.id, own.indexOf(s), own.length),
      { label: '本棚を削除', danger: true, run: () => this.#deleteShelf(s) },
    ]
  }

  rowMenu(row: Row): MenuItem[] {
    const rows = this.shelf!.rows
    return [
      {
        label: '名前を変更',
        run: () =>
          (this.dialog = { kind: 'name', title: '段の名前を変更', initial: row.name, ok: (name) => this.edit({ op: 'renameRow', id: row.id, name }) }),
      },
      ...this.#moves('moveRow', row.id, rows.indexOf(row), rows.length),
      {
        label: '段を削除',
        danger: true,
        run: () =>
          (this.dialog = {
            kind: 'confirm',
            title: '段を削除',
            text: `段「${row.name}」を削除します。中の本は「未分類」の先頭に移ります。`,
            label: '削除',
            ok: () => this.edit({ op: 'deleteRow', id: row.id }),
          }),
      },
    ]
  }

  /** 端にあるときは、その向きの項目を出さない */
  #moves(op: 'moveShelf' | 'moveRow', id: string, index: number, count: number): MenuItem[] {
    const items: MenuItem[] = []
    if (index > 0) items.push({ label: '上へ移動', run: () => this.edit({ op, id, delta: -1 }) })
    if (index < count - 1) items.push({ label: '下へ移動', run: () => this.edit({ op, id, delta: 1 }) })
    return items
  }

  /** 本の操作 */
  bookMenu(b: Book): MenuItem[] {
    // 書き出しは、同じ所に次のメニューを出す
    const toExport: MenuItem = { label: 'ハイライトを書き出す', run: () => (this.menu = { ...this.#menuAt, items: this.exportMenu(b.id) }) }
    return [
      { label: '置き場所を変える', run: () => (this.dialog = { kind: 'move', ids: [b.id] }) },
      // 章の名前を本の目次から取るので、ダウンロードしていない灰色の本では出さない
      ...(b.downloaded && b.hasMarks ? [toExport] : []),
      ...(b.downloaded ? [{ label: '表紙を読み込み直す', run: () => this.#reloadCover(b) }] : []),
      ...(b.isDrive ? this.#driveMenu(b) : [this.#deleteItem(b)]),
    ]
  }

  #driveMenu(b: Book): MenuItem[] {
    const remove = {
      label: 'ダウンロードを消す',
      run: () => this.removeDownloads([b.id], `「${b.title}」のファイルを端末から消します。本は灰色の本として本棚に残り、読書位置・しおり・ハイライトも残ります。もう一度開くとダウンロードし直します。`),
    }
    return [
      ...(b.downloaded ? [remove] : []),
      {
        label: '本棚から外す',
        danger: true,
        run: () =>
          (this.dialog = {
            kind: 'confirm',
            title: '本棚から外す',
            text: `「${b.title}」を本棚から外します。同期しているほかの端末の本棚からも外れ、しおり・ハイライト・読書位置も消えます。ドライブのファイルは消えません。`,
            label: '外す',
            ok: () => {
              this.picked = new Set()
              this.edit({ op: 'deleteBooks', ids: [b.id] })
            },
          }),
      },
    ]
  }

  /** 確かめてから、ドライブの本のファイルだけを消す。灰色の本として本棚に残る */
  removeDownloads(ids: string[], text: string) {
    this.dialog = {
      kind: 'confirm',
      title: 'ダウンロードを消す',
      text,
      label: '消す',
      ok: () => {
        this.picked = new Set()
        this.edit({ op: 'removeDownloads', ids })
      },
    }
  }

  #deleteItem(b: Book): MenuItem {
    return {
      label: '本を削除',
      danger: true,
      run: () =>
        (this.dialog = {
          kind: 'confirm',
          title: '本を削除',
          text: `「${b.title}」を削除します。しおり・ハイライト・読書位置も消え、元に戻せません。`,
          label: '削除',
          ok: () => {
            this.picked = new Set()
            this.edit({ op: 'deleteBooks', ids: [b.id] })
          },
        }),
    }
  }

  async #reloadCover(b: Book) {
    try {
      const view = await api.reloadCover(b.id)
      if (view) this.view = view
      this.say(view ? '表紙を読み込み直しました' : '表紙画像が見つかりませんでした')
    } catch (e) {
      this.say(String(e), 4000)
    }
  }

  async markUnread(ids: string[]) {
    const read = this.books.filter((b) => ids.includes(b.id) && !b.unread)
    this.picked = new Set()
    if ((await this.edit({ op: 'markUnread', ids: read.map((b) => b.id) })) === undefined) return
    this.say(read.length === 1 ? `「${read[0].title}」を未読にしました` : `${read.length}冊を未読にしました`)
  }

  // ---- 左の本棚へ落とす ----

  /** 本を左の本棚の上で離したとき。その横に段を並べ、選んだ段へ移す。段を選ぶまでもない「未分類」へは、そのまま移す */
  dropOn(shelfId: string, ids: string[], x: number, y: number) {
    const s = this.shelves.find((s) => s.id === shelfId)
    if (!s) return
    const move = (rowId: string) => {
      this.picked = new Set()
      return this.edit({ op: 'moveBooks', ids, rowId })
    }
    if (s.id === UNSORTED) return void move(UNSORTED)
    const books = this.books.filter((b) => ids.includes(b.id))
    const addRow = async (name: string) => {
      const id = await this.edit({ op: 'addRow', shelfId, name })
      if (id) move(id)
    }
    this.menu = {
      x,
      y,
      shelf: s.id,
      title: s.rows.length ? '段を選んでください' : 'まだ段がありません',
      items: [
        ...s.rows.map((r) => {
          const here = books.every((b) => b.rowId === r.id)
          return { label: r.name, note: here ? '今の段' : undefined, disabled: here, run: () => move(r.id) }
        }),
        { label: '段を追加', run: () => (this.dialog = { kind: 'name', title: '段を追加', initial: '', ok: addRow }) },
      ],
    }
  }

  placeLabel(rowId: string) {
    for (const s of this.shelves.slice(0, -1)) {
      const row = s.rows.find((r) => r.id === rowId)
      if (row) return `${s.name} / ${row.name}`
    }
    return '未分類'
  }
}

/** 大文字と小文字、全角と半角を区別しないで探すため */
const plain = (s: string) => s.normalize('NFKC').toLowerCase().trim()

export const shelf = new ShelfStore()
