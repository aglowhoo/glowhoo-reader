// 名前の並べ方。スマホ版の NaturalOrderTest と同じ場合（本の名前は架空のもの）
import assert from 'node:assert/strict'
import { test } from 'node:test'
import { compareNames } from '../src/lib/naturalOrder.ts'

const cases = {
  '数字のない1巻が、数字の付いた巻より前': ['白砂のアトラス -序章-', '白砂のアトラス2 -夏の灯台-', '白砂のアトラス3 -霧の港町-', '白砂のアトラス10 -番外-'],
  '名前だけの本が、数字の付いた本より前': ['aaa', 'aaa2', 'aaa10'],
  '数字は数として比べる。全角の数字も同じ': ['巻1', '巻２', '巻10', '巻１１'],
  '記号は数字より前、数字は文字より前': ['本 上', '本(下)', '本2', '本あ'],
  '短いほうが前': ['abc', 'abc x', 'abcd'],
  '記号のあとの空白は、記号のあとの数字より前': ['ハミングバード！ DLC', 'ハミングバード！ DLC2', 'ハミングバード！ 小鳥遊ミオと春休みの約束', 'ハミングバード！2 天野ユキと週末の約束', 'ハミングバード！10 天野ユキと週末の大掃除'],
  'ハイフンは無いものとして比べる': ['ab', 'a-b', 'abcd', 'abc-x'],
  'ハイフンをはさんだ数字は、別の数字として比べる': ['巻1-2', '巻1-10', '巻2', '巻12'],
  '先頭の0は、同じ数なら多いほうが前': ['巻01', '巻1', '巻2'],
  '英字、かな、漢字の順。大文字・小文字は区別しない': ['Abc', 'abd', 'あお', 'カメ', '亜麻', '海'],
}
for (const [name, expected] of Object.entries(cases)) {
  test(name, () => {
    assert.deepEqual([...expected].reverse().sort(compareNames), expected)
    assert.deepEqual([...expected.slice(2), ...expected.slice(0, 2)].sort(compareNames), expected)
  })
}
