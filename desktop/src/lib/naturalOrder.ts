/**
 * パソコン（エクスプローラー）に近い名前の並べ方。スマホ版の `data/NaturalOrder.kt` と同じ決まり：
 * 名前を「記号（空白を含む。1文字ずつ）」「数字の続き」「文字の続き」に分けて前から比べ、種類が違うときは 記号 → 数字 → 文字 の順。
 * 数字は数として比べ、全角の数字も同じに扱う。文字どうしは 英字 → かな → 漢字 の順で、大文字・小文字は区別しない。
 * ハイフンの仲間は、Windows と同じく無いものとして比べる
 */
const SYMBOL = 0
const NUMBER = 1
const TEXT = 2
type Part = { text: string; kind: number }

/** Windows が飛ばす文字：ハイフン（半角・全角・U+2010）、マイナス、波ダッシュ、アポストロフィ */
const IGNORED = "-\uFF0D\u2010\u2212\u301C'"
const letters = new Intl.Collator('ja', { sensitivity: 'accent' })

function parts(name: string): Part[] {
  const out: Part[] = []
  let joined = false
  for (const ch of name) {
    if (IGNORED.includes(ch)) {
      // 「1-2」が「12」にならないよう、数字の続きはここで切る
      if (out.at(-1)?.kind === NUMBER) joined = false
      continue
    }
    const digit = /[０-９]/.test(ch) ? String.fromCharCode(ch.charCodeAt(0) - 0xfee0) : ch
    const kind = /[0-9]/.test(digit) ? NUMBER : /[\p{L}\p{M}]/u.test(ch) ? TEXT : SYMBOL
    const last = out.at(-1)
    if (joined && last && last.kind === kind && kind !== SYMBOL) last.text += digit
    else out.push({ text: digit, kind })
    joined = true
  }
  return out
}

/** 桁がどれだけ多くても比べられるように、文字のまま比べる */
function compareNumbers(x: string, y: string) {
  const a = x.replace(/^0+/, '')
  const b = y.replace(/^0+/, '')
  if (a.length !== b.length) return a.length - b.length
  // 同じ数なら、先頭の 0 が多いほうを先に
  return a === b ? y.length - x.length : a < b ? -1 : 1
}

export function compareNames(a: string, b: string): number {
  const pa = parts(a)
  const pb = parts(b)
  for (let i = 0; i < Math.min(pa.length, pb.length); i++) {
    const [x, y] = [pa[i], pb[i]]
    const c = x.kind !== y.kind ? x.kind - y.kind : x.kind === NUMBER ? compareNumbers(x.text, y.text) : letters.compare(x.text, y.text)
    if (c) return c
  }
  // 見た目では同じ並びになるときは、短いほう（ハイフンのないほう）を先に
  return pa.length - pb.length || a.length - b.length || (a < b ? -1 : a > b ? 1 : 0)
}
