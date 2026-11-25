/** Which release channel the tests run against (ROUTERPAGE_CHANNEL=modern|legacy, default modern). */
import { channelOf, distDir, electronBinary, type ChannelDef } from '../../scripts/lib/channels.cjs';

export const channelId: 'modern' | 'legacy' = process.env.ROUTERPAGE_CHANNEL === 'legacy' ? 'legacy' : 'modern';
export const channel: ChannelDef = channelOf(channelId);

/** The channel's Electron executable (throws a helpful error when it is not installed). */
export function electronPath(): string {
  const p = electronBinary(channelId);
  if (!p) throw new Error(`Electron for channel "${channelId}" is not installed: run  node scripts/channel.mjs install ${channelId}`);
  return p;
}

/** Bundled app for the channel (esbuild output with its own package.json). */
export const appBundleDir = (): string => distDir(channelId);
