<script lang="ts">
  import { prefs } from '../lib/prefs.svelte'
  import Check from './Check.svelte'
</script>

<div>
  <Check label="書籍名とページ番号を表示" checked={prefs.now.showHeader} onchange={(showHeader) => prefs.update({ showHeader })} />
  <Check label="章の残りページを表示" checked={prefs.now.showChapterLeft} onchange={(showChapterLeft) => prefs.update({ showChapterLeft })} />
  <Check label="横向きの広い画面では見開きにする" checked={prefs.now.spread} onchange={(spread) => prefs.update({ spread })} />
</div>

<style>
  div {
    margin: 0 -16px;
    padding-bottom: 6px;
  }
</style>
