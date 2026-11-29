/**
 * Third-party credits for the About page (HANDOFF section 6: CC BY models need visible credit).
 * Keep in step with src/renderer/ui/public/assets/LICENSES.md.
 */
import type { AppInfo, ChannelId } from '../../shared/contract';

const CC_BY = { license: 'CC BY 4.0', url: 'https://creativecommons.org/licenses/by/4.0/' };

export function credits(channel: ChannelId): AppInfo['credits'] {
  // both channels ship the three models: Modern as 3D, and both as their 2D renders (assets/hero/*.webp)
  const list: AppInfo['credits'] = [
    { title: 'ROUTER (3D model)', author: 'ReZuSZverus', ...CC_BY },
    { title: 'Router We (3D model)', author: 'AmrTi70', ...CC_BY },
    { title: 'Router with antennas (3D model)', author: 'assetfactory', license: 'Sketchfab Standard' },
    { title: 'Plus Jakarta Sans', author: 'Tokotype', license: 'SIL OFL 1.1', url: 'https://github.com/tokotype/PlusJakartaSans' },
    { title: 'Cairo', author: 'The Cairo Project Authors', license: 'SIL OFL 1.1', url: 'https://github.com/Gue3bara/Cairo' },
    { title: 'PDF.js', author: 'Mozilla and contributors', license: 'Apache-2.0', url: 'https://mozilla.github.io/pdf.js/' },
  ];
  // the 3D viewer ships on Modern only
  if (channel === 'modern') list.push({ title: 'three.js', author: 'three.js authors', license: 'MIT', url: 'https://threejs.org/' });
  return list;
}
