/**
 * Build-time baked updater configuration (defined by esbuild.mjs in dist bundles).
 * Unbundled code (unit tests / dev without esbuild) defaults to empty repo & empty key map => disabled.
 */
declare const __RP_UPDATE_REPO__: string | undefined;
declare const __RP_UPDATE_KEYS__: Record<string, string> | undefined;

export function bakedUpdateRepo(): string {
  return typeof __RP_UPDATE_REPO__ === 'string' ? __RP_UPDATE_REPO__ : '';
}

export function bakedUpdateKeys(): Record<string, string> {
  if (typeof __RP_UPDATE_KEYS__ === 'object' && __RP_UPDATE_KEYS__ !== null && !Array.isArray(__RP_UPDATE_KEYS__)) {
    return __RP_UPDATE_KEYS__;
  }
  return {};
}
