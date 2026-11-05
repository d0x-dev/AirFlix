import {readFileSync, writeFileSync} from 'node:fs';
import {runInNewContext} from 'node:vm';
import {join} from 'node:path';
import {fileURLToPath} from 'node:url';

const root = fileURLToPath(new URL('../', import.meta.url));
const generatedPath = join(
  root,
  'src/lib/sandbox/generated/sandboxRuntime.generated.ts',
);
const assetsPath = join(root, 'app/src/main/assets');
const generated = readFileSync(generatedPath, 'utf8');
const match = generated.match(
  /export const SANDBOX_RUNTIME = ([\s\S]+);\s*$/,
);

if (!match) {
  throw new Error('Could not find SANDBOX_RUNTIME in the generated source.');
}

const runtime = runInNewContext(`(${match[1]})`);
writeFileSync(join(assetsPath, 'provider-runtime.js'), runtime, 'utf8');

const builtinSource = readFileSync(
  join(root, 'src/lib/services/builtinAirflix.ts'),
  'utf8',
).replace('export const builtinAirflix =', 'globalThis.builtinAirflix =');
const builtinAirflix = runInNewContext(builtinSource);
const builtinDirectory = join(assetsPath, 'builtin-airflix');
const {mkdirSync} = await import('node:fs');
mkdirSync(builtinDirectory, {recursive: true});
writeFileSync(
  join(builtinDirectory, 'manifest.json'),
  builtinAirflix.manifest,
  'utf8',
);
for (const [name, code] of Object.entries(builtinAirflix)) {
  if (name !== 'manifest' && typeof code === 'string') {
    writeFileSync(join(builtinDirectory, `${name}.js`), code, 'utf8');
  }
}
writeFileSync(
  join(assetsPath, 'provider-sandbox.html'),
  `<!doctype html>\n<html><head><meta name="viewport" content="width=device-width, initial-scale=1"></head><body><script>window.ReactNativeWebView = { postMessage: function (message) { Airflix.postMessage(message); } };</script><script src="provider-runtime.js"></script></body></html>\n`,
  'utf8',
);

console.log(`Exported native provider sandbox and built-in Airflix modules (${(runtime.length / 1024).toFixed(1)} KB runtime).`);
