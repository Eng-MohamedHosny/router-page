// The approved router art (canvas picker catalog). Data is generated from the canvas export
// (test/ui/gen-assets.mjs); this file holds the types and lookups.
import { CATALOG_DATA } from './catalog.gen';

/** [x%, y%, diameter% of width, on colour, off colour] */
export type Led = [number, number, number, string, string];

export type CatalogItem =
  | { id: string; kind: 'img'; group: string; title: string; src: string; w: number; h: number; pat: 'boot' | 'chase' | 'traffic' | null; leds: Led[]; bar?: [number, number, number]; wifi?: [number, number] }
  | { id: string; kind: 'glb'; group: string; title: string; model: 'rezus' | 'antennas' | 'we'; twin: string; opts: Record<string, number> }
  | { id: string; kind: 'svg'; group: string; title: string; svg: string };

export const CATALOG: CatalogItem[] = CATALOG_DATA;

/** The hero shown on the start page when the user has not picked one (owner decision, FIDELITY.md). */
export const DEFAULT_HERO = 'glb:rezus';

export function findArt(id: string | null | undefined): CatalogItem {
  return CATALOG.find((c) => c.id === id) ?? CATALOG.find((c) => c.id === DEFAULT_HERO)!;
}

/** Saved-router icons are always 2D images (catalog ids of kind 'img'). */
export const ICON_IDS: string[] = CATALOG.filter((c) => c.kind === 'img').map((c) => c.id);

/** The 8 icons the Add/Edit dialog offers (canvas order). */
export const DIALOG_ICONS = ['white2c', 'black3c', 'setA3', 'setA6', 'setB1', 'setA5', 'graphite3', 'slate2'];

export function iconSrc(id: string | null | undefined): string {
  const it = CATALOG.find((c) => c.id === id && c.kind === 'img');
  return it && it.kind === 'img' ? it.src : 'assets/routers/white2c.webp';
}
