import { useEffect } from 'react';
import { useStored } from './util';

export type Palette = 'paper' | 'graphite' | 'tide';
export const PALETTES: { id: Palette; label: string; swatch: [string, string] }[] = [
  { id: 'paper', label: 'Paper', swatch: ['#f4f2ec', '#e5482d'] },
  { id: 'graphite', label: 'Graphite', swatch: ['#0c0c0d', '#c6f24e'] },
  { id: 'tide', label: 'Tide', swatch: ['#eef3f2', '#0f766e'] },
];

/** The chosen palette, applied to <html data-theme>. */
export function usePalette(): [Palette, (p: Palette) => void] {
  const [p, setP] = useStored<Palette>('palette', 'paper');
  useEffect(() => { document.documentElement.dataset.theme = p; }, [p]);
  return [p, setP];
}
