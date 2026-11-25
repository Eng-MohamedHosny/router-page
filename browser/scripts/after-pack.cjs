// electron-builder afterPack hook (platform plan section 3).
//  - Modern: delete dxcompiler.dll + dxil.dll (about 25 MB). They are only used by Dawn's D3D12 shader compiler,
//    i.e. WebGPU, which the Modern channel switches off (disable-features=WebGPUService, see src/main/tuning.ts).
//  - Both: verify the licence file Chromium requires is still shipped.
'use strict';
const fs = require('node:fs');
const path = require('node:path');

exports.default = async function afterPack(context) {
  const channel = process.env.ROUTERPAGE_DIST_CHANNEL || 'modern';
  const dir = context.appOutDir;
  if (channel === 'modern') {
    for (const dll of ['dxcompiler.dll', 'dxil.dll']) {
      const p = path.join(dir, dll);
      if (fs.existsSync(p)) {
        const mb = (fs.statSync(p).size / 1048576).toFixed(1);
        fs.rmSync(p);
        console.log(`  - afterPack: removed ${dll} (${mb} MB)`);
      }
    }
  }
  if (!fs.existsSync(path.join(dir, 'LICENSES.chromium.html'))) {
    throw new Error('LICENSES.chromium.html is missing from the package: Chromium requires it to be shipped');
  }
};
