<script lang="ts">
  import type { Book } from '../lib/api'
  import { prefs, type LookKey } from '../lib/prefs.svelte'

  /** この本だけの設定を使っているときに、パネルのいちばん下に出す行 */
  let { book, keys }: { book: Book; keys: LookKey[] } = $props()
</script>

{#if prefs.hasOwn(book.look, keys)}
  <div>
    <span>この本だけの設定です</span>
    <button onclick={() => prefs.resetToCommon(book, keys)}>共通に戻す</button>
    <button onclick={() => prefs.makeCommon(book, keys)}>共通にする</button>
  </div>
{/if}

<style>
  div {
    display: flex;
    align-items: center;
    border-top: 1px solid var(--hair);
    font-size: 13px;
  }
  span {
    flex: 1;
    color: var(--muted);
  }
  button {
    min-height: 44px;
    padding: 0 12px;
    border-radius: 8px;
  }
  button:hover {
    background-color: rgb(237 230 214 / 0.05);
  }
</style>
