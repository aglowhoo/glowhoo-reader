// インストーラー（MSI）を作る：npm run msi
// 版はスマホ版（app/build.gradle.kts）とそろえる。できたものは src-tauri/target/release/bundle/msi/ に置かれる
import { execFileSync } from 'node:child_process'
import { readFileSync } from 'node:fs'
import { homedir } from 'node:os'

const gradle = readFileSync(new URL('../../app/build.gradle.kts', import.meta.url), 'utf8')
const number = (name) => {
  const found = gradle.match(new RegExp(`^val ${name} = (\\d+)`, 'm'))
  if (!found) throw new Error(`${name} が見つかりません`)
  return found[1]
}
const version = `${number('versionMajor')}.${number('versionMinor')}.0`
const cli = new URL('../node_modules/@tauri-apps/cli/tauri.js', import.meta.url)
execFileSync(process.execPath, [cli.pathname.slice(1), 'build', '--config', JSON.stringify({ version }), '--', '--offline'], {
  cwd: new URL('..', import.meta.url),
  stdio: 'inherit',
  // 配るファイルに、このパソコンのフォルダのパスを残さない
  env: { ...process.env, CARGO_ENCODED_RUSTFLAGS: `--remap-path-prefix=${homedir()}=~` },
})
