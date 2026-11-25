// esbuild loaders used by the UI build (esbuild.mjs): .glb -> binary (Uint8Array).
declare module '*.glb' {
  const bytes: Uint8Array;
  export default bytes;
}
