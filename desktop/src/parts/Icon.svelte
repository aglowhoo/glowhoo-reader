<script lang="ts" module>
  const shapes = {
    search: '<circle cx="11" cy="11" r="6"/><path d="m20 20-4.5-4.5"/>',
    more: '<g fill="currentColor" stroke="none"><circle cx="12" cy="5.5" r="1.6"/><circle cx="12" cy="12" r="1.6"/><circle cx="12" cy="18.5" r="1.6"/></g>',
    dots: '<g fill="currentColor" stroke="none"><circle cx="5.5" cy="12" r="1.7"/><circle cx="12" cy="12" r="1.7"/><circle cx="18.5" cy="12" r="1.7"/></g>',
    sync: '<path d="M19 9a7.5 7.5 0 0 0-13.5-1.5M5 4v4h4M5 15a7.5 7.5 0 0 0 13.5 1.5M19 20v-4h-4"/>',
    info: '<circle cx="12" cy="12" r="8.5"/><path d="M12 11v5M12 8v.01"/>',
    share: '<path d="M12 15V4m-4 4 4-4 4 4M5 13v6h14v-6"/>',
    // スマホ版の GhIcons.Settings と同じ形（8枚の歯）
    gear: '<circle cx="12" cy="12" r="2.7"/><path d="M12.00 4.80L13.85 2.68L15.64 3.22L16.00 6.01L17.09 6.91L19.90 6.72L20.78 8.36L19.06 10.60L19.20 12.00L21.32 13.85L20.78 15.64L17.99 16.00L17.09 17.09L17.28 19.90L15.64 20.78L13.40 19.06L12.00 19.20L10.15 21.32L8.36 20.78L8.00 17.99L6.91 17.09L4.10 17.28L3.22 15.64L4.94 13.40L4.80 12.00L2.68 10.15L3.22 8.36L6.01 8.00L6.91 6.91L6.72 4.10L8.36 3.22L10.60 4.94z"/>',
    cloud: '<path d="M7 18a4 4 0 0 1-.5-8 5.5 5.5 0 0 1 10.7 1A3.5 3.5 0 0 1 17 18z"/>',
    folder: '<path d="M3.5 18.5v-12h6l2 2.500h9v9.500z"/>',
    download: '<path d="M7 18h10a4 4 0 0 0 .6-7.950A6 6 0 0 0 6.300 9.100 4.500 4.500 0 0 0 7 18zM12 10v5.500M9.600 13.200l2.400 2.400 2.400-2.400"/>',
    cloudOff: '<path d="M7 18h10a4 4 0 0 0 .6-7.950A6 6 0 0 0 6.300 9.100 4.500 4.500 0 0 0 7 18zM4 4l16 16"/>',
    file: '<path d="M12 4v10m-4-4 4 4 4-4M5 16v3h14v-3"/>',
    left: '<path d="m14 6-6 6 6 6"/>',
    right: '<path d="m10 6 6 6-6 6"/>',
    back: '<path d="M19 12H5m6-6-6 6 6 6"/>',
    close: '<path d="m6 6 12 12M18 6 6 18"/>',
    add: '<path d="M12 5v14M5 12h14"/>',
    move: '<path d="M4 7h6l2 2h8v9H4zM9 13.5h6m-2.5-2.5 2.5 2.5-2.5 2.5"/>',
    unread: '<path d="M12 6.5C10 5 7 4.5 4 5v13c3-.5 6 0 8 1.500 2-1.500 5-2 8-1.500V5c-3-.5-6 0-8 1.500zm0 0V19"/>',
    trash: '<path d="M5 7h14M10 7V4.500h4V7M7 7l.8 12.500h8.400L17 7"/>',
    edit: '<path d="M4 20h4L19 9l-4-4L4 16zM13 7l4 4"/>',
    toc: '<path d="M4 6h10M4 11h10M4 16h7M17 5v14l2.500-2 2.500 2V5z"/>',
    theme: '<circle cx="12" cy="12" r="3.500"/><path d="M12 2.500v2.200M12 19.300v2.200M2.500 12h2.200M19.300 12h2.200M5.300 5.300l1.600 1.600M17.100 17.100l1.600 1.600M5.300 18.700l1.600-1.600M17.100 6.900l1.600-1.600"/>',
    turn: '<path d="M5 4h11l3 3v13H5zM9 13h6M12.500 10l2.500 3-2.500 3"/>',
    tune: '<path d="M4 7h9M17 7h3M15 5v4M4 17h3M11 17h9M9 15v4"/>',
    bookmark: '<path d="M7 3.500h10v17l-5-4-5 4z"/>',
    marked: '<path fill="currentColor" d="M7 3.500h10v17l-5-4-5 4z"/>',
    undo: '<path d="M9 6 4 11l5 5M4 11h10a5 5 0 0 1 0 10h-3"/>',
    redo: '<path d="m15 6 5 5-5 5M20 11H10a5 5 0 0 0 0 10h3"/>',
    check: '<path d="m6 12.500 4 4 8-9"/>',
  }
  export type IconName = keyof typeof shapes
</script>

<script lang="ts">
  let { name, size = 22 }: { name: IconName; size?: number } = $props()
</script>

<svg viewBox="0 0 24 24" width={size} height={size} fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true">
  {@html shapes[name]}
</svg>

<style>
  svg {
    display: block;
    flex: none;
  }
</style>
