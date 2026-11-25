/**
 * Third-party credits for the About page (HANDOFF section 6: CC BY models need visible credit).
 * Keep in step with src/renderer/ui/public/assets/LICENSES.md.
 */
import type { AppInfo, ChannelId } from '../../shared/contract';

export function credits(channel: ChannelId): AppInfo['credits'] {
  const list: AppInfo['credits'] = [
    { title: 'Plus Jakarta Sans', author: 'Tokotype', license: 'SIL OFL 1.1', url: 'https://github.com/tokotype/PlusJakartaSans' },
  ];
  // the 3D hero ships on Modern only
  if (channel === 'modern') {
    list.push(
      { title: 'ROUTER (3D model)', author: 'ReZuSZverus', license: 'CC BY 4.0', url: 'https://creativecommons.org/licenses/by/4.0/' },
      { title: 'three.js', author: 'three.js authors', license: 'MIT', url: 'https://threejs.org/' },
    );
  }
  return list;
}
