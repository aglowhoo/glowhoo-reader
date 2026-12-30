import { MediaQuery } from 'svelte/reactivity'
import { api, READER_ORIGIN, type Book, type BookLook, type FontFile } from './api'
import { shelf } from './shelf.svelte'

/** 本ごとに覚えられる見た目。id と名前はスマホ版の LookKey と同じ */
export const LOOK_KEYS = {
  fontScale: { label: '文字サイズ', fields: ['fontScale'] },
  lineSpacing: { label: '行間', fields: ['lineSpacing'] },
  margin: { label: '上下余白・左右余白', fields: ['marginV', 'marginH'] },
  font: { label: 'フォント', fields: ['fontId'] },
  theme: { label: 'テーマ（背景色）', fields: ['theme'] },
} as const satisfies Record<string, { label: string; fields: (keyof BookLook)[] }>
export type LookKey = keyof typeof LOOK_KEYS

export const THEMES = [
  { id: 'original', label: 'オリジナル', bg: '#FFFFFF', fg: '#111111' },
  { id: 'sepia', label: 'セピア', bg: '#FBF6E6', fg: '#2B2118' },
  { id: 'low', label: '低コントラスト', bg: '#D5D5D2', fg: '#4A4A48' },
  { id: 'eink', label: 'E ink', bg: '#CBD0C9', fg: '#121411' },
  { id: 'invert', label: '反転', bg: '#000000', fg: '#D8D8D8' },
]
export const themeOf = (id: string) => THEMES.find((t) => t.id === id) ?? THEMES[1]

/** 窓を左・中央・右に分けて、クリックしたときの動き。並びと名前はスマホ版の TapAction と同じ */
export const CLICKS = { next: '次へ', prev: '前へ', menu: 'メニュー', none: 'なし' }
export type Click = keyof typeof CLICKS

// はじめの設定はスマホ版の ReaderSettings と同じ
const DEFAULTS = {
  fontId: 'mincho',
  /** 文字サイズ（％） */
  fontScale: 100,
  /** 行間・上下余白・左右余白 0:小 1:標準 2:大 */
  lineSpacing: 1,
  marginV: 1,
  marginH: 1,
  theme: 'sepia',
  /** Windows がダークモードのあいだは、nightTheme で読む */
  autoNight: false,
  /** 夜のテーマ。全部の本で共通 */
  nightTheme: 'invert',
  showHeader: true,
  showChapterLeft: false,
  spread: true,
  pageTurn: 'slide' as 'slide' | 'fade',
  /** 窓の左・中央・右をクリックしたときの動き（縦書きの本と横書きの本） */
  clickVertical: ['next', 'menu', 'prev'] as Click[],
  clickHorizontal: ['prev', 'menu', 'next'] as Click[],
  /** 本ごとに覚える見た目 */
  perBook: ['fontScale', 'lineSpacing', 'margin'] as LookKey[],
  /** 本棚で本を押したら、詳細を出さずにすぐ開く */
  tapOpensBook: false,
  /** 読み終えた本の表紙に「読了」の帯を巻く */
  showFinished: false,
  /** 起動したときに、最後に読んでいた本を開く */
  startWithLastBook: false,
  /** アプリの色。本文の色は読書テーマ（theme）で決める */
  appTheme: 'dark' as 'light' | 'dark' | 'system',
}
export type Settings = typeof DEFAULTS

export type FontChoice = { id: string; label: string; note: string; url: string; generic: 'serif' | 'sans-serif'; file?: string }

const BUILT_IN: FontChoice[] = [
  { id: 'mincho', label: 'しっぽり明朝', note: '明朝（足りない字は Noto Serif JP）', url: `${READER_ORIGIN}/fonts/asset/ShipporiMincho-Regular.ttf`, generic: 'serif' },
  { id: 'gothic', label: 'Zen Kaku Gothic New', note: 'ゴシック（足りない字は Noto Sans JP）', url: `${READER_ORIGIN}/fonts/asset/ZenKakuGothicNew-Regular.ttf`, generic: 'sans-serif' },
]

const dark = new MediaQuery('(prefers-color-scheme: dark)')

/** 設定と、フォントの一覧。スマホ版の SettingsStore・Look・FontStore の役目 */
class Prefs {
  /** 共通の設定。本ごとの見た目は Book.look */
  now = $state.raw<Settings>(DEFAULTS)
  version = $state('')
  #files = $state.raw<FontFile[]>([])

  custom = $derived(
    this.#files.map(
      ({ name, stamp }): FontChoice => ({
        id: `custom:${name}`,
        label: name.replace(/\.[^.]+$/, ''),
        note: '読み込んだフォント',
        url: `${READER_ORIGIN}/fonts/user/${encodeURIComponent(name)}?v=${stamp}`,
        generic: 'serif',
        file: name,
      }),
    ),
  )
  fonts = $derived([...BUILT_IN, ...this.custom])
  /** 今が夜のテーマで読む時間帯か */
  night = $derived(this.now.autoNight && dark.current)
  /** アプリの色がライトか */
  light = $derived(this.now.appTheme === 'light' || (this.now.appTheme === 'system' && !dark.current))

  fontOf = (id: string) => this.fonts.find((f) => f.id === id) ?? BUILT_IN[0]

  async load() {
    try {
      const { settings, fonts, version } = await api.prefs()
      this.now = { ...DEFAULTS, ...settings }
      this.#files = fonts
      this.version = version
    } catch (e) {
      shelf.say(String(e), 4000)
    }
  }

  /** クリックの割り当てを、はじめの形に戻す */
  resetClicks(key: 'clickVertical' | 'clickHorizontal') {
    this.update({ [key]: DEFAULTS[key] })
  }

  update(change: Partial<Settings>) {
    this.now = { ...this.now, ...change }
    api.saveSettings(this.now).catch((e) => shelf.say(String(e), 4000))
  }

  // ---- 本ごとの見た目 ----

  /** その本で使う設定。本ごとに覚える項目は、その本の値があればそれを使う */
  forBook(look: BookLook): Settings {
    const s: Record<string, unknown> = { ...this.now }
    for (const f of this.now.perBook.flatMap((k) => LOOK_KEYS[k].fields)) if (look[f] !== undefined) s[f] = look[f]
    return s as Settings
  }

  /** その本が、keys のどれかについて「この本だけの設定」を持っているか */
  hasOwn = (look: BookLook, keys: LookKey[]) => this.#own(keys).some((f) => look[f] !== undefined)

  #own = (keys: LookKey[]) => keys.filter((k) => this.now.perBook.includes(k)).flatMap((k): (keyof BookLook)[] => [...LOOK_KEYS[k].fields])

  /** 見た目を変える。本ごとに覚える項目ならその本だけを、そうでなければ共通の設定を変える */
  change(book: Book, key: LookKey, change: BookLook) {
    if (!this.now.perBook.includes(key)) return this.update(change as Partial<Settings>)
    const now = this.forBook(book.look)
    const own = Object.fromEntries(LOOK_KEYS[key].fields.map((f) => [f, change[f as keyof BookLook] ?? now[f]]))
    shelf.setLook(book, { ...book.look, ...own })
  }

  /** この本だけの設定を消して、共通の設定で読むようにする */
  resetToCommon(book: Book, keys: LookKey[]) {
    const fields: string[] = keys.flatMap((k) => [...LOOK_KEYS[k].fields])
    shelf.setLook(book, Object.fromEntries(Object.entries(book.look).filter(([f]) => !fields.includes(f))))
  }

  /** この本の今の見た目を、ほかの本でも使う共通の設定にする */
  makeCommon(book: Book, keys: LookKey[]) {
    const now = this.forBook(book.look)
    this.update(Object.fromEntries(this.#own(keys).map((f) => [f, now[f]])))
    this.resetToCommon(book, keys)
  }

  // ---- フォント ----

  /** ファイルを選んで読み込む。やめたか、読み込めなければ undefined */
  async addFont() {
    try {
      const added = await api.addFont()
      if (!added) return
      this.#files = added.fonts
      return this.fontOf(`custom:${added.name}`)
    } catch (e) {
      shelf.say(String(e), 4000)
    }
  }

  async deleteFont(font: FontChoice) {
    this.#files = await api.deleteFont(font.file!)
    if (this.now.fontId === font.id) this.update({ fontId: DEFAULTS.fontId })
  }
}

const families = new Map<string, string>()

/** フォントの見本を、そのフォントで出すための名前 */
export function familyOf(font: FontChoice) {
  let name = families.get(font.url)
  if (!name) {
    name = `sample-${families.size}`
    families.set(font.url, name)
    document.fonts.add(new FontFace(name, `url("${font.url}")`))
  }
  return `${name}, ${font.generic}`
}

export const prefs = new Prefs()
