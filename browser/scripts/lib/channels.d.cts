export interface ChannelDef {
  id: 'modern' | 'legacy';
  label: string;
  os: string;
  arch: 'x64' | 'ia32';
  electron: string;
  electronPackageDir: string;
  nodeTarget: string;
  chromeTarget: string;
}
export const appDir: string;
export const channels: Record<'modern' | 'legacy', ChannelDef>;
export function channelOf(id: string): ChannelDef;
export function distDir(id: string): string;
export function releaseDir(id: string): string;
export function electronPackageDir(id: string): string;
export function electronDistDir(id: string): string;
export function electronBinary(id: string): string | undefined;
export function installedElectronVersion(id: string): string | undefined;
