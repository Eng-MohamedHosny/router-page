// drag.html: the floating card of a torn-out tab. No bridge and no IPC: main calls window.rpDrag().
import type { DragAction } from '../../../main/ui/tab-drag';
import type { ResolvedLanguage, ThemeId } from '../../../shared/contract';
import { dirFor } from '../../../shared/locale';
import { h, icon, morph } from '../lib/dom';
import { chromeStringsFor } from '../lib/strings';

interface DragCard {
  title: string;
  icon: 'router' | 'gear';
  action: DragAction;
  theme: ThemeId;
  mode: 'light' | 'dark';
  language?: ResolvedLanguage;
  solid: boolean;
}

declare global {
  interface Window {
    rpDrag(card: DragCard): void;
  }
}

window.rpDrag = (card) => {
  const lang = card.language ?? 'en';
  const sc = chromeStringsFor(lang);
  const root = document.documentElement;
  root.setAttribute('data-theme', card.theme);
  root.setAttribute('data-mode', card.mode);
  root.setAttribute('lang', lang);
  root.setAttribute('dir', dirFor(lang));
  document.body.classList.toggle('solid', card.solid);
  morph(document.getElementById('root')!, h('div', { class: 'dragcard' },
    h('div', { class: 'row' }, icon(card.icon, 16, 2), h('span', { class: 'title', dir: 'auto' }, card.title)),
    h('div', { class: 'row act' }, icon(card.action === 'thisWindow' ? 'windowIn' : 'windowOut', 16, 2), h('span', { class: 'label' }, sc.drag[card.action]))));
};
