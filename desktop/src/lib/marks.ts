import type { Mark } from './api'

/** ハイライトの色。fill は一覧と見本の塗り、line は紙の上の下線（本文の塗りは reader.js） */
export const MARK_COLORS = [
  { id: 'yellow', label: '黄', fill: '#ffd84d', line: '#d9a400' },
  { id: 'pink', label: '桃', fill: '#ff8fb4', line: '#e0457b' },
  { id: 'blue', label: '青', fill: '#86bdff', line: '#2f7fe0' },
  { id: 'green', label: '緑', fill: '#94dca0', line: '#2e9e4f' },
]

export const colorOf = (m: Pick<Mark, 'color'>) => MARK_COLORS.find((c) => c.id === m.color) ?? MARK_COLORS[0]
