<script lang="ts">
  import { onMount } from 'svelte'

  /** 本を組み立てているあいだ、窓の上の端に出す灯り色の線。スマホ版の LoadingBar と同じ動き */
  let { loading, target, rtl }: { loading: boolean; target: number; rtl: boolean } = $props()

  let shown = $state(0)
  let visible = $state(false)

  onMount(() => {
    // すぐ終わるときは出さない
    const timer = setTimeout(() => (visible = loading), 120)
    let last = performance.now()
    let frame = requestAnimationFrame(function step(now) {
      const dt = (now - last) / 1000
      last = now
      // 段階より遅れていればすばやく追いつき、追いついたら次の段階へ向けてゆっくり進む
      const [aim, tau] = !loading ? [1, 0.06] : shown < target ? [target, 0.18] : [Math.min(target + 0.22, 0.94), 1.4]
      if (visible) shown += (aim - shown) * (1 - Math.exp(-dt / tau))
      if (loading || shown < 0.995) frame = requestAnimationFrame(step)
      else visible = false
    })
    return () => {
      clearTimeout(timer)
      cancelAnimationFrame(frame)
    }
  })
</script>

<div class={['track', { visible, rtl }]} aria-hidden="true"><i style:scale="{shown} 1"></i><b style:left="{(rtl ? 1 - shown : shown) * 100}%"></b></div>

<style>
  .track {
    position: absolute;
    inset: 0 0 auto;
    height: 3px;
    background: rgb(0 0 0 / 0.08);
    opacity: 0;
    transition: opacity 0.24s;
    pointer-events: none;
  }
  .visible {
    opacity: 1;
    transition: none;
  }
  i {
    position: absolute;
    inset: 0;
    transform-origin: left;
    background: linear-gradient(90deg, rgb(217 144 15 / 0.3), rgb(217 144 15 / 0.85) 60%, #d9900f);
  }
  .rtl i {
    transform-origin: right;
    background: linear-gradient(270deg, rgb(217 144 15 / 0.3), rgb(217 144 15 / 0.85) 60%, #d9900f);
  }
  b {
    position: absolute;
    top: -1px;
    width: 5px;
    height: 5px;
    margin-left: -2.5px;
    border-radius: 50%;
    background: #ffe3ae;
    box-shadow: 0 0 14px 5px rgb(217 144 15 / 0.5);
  }
</style>
