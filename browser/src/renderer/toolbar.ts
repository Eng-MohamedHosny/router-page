interface NavState {
  url: string;
  title: string;
  loading: boolean;
  canGoBack: boolean;
  canGoForward: boolean;
  error?: string;
}
interface Bridge {
  go(input: string): void;
  back(): void;
  forward(): void;
  reload(): void;
  onState(cb: (s: NavState) => void): void;
  onDiagnostics(cb: (t: string) => void): void;
}
const rp = (window as unknown as { rp: Bridge }).rp;
const $ = <T extends HTMLElement>(id: string) => document.getElementById(id) as T;

const address = $<HTMLInputElement>('address');
$('go').addEventListener('click', () => rp.go(address.value));
address.addEventListener('keydown', (e) => {
  if (e.key === 'Enter') rp.go(address.value);
});
$('back').addEventListener('click', () => rp.back());
$('forward').addEventListener('click', () => rp.forward());
$('reload').addEventListener('click', () => rp.reload());

rp.onState((s) => {
  if (document.activeElement !== address && s.url) address.value = s.url;
  ($('back') as HTMLButtonElement).disabled = !s.canGoBack;
  ($('forward') as HTMLButtonElement).disabled = !s.canGoForward;
  $('status').textContent = s.error ?? (s.loading ? 'Loading...' : '');
  document.title = s.title ? `${s.title} - Router Page` : 'Router Page';
});
rp.onDiagnostics((t) => {
  $('diag').textContent = t;
  $('diag').title = t;
});
