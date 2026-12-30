<script lang="ts">
  import type { Mark } from '../lib/api'
  import { MARK_COLORS } from '../lib/marks'
  import { reader } from '../lib/reader.svelte'
  import Choices from './Choices.svelte'
  import MarkedText from './MarkedText.svelte'

  /** ハイライト・下線とメモを付ける・直す画面の中身。まだ付けていなければ、mark の id は空 */
  let { mark, close }: { mark: Mark; close: () => void } = $props()

  // 開いているあいだに、直す相手は変わらない
  // svelte-ignore state_referenced_locally
  let draft = $state({ style: mark.style, color: mark.color, note: mark.note })

  function save(e: SubmitEvent) {
    e.preventDefault()
    close()
    reader.saveMark({ ...mark, ...draft })
  }
</script>

<form onsubmit={save}>
  <div class="paper"><p><MarkedText mark={{ ...draft, text: mark.text }} paper /></p></div>
  <div class="styles">
    <Choices label="種類" options={[{ value: 'marker', label: 'ハイライト' }, { value: 'underline', label: '下線' }]} selected={draft.style} onselect={(v) => (draft.style = v)} />
  </div>
  <div class="colors" role="group" aria-label="色">
    {#each MARK_COLORS as c}
      <button
        type="button"
        class={{ on: draft.color === c.id, underline: draft.style === 'underline' }}
        style:--fill={c.fill}
        title="{c.label}色"
        aria-label="{c.label}色"
        aria-pressed={draft.color === c.id}
        onclick={() => (draft.color = c.id)}
      ><i></i></button>
    {/each}
  </div>
  <textarea class="thin" rows="3" bind:value={draft.note} placeholder="メモ（なくてもよい）" aria-label="メモ（なくてもよい）"></textarea>
  <footer>
    {#if mark.id}<button type="button" class="delete" onclick={() => { close(); reader.deleteMark(mark.id) }}>ハイライトを削除</button>{/if}
    <button type="button" class="cancel" onclick={close}>キャンセル</button>
    <!-- svelte-ignore a11y_autofocus -->
    <button class="save" autofocus>保存</button>
  </footer>
</form>

<style>
  .paper {
    padding: 10px 12px;
    border-radius: 3px;
    background: #f3e9d2;
    color: #3a2e20;
    font-size: 15px;
    line-height: 26px;
  }
  .paper p {
    display: -webkit-box;
    -webkit-box-orient: vertical;
    -webkit-line-clamp: 3;
    line-clamp: 3;
    overflow: hidden;
  }
  .styles {
    width: 200px;
    margin: 8px 0;
  }
  .colors {
    display: flex;
    gap: 8px;
    margin-bottom: 14px;
  }
  .colors button {
    display: grid;
    place-items: center;
    width: 44px;
    height: 44px;
    border: 2px solid transparent;
    border-radius: 50%;
  }
  .colors .on {
    border-color: var(--lamp-ink);
  }
  .colors i {
    display: grid;
    place-items: center;
    width: 28px;
    height: 28px;
    border: 2px solid var(--fill);
    border-radius: 50%;
    background: var(--fill);
  }
  .colors .underline i {
    background: linear-gradient(var(--fill), var(--fill)) center / 16px 3px no-repeat;
  }
  textarea {
    display: block;
    width: 100%;
    padding: 10px 12px;
    border: 1px solid var(--line);
    border-radius: 6px;
    background: var(--deep);
    color: inherit;
    font: inherit;
    font-size: 15px;
    line-height: 1.6;
    resize: none;
    outline: 0;
  }
  textarea:focus {
    border-color: var(--lamp-ink);
  }
  footer {
    display: flex;
    justify-content: flex-end;
    gap: 4px;
    margin: 16px -8px 0;
  }
  footer button {
    min-height: 40px;
    padding: 0 16px;
    border-radius: 20px;
    font-weight: 500;
  }
  .delete {
    margin-right: auto;
    color: var(--danger);
  }
  .cancel {
    color: var(--muted);
  }
  .save {
    color: var(--lamp-ink);
  }
</style>
