<script lang="ts">
  import { coverUrl, type Book } from '../lib/api'
  import { prefs } from '../lib/prefs.svelte'
  import { drive } from '../lib/drive.svelte'
  import { NO_COVER_RATIO, ratioOf, rememberRatio } from '../lib/covers.svelte'

  /** 高さは height にそろえる。maxWidth より広くなる表紙は、幅に収めて背を低くする */
  let { book, height, maxWidth = Infinity, badges = true }: { book: Book; height: number; maxWidth?: number; badges?: boolean } = $props()

  let shown = $state(false)
  let broken = $state(false)
  const hasImage = $derived(book.cover !== null && !broken)
  const ratio = $derived(hasImage ? ratioOf(book.id) : NO_COVER_RATIO)
  const width = $derived(Math.min(maxWidth, height * ratio))
  const grey = $derived(book.isDrive && !book.downloaded)
  /** ダウンロードの進み具合（0〜1）。していなければ undefined */
  const rise = $derived(grey ? drive.downloads[book.id] : undefined)
  const percent = $derived(Math.round(book.progress * 100))

  const finished = $derived(badges && prefs.now.showFinished && !book.unread && book.progress >= 1)

  /** 縦書きの見本では、横の線を縦の線に置き換える（DESIGN.md 3.6） */
  const vertical = (s: string) => s.replace(/[ー－\-—―─]/g, '｜').replace(/[～〜]/g, '≀')
</script>

<span class={['cover', { grey }]} style:width="{width}px" style:height="{width / ratio}px">
  {#if hasImage}
    {#key book.cover}
      <img
        src={coverUrl(book)}
        alt=""
        draggable="false"
        decoding="async"
        class={{ shown }}
        onload={(e) => {
          rememberRatio(book.id, e.currentTarget as HTMLImageElement)
          shown = true
        }}
        onerror={() => (broken = true)}
      />
    {/key}
  {:else}
    <span class="plain" style:font-size="{Math.max(6, height / 11)}px">{vertical(book.title)}</span>
  {/if}
  {#if grey}
    <!-- 灰色のところだけを少し暗くする。ダウンロード中は、灯り色の線が下から上がり、過ぎたところに色が戻る -->
    <span class="risen" style:--rise="{(rise ?? 0) * 100}%">
      {#if rise !== undefined && hasImage}<img class="shown" src={coverUrl(book)} alt="" draggable="false" />{/if}
      <i class="dark"></i>
      {#if rise !== undefined}<i class="edge"></i>{/if}
    </span>
  {/if}
  {#if badges && book.unread}
    <span class="new">未読</span>
  {:else if !book.unread && book.progress > 0}
    <!-- 読了の帯と重なる % は出さず、いっぱいまで伸びた線だけを残す -->
    {#if finished}<span class="new read">読了</span>{:else if badges}<span class="percent">{percent}%</span>{/if}
    <span class="bar"><i style:width="{percent}%"></i></span>
  {/if}
</span>

<style>
  .cover {
    position: relative;
    display: block;
    flex: none;
    border-radius: 3px;
    overflow: hidden;
    background: #2e3a55;
    box-shadow:
      0 1px 2px rgb(0 0 0 / 0.55),
      0 6px 12px rgb(0 0 0 / 0.4);
  }
  /* 左の端をわずかに明るく、右の端をわずかに暗く */
  .cover::after {
    content: '';
    position: absolute;
    inset: 0;
    background: linear-gradient(90deg, rgb(255 255 255 / 0.2), transparent 5%, transparent 95%, rgb(0 0 0 / 0.22));
  }
  img {
    width: 100%;
    height: 100%;
    display: block;
    object-fit: cover;
    opacity: 0;
    transition: opacity 0.15s var(--out);
  }
  img.shown {
    opacity: 1;
  }
  .grey > img {
    filter: grayscale(1);
  }
  .risen,
  .risen > * {
    position: absolute;
    inset: 0;
  }
  .risen > * {
    transition: 0.45s linear;
  }
  .risen img {
    clip-path: inset(calc(100% - var(--rise)) 0 0);
    transition-property: clip-path;
  }
  .dark {
    bottom: var(--rise);
    background: rgb(0 0 0 / 0.25);
    transition-property: bottom;
  }
  .edge {
    inset: auto 0 clamp(0px, calc(var(--rise) - 1px), calc(100% - 2px));
    height: 14px;
    border-bottom: 2px solid var(--lamp);
    background: linear-gradient(transparent, rgb(240 181 74 / 0.4));
    transition-property: bottom;
  }
  .plain {
    position: absolute;
    inset: 6% 7% 20%;
    writing-mode: vertical-rl;
    line-height: 1.35;
    overflow: hidden;
    color: var(--paper);
  }
  .new,
  .percent,
  .bar {
    position: absolute;
    z-index: 1;
  }
  .new {
    inset: auto 0 8px;
    background: var(--lamp);
    color: var(--on-lamp);
    text-align: center;
    font-size: 11px;
    line-height: 17px;
    font-weight: 600;
  }
  .read {
    background: var(--night);
    color: var(--paper);
  }
  .percent {
    right: 3px;
    bottom: 6px;
    padding: 0 4px;
    border-radius: 3px;
    background: rgb(0 0 0 / 0.67);
    color: var(--lamp);
    font-size: 10px;
    line-height: 15px;
  }
  .bar {
    inset: auto 0 0;
    height: 3px;
    background: rgb(0 0 0 / 0.53);
  }
  .bar i {
    display: block;
    height: 100%;
    background: var(--lamp);
  }
</style>
