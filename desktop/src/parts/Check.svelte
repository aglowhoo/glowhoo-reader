<script lang="ts">
  let { label, checked, onchange }: { label: string; checked: boolean; onchange: (on: boolean) => void } = $props()
</script>

<label>
  {label}
  <input type="checkbox" {checked} onchange={(e) => onchange(e.currentTarget.checked)} />
</label>

<style>
  label {
    display: flex;
    align-items: center;
    justify-content: space-between;
    gap: 12px;
    min-height: 48px;
    padding: 0 16px;
    border-radius: 8px;
    font-size: 15px;
    cursor: pointer;
  }
  label:hover {
    background-color: rgb(var(--tint) / 0.05);
  }
  input {
    flex: none;
    width: 18px;
    height: 18px;
    margin: 0;
    accent-color: var(--lamp-ink);
    cursor: pointer;
  }
</style>
