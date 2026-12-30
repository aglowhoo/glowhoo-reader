import { untrack } from 'svelte'
import { api, READER_ORIGIN, type Book, type Bookmark, type Location, type Mark, type Opened } from './api'
import { prefs, themeOf } from './prefs.svelte'
import { shelf } from './shelf.svelte'

/** ページを動かす長さ（bridge.js のスライドと同じ） */
const TURN_MS = 240
/** ホイールで1回めくってから、次にめくれるまで */
const WHEEL_MS = 300

// 小・標準・大。値はスマホ版の readerSettingsJson と同じ
const LINE_HEIGHTS = [1.5, 1.8, 2.1]
const MARGINS = [10, 22, 40]
const HEADER_SPACE = 20
/** 書名と本文の間を、下の余白より広くあける分 */
const HEADER_GAP = 8

/** page は、今の組み方でのページ（0から）。行き先が分からなければ -1 */
export type TocEntry = { label: string; level: number; page: number }
/** 検索の結果。before と after は前後の文 */
export type Hit = Location & { len: number; before: string; match: string; after: string; page: number }
export type Tab = 'toc' | 'bookmarks' | 'marks'
/** 下のバーのボタンで、その上に出すパネル */
export type Panel = 'toc' | 'text' | 'theme' | 'paging' | 'other'

/** 読書画面の状態と、本文（iframe の中の reader.js）とのやりとり。スマホ版の ReaderController と同じ役目 */
class Reader {
  /** 読んでいる本の id。null なら本棚 */
  id = $state<string | null>(null)
  /** 開いたときの本 */
  #last: Book | undefined = undefined
  // 読んでいるあいだに、同期で本棚から外れても、閉じるまでは読める
  book = $derived(this.id === null ? undefined : (shelf.books.find((b) => b.id === this.id) ?? this.#last))
  title = $derived(this.book?.title ?? '')
  vertical = $derived(this.book?.vertical ?? true)
  /** この本で今使う見た目。夜のあいだは、本ごとに覚えたテーマより夜のテーマを優先する */
  look = $derived.by(() => {
    const s = prefs.forBook(this.book?.look ?? {})
    return prefs.night ? { ...s, theme: prefs.now.nightTheme } : s
  })
  theme = $derived(themeOf(this.look.theme))
  /** 本文を組み立てているあいだ（設定を変えたあとも） */
  loading = $state(true)
  /** 開いてから一度でも組み上がったか */
  shown = $state(false)
  /** 組み立ての進み具合（0〜1） */
  progress = $state(0)
  error = $state('')
  /** 上下のバーを出しているか */
  bar = $state(false)
  panel = $state<Panel | null>(null)
  /** 目次パネルで開いているタブ。パネルを閉じても、本を開いているあいだは覚えておく */
  tab = $state<Tab>('toc')

  /** 見えているページ（見開きでは、その1ページ目）と、総ページ数 */
  page = $state(0)
  total = $state(1)
  spread = $state(false)
  /** 目次。まだ調べ終わっていなければ null */
  toc = $state.raw<TocEntry[] | null>(null)
  bookmarks = $state.raw<Bookmark[]>([])
  /** しおりの id と、今の組み方でのページ */
  bookmarkPages = $state.raw<ReadonlyMap<string, number>>(new Map())
  /** ハイライト・下線とメモ */
  marks = $state.raw<Mark[]>([])
  /** ハイライトの id と、今の組み方での始まりのページ */
  markPages = $state.raw<ReadonlyMap<string, number>>(new Map())
  /** ページジャンプの前と、戻ったあとの位置。窓の大きさが変わっても戻れるように、ページではなく位置で覚える */
  before = $state.raw<Location[]>([])
  after = $state.raw<Location[]>([])

  /** 検索のパネルを出しているか */
  searching = $state(false)
  query = $state('')
  hits = $state.raw<Hit[]>([])
  /** 検索し終えたか */
  searched = $state(false)
  /** 本文で見ている結果。まだ選んでいなければ -1 */
  hit = $state(-1)

  /** 拡大している挿絵。x・y はダブルクリックした所、rect は本文の中での位置（どれも窓の幅・高さに対する割合） */
  image = $state.raw<{ src: string; x: number; y: number; rect: number[] | null } | null>(null)
  /** 挿絵を元の位置へ縮めているところ */
  imageClosing = $state(false)

  /** 同期しているあいだ。終わるまで位置の保存を待ち、ほかの端末で開いた新しい位置を上書きしないようにする */
  syncing = false
  /** 同期が終わり、ほかの端末での変更をまだ受け取っていない */
  late = $state(false)
  /** 待っている位置の保存。moved は、めくって動いたとき */
  #waiting: 'same' | 'moved' | null = null
  /** ほかの端末の位置に移るかを聞いているあいだ */
  #asking = false
  /** 「移動する」で移るページと、そこで覚える位置 */
  #adopt: { page: number; location: Location } | null = null
  /** このパソコンで、最後に位置を覚えた時刻 */
  #savedAt = 0
  /** 本を閉じ、位置を覚え終えたとき */
  onclosed: (() => void) | null = null

  #frame: HTMLIFrameElement | null = null
  #opened: Promise<Opened> | null = null
  /** 本文に渡してある見た目。まだ始めていなければ空 */
  #applied = ''
  #fromStart = false
  #noteOpen = false
  /** 文字を選んでいるか */
  #selecting = false
  /** 次に付けるハイライトは、前に選んだ種類と色で始める */
  #lastMark: Pick<Mark, 'style' | 'color'> = { style: 'marker', color: 'yellow' }
  /** 最後に覚えた位置 */
  #stored: Location | null = null
  #calls = new Map<number, (result: unknown) => void>()
  #seq = 0
  #turnedAt = 0
  #wheeledAt = 0

  open(id: string, fromStart = false) {
    if (this.id || !shelf.books.some((b) => b.id === id)) return
    this.#last = shelf.books.find((b) => b.id === id)
    this.#waiting = this.#adopt = this.#stored = null
    this.#asking = this.late = false
    this.#savedAt = 0
    this.loading = true
    this.shown = false
    this.#applied = ''
    this.progress = 0
    this.error = ''
    this.bar = this.#noteOpen = this.#selecting = false
    this.panel = null
    this.#clearSearch()
    this.image = null
    this.tab = 'toc'
    this.page = 0
    this.total = 1
    this.toc = null
    this.bookmarks = this.marks = this.before = this.after = []
    this.bookmarkPages = this.markPages = new Map()
    this.#fromStart = fromStart
    this.#calls.clear()
    this.#opened = api.openBook(id)
    this.#opened.catch(() => {}) // 知らせるのは start で
    this.id = id
  }

  async close() {
    const id = this.id!
    const saved = this.flush()
    this.id = this.#frame = null
    await saved
    api.closeBook(id)
    await shelf.refresh()
    this.onclosed?.()
  }

  /** 同期を待っていた位置を、待たずに覚える（本や窓を閉じるとき）。開いただけで動いていなければ、何もしない */
  async flush() {
    if (this.#waiting !== 'moved') return
    this.#waiting = null
    await this.#store()
  }

  /** iframe を読み込み終えたら、本を渡して組み立てを始める */
  async start(frame: HTMLIFrameElement) {
    this.#frame = frame
    frame.focus()
    try {
      const b = await this.#opened!
      if (this.#frame !== frame) return
      this.#stored = b.location
      this.#savedAt = b.lastReadAt
      this.bookmarks = b.bookmarks
      this.marks = b.marks
      const settings = this.#settings
      this.#applied = JSON.stringify(settings)
      this.#call('setSelectable', true)
      this.#call('start', {
        base: `${READER_ORIGIN}/book/${b.token}/`,
        spine: b.spine.map(encodePath),
        nav: b.nav && encodePath(b.nav),
        ncx: b.ncx && encodePath(b.ncx),
        title: b.title,
        lang: b.language || 'ja',
        settings,
        imageSizes: b.imageSizes,
        location: this.#fromStart ? null : b.location,
      })
    } catch (e) {
      if (this.#frame === frame) this.#fail(e)
    }
  }

  /** 表示設定を、本文（reader.js）に渡す形にしたもの */
  #settings = $derived.by(() => {
    const s = this.look
    const font = prefs.fontOf(s.fontId)
    const edge = HEADER_SPACE + MARGINS[s.marginV]
    return {
      vertical: this.vertical,
      fontUrl: font.url,
      generic: font.generic,
      fontScale: s.fontScale,
      lineHeight: LINE_HEIGHTS[s.lineSpacing],
      mt: edge + HEADER_GAP,
      mb: edge,
      ms: MARGINS[s.marginH],
      insetTop: 0,
      bg: this.theme.bg,
      fg: this.theme.fg,
      showHeader: s.showHeader,
      showChapterLeft: s.showChapterLeft,
      spread: s.spread,
    }
  })

  /** 設定が変わったら、本文を組み直す。画面の $effect から呼ぶ */
  apply() {
    const settings = this.#settings
    const json = JSON.stringify(settings)
    if (!this.#applied || json === this.#applied) return
    // 紙と字の色だけの変更は組み直さないので、読み込み中にしない
    const rest = (text: string) => JSON.stringify({ ...JSON.parse(text), bg: 0, fg: 0 })
    const colorsOnly = rest(json) === rest(this.#applied)
    this.#applied = json
    untrack(() => {
      if (this.error) return
      if (!colorsOnly) {
        this.progress = 0.3
        this.loading = true
      }
      this.#call('update', settings)
    })
  }

  #fail(e: unknown) {
    console.error('reader', e)
    this.error = '本を表示できませんでした'
    this.loading = false
  }

  /** reader.js の gh.<fn> を呼ぶ */
  #call(fn: string, ...args: unknown[]) {
    return new Promise<unknown>((resolve) => {
      const id = ++this.#seq
      this.#calls.set(id, resolve)
      this.#frame?.contentWindow?.postMessage({ gh: 'call', id, fn, args }, READER_ORIGIN)
    })
  }

  message(m: MessageEvent) {
    if (!this.#frame || m.source !== this.#frame.contentWindow || m.origin !== READER_ORIGIN) return
    const d = m.data
    if (d.gh === 'key') this.key(d.key, d.repeat)
    else if (d.gh === 'wheel') this.wheel(d.dy)
    else if (d.gh === 'menu') this.#openMenu(d)
    else if (d.gh === 'find') this.openSearch()
    else if (d.gh === 'side') this.side(d.back)
    else if (d.gh === 'event') this.#event(d.ev, JSON.parse(d.data))
    else if (d.gh === 'reply') {
      if (d.error) console.error('reader', d.error)
      this.#calls.get(d.id)?.(d.result)
      this.#calls.delete(d.id)
    }
  }

  #event(name: string, o: any) {
    switch (name) {
      case 'progress':
        this.progress = Math.max(this.progress, o.p)
        break
      case 'layout':
        this.#took(o)
        this.loading = false
        this.shown = true
        this.#saveAfterLayout(o.loc)
        this.#findBookmarks()
        this.#findMarks()
        this.#findHits()
        break
      case 'toc':
        this.toc = o.toc.filter((e: TocEntry) => e.label.trim())
        break
      case 'jump':
        this.#remember()
        break
      case 'page':
        this.#took(o)
        this.#save(this.#adopt && this.#seen(this.#adopt.page) ? this.#adopt.location : o.loc)
        this.#adopt = null
        break
      case 'tap':
        this.#tap(o.x, o.mark)
        break
      case 'external':
        api.openLink(o.url)
        break
      case 'image':
        // バーやパネルを出しているあいだは、拡大しない
        if (this.bar || this.searching || !o.src.startsWith(`${READER_ORIGIN}/book/`)) break
        this.imageClosing = false
        this.image = o
        break
      case 'selection':
        this.#selecting = o.active
        // 選びやすいように、上下のバーを隠す
        if (o.active) this.hide()
        break
      case 'note':
        this.#noteOpen = o.open
        if (o.open) this.hide()
        break
      case 'error':
        this.#fail(o.msg)
        break
      case 'log':
        if (!/^T /.test(o.msg)) console.warn('reader', o.msg)
    }
  }

  #took(o: { page: number; total: number; spread: boolean }) {
    this.page = o.page
    this.total = o.total
    this.spread = o.spread
  }

  /** 見えている最後のページ（見開きでは2ページ目） */
  last = $derived(this.spread ? Math.min(this.page + 1, this.total - 1) : this.page)

  #seen = (page = -1) => page >= this.page && page <= this.last

  async #pagesOf(locations: Location[]) {
    return ((await this.#call('pagesOf', locations)) ?? []) as number[]
  }

  // ---- 読んでいる位置 ----

  #save(location: Location) {
    const moved = !same(location, this.#stored)
    this.#stored = location
    if (this.#asking) return
    if (this.syncing || this.late) return void (this.#waiting = moved || this.#waiting === 'moved' ? 'moved' : 'same')
    this.#waiting = null
    this.#store()
  }

  async #store() {
    const id = this.id!
    try {
      const at = await api.savePosition(id, this.#stored!, (this.last + 1) / this.total)
      if (this.id === id) this.#savedAt = Math.max(this.#savedAt, at)
    } catch (e) {
      shelf.say(String(e), 4000)
    }
  }

  /** 同期が終わったあと、ほかの端末での変更を受け取る。組み立てているあいだと、何かを聞いているあいだは待つ */
  async receive() {
    const id = this.id
    if (!id || !this.late || this.loading || this.syncing || shelf.dialog) return
    this.late = false
    const now = await api.reading(id).catch(() => null)
    if (this.id !== id) return
    if (now && JSON.stringify(now.bookmarks) !== JSON.stringify(this.bookmarks)) {
      this.bookmarks = now.bookmarks
      this.#findBookmarks()
    }
    if (now && JSON.stringify(now.marks) !== JSON.stringify(this.marks)) {
      this.marks = now.marks
      this.#findMarks()
    }
    if (now?.location && (await this.#ask(now.location, now.lastReadAt))) return
    if (this.id === id && this.#waiting) this.#save(this.#stored!)
  }

  /** ほかの端末であとから開いた位置が、今見えていなければ、そこへ移るかを聞く。聞いたら true */
  async #ask(location: Location, at: number) {
    if (at <= this.#savedAt || same(location, this.#stored)) return false
    const id = this.id
    const [page] = await this.#pagesOf([location])
    // 調べているあいだに閉じたか、組み直しが始まったか、めくって新しい位置を覚えたとき
    if (this.id !== id || at <= this.#savedAt || shelf.dialog) return false
    if (page === undefined || page < 0 || this.#seen(page)) {
      this.#savedAt = at
      return false
    }
    this.#asking = true
    this.#waiting = null
    shelf.dialog = {
      kind: 'position',
      title: '最新の読書位置',
      page,
      answer: (move) => {
        this.#asking = false
        if (this.id !== id) return
        // 移らないときは、今の位置を新しい位置として覚え直す
        if (!move) return this.#save(this.#stored!)
        this.#adopt = { page, location }
        this.jump(page)
      },
    }
    return true
  }

  /**
   * 開いたときや、窓の大きさを変えて組み直したとき。覚えていた位置が今見えていれば、その位置のまま覚えておく。
   * ページの始めに置き換えると、文字組みの違うほかの端末では前のページに当たることがあるため
   */
  async #saveAfterLayout(location: Location) {
    const stored = this.#stored
    if (!stored) return this.#save(location)
    const [page] = await this.#pagesOf([stored])
    // 待っているあいだにめくっていたら、もう新しい位置を覚えてある
    if (this.#stored === stored && this.id) this.#save(this.#seen(page) ? stored : location)
  }

  // ---- しおり ----

  /** しおりが今の組み方で何ページ目かを調べ、ページの上の印も合わせる */
  async #findBookmarks() {
    const all = this.bookmarks
    const locations = all.map((b) => b.location)
    this.#call('setMarks', locations)
    const pages = await this.#pagesOf(locations)
    if (this.bookmarks === all) this.bookmarkPages = new Map(all.map((b, i) => [b.id, pages[i] ?? -1]))
  }

  /** 今見えているページのしおり */
  here = $derived(this.bookmarks.filter((b) => this.#seen(this.bookmarkPages.get(b.id))))

  /** 見えているページにしおりがあれば外し、なければ挟む */
  async toggleBookmark() {
    if (this.loading) return
    if (this.here.length) return this.removeBookmarks(this.here.map((b) => b.id))
    const { loc, text } = (await this.#call('snippet')) as { loc: Location; text: string }
    this.#changeBookmarks((id) => api.addBookmark(id, loc, text))
  }

  removeBookmarks(ids: string[]) {
    this.#changeBookmarks((id) => api.removeBookmarks(id, ids))
  }

  #changeBookmarks(change: (id: string) => Promise<Bookmark[]>) {
    return this.#change(change, (all) => {
      this.bookmarks = all
      this.#findBookmarks()
    })
  }

  /** 開いている本の書き込みを変えて、変わったあとの一覧を受け取る */
  async #change<T>(change: (id: string) => Promise<T>, took: (all: T) => void) {
    const id = this.id
    if (!id) return
    try {
      const all = await change(id)
      if (this.id === id) took(all)
    } catch (e) {
      shelf.say(String(e), 4000)
    }
  }

  // ---- 文字の選択とハイライト ----

  /** 右クリック：文字を選んでいればそのメニュー、ハイライトの上ならそれを直すメニュー */
  #openMenu({ x, y, selection, mark }: { x: number; y: number; selection: Pick<Mark, 'start' | 'end' | 'text'> | null; mark: string | null }) {
    if (this.loading || this.error || this.#noteOpen) return
    const at = this.marks.find((m) => m.id === mark)
    if (!selection) {
      if (at) shelf.menu = { x, y, items: [{ label: 'ハイライトを直す', run: () => this.editMark(at) }] }
      return
    }
    const text = selection.text.trim()
    const act = (run: () => void) => () => {
      this.#call('clearSelection')
      run()
    }
    shelf.menu = {
      x,
      y,
      items: [
        {
          label: 'ハイライト',
          run: act(() => {
            const mark = { id: '', ...selection, text, ...this.#lastMark, note: '', createdAt: 0, updatedAt: 0 }
            shelf.dialog = { kind: 'mark', title: 'ハイライトを付ける', mark }
          }),
        },
        { label: 'コピー', run: act(() => navigator.clipboard.writeText(text).catch((e) => shelf.say(String(e), 4000))) },
        { label: '本文検索', run: act(() => this.openSearch(text)) },
        { label: 'Web検索', run: act(() => api.webSearch(text)) },
      ],
    }
  }

  editMark(mark: Mark) {
    shelf.dialog = { kind: 'mark', title: 'ハイライトを直す', mark }
  }

  saveMark(mark: Mark) {
    this.#lastMark = { style: mark.style, color: mark.color }
    this.#changeMarks((id) => api.saveMark(id, mark))
  }

  deleteMark(mark: string) {
    this.#changeMarks((id) => api.deleteMark(id, mark))
  }

  #changeMarks(change: (id: string) => Promise<Mark[]>) {
    return this.#change(change, (all) => {
      this.marks = all
      this.#findMarks()
    })
  }

  /** ハイライトを本文に塗り、今の組み方で何ページ目かを調べる */
  async #findMarks() {
    const all = this.marks
    this.#call('setTextMarks', all)
    const pages = await this.#pagesOf(all.map((m) => m.start))
    if (this.marks === all) this.markPages = new Map(all.map((m, i) => [m.id, pages[i] ?? -1]))
  }

  // ---- 本の中の検索 ----

  /** 検索のパネルを出す。word があれば、すぐに探す */
  openSearch(word = '') {
    if (this.loading || this.error || this.image) return
    if (this.#noteOpen) this.#call('closeNote')
    this.hide()
    this.searching = true
    if (word) this.search(word)
  }

  async search(word: string) {
    this.#clearSearch()
    this.searching = true
    this.query = word
    if (!word) return void this.#paintHits()
    const hits = (await this.#call('search', word)) as Hit[]
    if (this.query !== word || !this.searching) return
    this.hits = hits
    this.searched = true
    this.#paintHits()
  }

  /** 結果を選んで本文へ移る。そのあとは、前と次の結果へ移るバーを出す */
  openHit(index: number) {
    this.searching = false
    this.hit = index
    this.#paintHits()
    this.jump(this.hits[index].page)
  }

  stepHit(d: 1 | -1) {
    const to = this.hits[this.hit + d]
    if (!to || this.loading) return
    this.hit += d
    this.#paintHits()
    if (!this.#seen(to.page)) this.#call('goTo', to.page)
  }

  /** パネルを閉じる。結果を選んでいれば、その続きに戻る */
  leaveSearch() {
    if (this.hit < 0) this.endSearch()
    this.searching = false
  }

  endSearch() {
    this.#clearSearch()
    this.#paintHits()
  }

  #clearSearch() {
    this.searching = this.searched = false
    this.query = ''
    this.hits = []
    this.hit = -1
  }

  #paintHits() {
    this.#call('setSearch', this.hits.map(({ spine, offset, len }) => ({ spine, offset, len })), this.hit)
  }

  /** 組み直したあと、結果が何ページ目かを調べ直す */
  async #findHits() {
    const all = this.hits
    if (!all.length) return
    const pages = await this.#pagesOf(all.map(({ spine, offset }) => ({ spine, offset })))
    if (this.hits === all) this.hits = all.map((h, i) => ({ ...h, page: pages[i] ?? -1 }))
  }

  // ---- ページジャンプ ----

  /** 目次・しおり・スライダーからの移動。前の位置に戻れるようにする */
  jump(page: number) {
    if (this.loading || this.error || page < 0) return
    if (!this.#seen(page)) this.#remember()
    this.#call('goTo', page)
  }

  #remember() {
    if (this.#stored) this.before = [...this.before, this.#stored]
    this.after = []
  }

  goBack() {
    this.#retrace(this.before, (here) => {
      this.before = this.before.slice(0, -1)
      this.after = [...this.after, here]
    })
  }

  goForward() {
    this.#retrace(this.after, (here) => {
      this.after = this.after.slice(0, -1)
      this.before = [...this.before, here]
    })
  }

  async #retrace(from: Location[], move: (here: Location) => void) {
    const to = from.at(-1)
    if (!to || !this.#stored || this.loading) return
    move(this.#stored)
    const [page] = await this.#pagesOf([to])
    this.#call('goTo', page)
  }

  // ---- 操作 ----

  /** 上下のバーとパネルを隠す */
  hide() {
    this.bar = false
    this.panel = null
  }

  turn(d: 1 | -1) {
    if (this.loading || this.error) return
    if (this.#noteOpen) return void this.#call('closeNote')
    if (this.panel) return
    if (this.#selecting) this.#call('clearSelection')
    this.bar = false
    const target = this.page + d * (this.spread ? 2 : 1)
    if (target < 0 || target >= this.total) return
    // 知らせが届く前に次を押しても、その次のページへ進めるように、先に覚えておく
    this.page = target
    this.#turnedAt = performance.now()
    this.#call('turn', target, this.vertical ? d : -d, prefs.now.pageTurn === 'fade')
  }

  /** 挿絵を元の位置へ縮めて、読書に戻る */
  closeImage() {
    this.imageClosing = true
  }

  /** マウスの横のボタン。目次や検索から移る前のページに戻る・進む */
  side(back: boolean) {
    if (this.image) return back ? this.closeImage() : undefined
    if (this.searching || this.error || shelf.menu || shelf.dialog) return
    if (this.#selecting) this.#call('clearSelection')
    if (back) this.goBack()
    else this.goForward()
  }

  key(key: string, repeat = false) {
    if (this.image) return key === 'Escape' ? this.closeImage() : undefined
    // 検索のパネルの中では、字を打つのに使う
    if (this.searching) return key === 'Escape' ? this.leaveSearch() : undefined
    const forward = this.vertical ? 1 : -1
    // 押しっぱなしのときは、動き終わってから次をめくる
    if (repeat && performance.now() - this.#turnedAt < TURN_MS) return
    switch (key) {
      case 'ArrowLeft':
        return this.turn(forward)
      case 'ArrowRight':
        return this.turn(-forward as 1 | -1)
      case 'ArrowDown':
      case 'PageDown':
      case ' ':
        return this.turn(1)
      case 'ArrowUp':
      case 'PageUp':
        return this.turn(-1)
      case 'Home':
      case 'End':
        if (this.panel || this.#noteOpen) return
        this.bar = false
        return this.jump(key === 'Home' ? 0 : this.total - 1)
      case 'Escape':
        if (repeat) return
        if (this.#noteOpen) this.#call('closeNote')
        else if (this.#selecting) this.#call('clearSelection')
        else if (this.panel) this.panel = null
        else if (this.hit >= 0) this.endSearch()
        else if (this.bar || this.error) this.close()
        else this.bar = true
    }
  }

  wheel(dy: number) {
    if (this.image) return
    const now = performance.now()
    if (now - this.#wheeledAt < WHEEL_MS || Math.abs(dy) < 4) return
    this.#wheeledAt = now
    this.turn(dy > 0 ? 1 : -1)
  }

  /** 窓の左右の3割と真ん中で、割り当てた動きをする。x は窓の幅に対する割合。mark は、押した所のハイライト */
  #tap(x: number, mark: string | null) {
    const at = this.bar && !this.panel && this.marks.find((m) => m.id === mark)
    if (at) this.editMark(at)
    else if (this.bar) this.hide()
    else {
      const click = (this.vertical ? prefs.now.clickVertical : prefs.now.clickHorizontal)[x < 0.3 ? 0 : x > 0.7 ? 2 : 1]
      if (click === 'menu') this.bar = true
      else if (click !== 'none') this.turn(click === 'next' ? 1 : -1)
    }
  }
}

const same = (a: Location, b: Location | null) => a.spine === b?.spine && a.offset === b.offset

/** ZIP の中のパスを、アドレスに使える形にする */
const encodePath = (path: string) => path.split('/').map(encodeURIComponent).join('/')

export const reader = new Reader()
