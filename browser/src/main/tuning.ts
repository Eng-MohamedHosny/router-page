/**
 * Runtime tuning: low-resource mode and the Chromium switches (docs/platform-plan.md sections 3 + 4).
 *
 * Pure decision code (no Electron import) so it is unit-testable; `applyTuning` only touches the
 * handful of `app` members it is given and must run BEFORE `app.whenReady()`.
 *
 * Low-resource mode is automatic on the Legacy channel or when total RAM <= 4 GiB, and can be forced
 * either way:   --low-resource[=on|off|auto] / --no-low-resource   or   ROUTERPAGE_LOW_RESOURCE=1|0|auto
 * Hardware acceleration is a SEPARATE switch so it can be A/B tested on its own:
 *               --hwaccel=on|off|auto  / --no-hwaccel             or   ROUTERPAGE_HWACCEL=1|0|auto
 * (auto: off in low-resource mode, on otherwise). Command line wins over the environment.
 */
import { channelPolicy, type ChannelId } from './channel';

export const LOW_RAM_THRESHOLD_BYTES = 4 * 1024 ** 3;
/** Never 1: a limit of 1 would force the toolbar and the router page into one renderer process. */
export const LOW_RESOURCE_RENDERER_LIMIT = 2;
export const LEGACY_MAX_OLD_SPACE_MB = 256;

export type Tri = 'on' | 'off' | 'auto';

export function parseTri(value: string | undefined): Tri | undefined {
  if (value === undefined) return undefined;
  switch (value.trim().toLowerCase()) {
    case '1':
    case 'on':
    case 'true':
    case 'yes':
    case '':
      return 'on';
    case '0':
    case 'off':
    case 'false':
    case 'no':
      return 'off';
    case 'auto':
      return 'auto';
    default:
      return undefined;
  }
}

/** Reads `--name`, `--name=value` and `--no-name` from argv (last occurrence wins). */
export function readFlag(name: string, argv: readonly string[]): Tri | undefined {
  let found: Tri | undefined;
  for (const a of argv) {
    if (a === `--no-${name}`) found = 'off';
    else if (a === `--${name}`) found = 'on';
    else if (a.startsWith(`--${name}=`)) found = parseTri(a.slice(name.length + 3)) ?? found;
  }
  return found;
}

export interface TuningInput {
  channel: ChannelId;
  totalMemBytes: number;
  env: Record<string, string | undefined>;
  argv: readonly string[];
}

export interface Tuning {
  channel: ChannelId;
  lowResource: boolean;
  lowResourceReason: string;
  hardwareAcceleration: boolean;
  hardwareAccelerationReason: string;
  rendererProcessLimit?: number;
  disableSiteIsolation: boolean;
  disableSpellcheck: boolean;
  /** V8 flags passed through `--js-flags` */
  jsFlags: string[];
  disableFeatures: string[];
  disableBlinkFeatures: string[];
}

export function decideTuning(input: TuningInput): Tuning {
  const policy = channelPolicy(input.channel);

  const lrFlag = readFlag('low-resource', input.argv);
  const lrEnv = parseTri(input.env.ROUTERPAGE_LOW_RESOURCE);
  const lrChoice: Tri = lrFlag ?? lrEnv ?? 'auto';
  const lrFrom = lrFlag ? 'command line' : 'ROUTERPAGE_LOW_RESOURCE';
  let lowResource: boolean;
  let lowResourceReason: string;
  if (lrChoice === 'on') [lowResource, lowResourceReason] = [true, `forced on (${lrFrom})`];
  else if (lrChoice === 'off') [lowResource, lowResourceReason] = [false, `forced off (${lrFrom})`];
  else if (input.channel === 'legacy') [lowResource, lowResourceReason] = [true, 'auto: legacy channel'];
  else if (input.totalMemBytes <= LOW_RAM_THRESHOLD_BYTES) {
    [lowResource, lowResourceReason] = [true, `auto: total RAM ${(input.totalMemBytes / 1024 ** 3).toFixed(1)} GiB <= 4 GiB`];
  } else [lowResource, lowResourceReason] = [false, 'auto: enough RAM on the modern channel'];

  const hwFlag = readFlag('hwaccel', input.argv);
  const hwEnv = parseTri(input.env.ROUTERPAGE_HWACCEL);
  const hwChoice: Tri = hwFlag ?? hwEnv ?? 'auto';
  const hwFrom = hwFlag ? 'command line' : 'ROUTERPAGE_HWACCEL';
  let hardwareAcceleration: boolean;
  let hardwareAccelerationReason: string;
  if (hwChoice === 'on') [hardwareAcceleration, hardwareAccelerationReason] = [true, `forced on (${hwFrom})`];
  else if (hwChoice === 'off') [hardwareAcceleration, hardwareAccelerationReason] = [false, `forced off (${hwFrom})`];
  else if (lowResource) [hardwareAcceleration, hardwareAccelerationReason] = [false, 'auto: off in low-resource mode'];
  else [hardwareAcceleration, hardwareAccelerationReason] = [true, 'auto: on'];

  const jsFlags: string[] = [];
  if (lowResource && input.channel === 'legacy') jsFlags.push(`--max-old-space-size=${LEGACY_MAX_OLD_SPACE_MB}`);

  return {
    channel: input.channel,
    lowResource,
    lowResourceReason,
    hardwareAcceleration,
    hardwareAccelerationReason,
    rendererProcessLimit: lowResource ? LOW_RESOURCE_RENDERER_LIMIT : undefined,
    // Only ever together with the ui != router process assertion (src/main/process-separation.ts).
    disableSiteIsolation: lowResource,
    disableSpellcheck: lowResource,
    jsFlags,
    // Measured on Electron 42 / Chromium 148: `WebGPU` (as named in the plan) is NOT a Chromium feature and
    // changes nothing (navigator.gpu still hands out an adapter); `WebGPUService` is the one that makes
    // requestAdapter() resolve to null. Both are passed, so the plan's names stay in place.
    disableFeatures: policy.disableWebGpu ? ['WebGPUService', 'WebGPU'] : [],
    disableBlinkFeatures: policy.disableWebGpu ? ['WebGPU'] : [],
  };
}

/** The `app` members applyTuning touches (so it can be tested with a fake). */
export interface AppLike {
  commandLine: { appendSwitch(name: string, value?: string): void };
  disableHardwareAcceleration(): void;
}

/** Must be called before `app.whenReady()`. */
export function applyTuning(app: AppLike, t: Tuning): void {
  const sw = app.commandLine.appendSwitch.bind(app.commandLine);
  if (!t.hardwareAcceleration) app.disableHardwareAcceleration();
  if (t.rendererProcessLimit !== undefined) {
    sw('renderer-process-limit', String(Math.max(2, t.rendererProcessLimit)));
  }
  if (t.disableSiteIsolation) sw('disable-site-isolation-trials');
  if (t.jsFlags.length) sw('js-flags', t.jsFlags.join(' '));
  // appendSwitch REPLACES an earlier value of the same switch: each list is passed exactly once.
  if (t.disableFeatures.length) sw('disable-features', t.disableFeatures.join(','));
  if (t.disableBlinkFeatures.length) sw('disable-blink-features', t.disableBlinkFeatures.join(','));
}
