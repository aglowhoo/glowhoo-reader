<script lang="ts">
  import { fade } from 'svelte/transition'
  import { drive } from '../lib/drive.svelte'
  import { shelf } from '../lib/shelf.svelte'
  import Icon from './Icon.svelte'

  // ダウンロードは並べて受け取るので済んだ冊数、アップロードは1冊ずつなので何冊目か
  const down = $derived(drive.downloading.now)
  const up = $derived(drive.uploading.now && { ...drive.uploading.now, done: drive.uploading.now.done + 1 })
  const what = $derived([down && `本をダウンロードしています（${down.done}/${down.total}冊）`, up && `本をアップロードしています（${up.done}/${up.total}冊）`].filter(Boolean))
</script>

<!-- 裏でしている作業。押すと、していることを文字で知らせる -->
{#if down || up}
  <button class="work" title="作業中" aria-label={what.join('、')} onclick={() => shelf.say(what.join('、'))} transition:fade={{ duration: 200 }}>
    <span class="spin"><Icon name="sync" size={20} /></span>
    {#if down}<Icon name="download" size={16} />{down.done}/{down.total}{/if}
    {#if up}<Icon name="share" size={16} />{up.done}/{up.total}{/if}
  </button>
{/if}

<style>
  .work {
    display: flex;
    align-items: center;
    gap: 4px;
    min-height: 36px;
    padding: 0 10px;
    border-radius: 18px;
    font-size: 13px;
  }
  .work:hover {
    background-color: rgb(var(--tint) / 0.07);
  }
  .spin {
    margin-right: 4px;
    color: var(--lamp-ink);
    animation: spin 1.4s linear infinite;
  }
  @keyframes spin {
    to {
      rotate: 360deg;
    }
  }
</style>
