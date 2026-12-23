/// <reference lib="webworker" />
// 本棚の木目を、乱数から絵として作る。スマホ版の shelf/Wood.kt と同じ作り方

type Kind = [base: number, dark: number, light: number, seed: number, ring: number, warp: number]

/** 奥の壁の木目 10 種類。番号は本棚ごとの wood */
const WALLS: Kind[] = [
  [0x5a311c, 0x3a1d0f, 0x7a4528, 1.3, 9, 260],
  [0x55301d, 0x361c10, 0x774429, 2.9, 8, 260],
  [0x5e3420, 0x3c1f11, 0x80492c, 5.1, 11, 260],
  [0x4f2b19, 0x31190d, 0x6e3d24, 7.7, 9, 240],
  [0x603722, 0x3e2213, 0x834d2f, 9.4, 10, 280],
  [0x58321e, 0x381e10, 0x7c482b, 12.2, 9, 300],
  [0x5b2f1a, 0x3a1a0c, 0x7d4226, 14.8, 9, 250],
  [0x53301e, 0x341c10, 0x744430, 17.3, 7, 260],
  [0x5d3521, 0x3b2012, 0x7f4a2e, 19.9, 10, 220],
  [0x4c2a1a, 0x2f180d, 0x6a3b25, 23.6, 9, 270],
]
const plank = (i: number): Kind => [0x7e4f2e, 0x4a2814, 0xa06b42, 4.7 + i * 3.1, 9, 260]

const GRAIN = 0.6
const PORES = 0.5

let seed = 20261205
const noise = Float32Array.from({ length: 65536 }, () => (seed = (seed * 16807) % 2147483647) / 2147483647)

function value(x: number, y: number) {
  const xi = Math.floor(x)
  const yi = Math.floor(y)
  const xf = x - xi
  const yf = y - yi
  const u = xf * xf * (3 - 2 * xf)
  const w = yf * yf * (3 - 2 * yf)
  const g = (i: number, j: number) => noise[((j & 255) << 8) | (i & 255)]
  const a = g(xi, yi)
  const b = g(xi + 1, yi)
  const c = g(xi, yi + 1)
  const d = g(xi + 1, yi + 1)
  return a + (b - a) * u + (c - a) * w + (a - b - c + d) * u * w
}

function fbm(x: number, y: number, octaves = 5) {
  let t = 0
  for (let i = 0, a = 0.5, f = 1; i < octaves; i++, a /= 2, f *= 2) t += a * value(x * f, y * f)
  return t
}

function paint(w: number, h: number, horizontal: boolean, [base, dark, light, seed, ring, warpLength]: Kind, zoom = 1) {
  const canvas = new OffscreenCanvas(w, h)
  const cx = canvas.getContext('2d')!
  const image = cx.createImageData(w, h)
  const rgb = (n: number) => [(n >> 16) & 255, (n >> 8) & 255, n & 255]
  const [B, D, L] = [rgb(base), rgb(dark), rgb(light)]
  for (let j = 0; j < h; j++) {
    for (let i = 0; i < w; i++) {
      // u は木目の流れる向き、v はそれと直角の向き
      const u = (horizontal ? i : j) * zoom
      const v = (horizontal ? j : i) * zoom
      const warp = fbm(u / warpLength + seed, v / 40) * 3.2
      const fine = fbm(u / 18 + seed * 3, v / 2.2, 4)
      const t = (0.5 + 0.5 * Math.sin(v / ring + warp * 6)) ** 1.6
      const toDark = (1 - t) * 0.55 * GRAIN + (fine - 0.5) * 0.35 * GRAIN
      const toLight = Math.max(0, t - 0.75) * 1.2 * GRAIN
      const pore = value(u / 6 + seed * 9, v / 0.9) > 1 - 0.07 * PORES
      const at = (j * w + i) * 4
      for (let n = 0; n < 3; n++) {
        let c = B[n] + (D[n] - B[n]) * toDark
        c += (L[n] - c) * toLight
        if (pore) c += (D[n] - c) * 0.55
        image.data[at + n] = c
      }
      image.data[at + 3] = 255
    }
  }
  cx.putImageData(image, 0, 0)
  return canvas.convertToBlob()
}

/** key は "wall-番号" / "chip-番号" / "plank-番号" */
onmessage = async ({ data: key }: MessageEvent<string>) => {
  const [what, n] = key.split('-')
  const i = Number(n)
  const blob = await (what === 'wall'
    ? paint(720, 450, false, WALLS[i])
    : what === 'chip'
      ? paint(26, 36, false, WALLS[i], 1.6)
      : paint(720, 13, true, plank(i)))
  postMessage({ key, blob })
}
