export interface SandboxProbeResult {
  ok: boolean;
  error?: string;
  crashed?: string;
  sandboxed?: boolean | null;
  electron?: string;
  [k: string]: unknown;
}
export function runSandboxProbe(channelId: string, exe?: string): SandboxProbeResult;
