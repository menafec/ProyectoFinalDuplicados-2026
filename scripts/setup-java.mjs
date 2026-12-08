// Optional portable JDK: no global PATH changes, administrator access or registry writes.
import { mkdir, writeFile, readFile, rename, rm } from 'node:fs/promises';
import { createWriteStream } from 'node:fs';
import { pipeline } from 'node:stream/promises';
import { Transform } from 'node:stream';
import { createHash } from 'node:crypto';
import { fileURLToPath } from 'node:url';
import path from 'node:path';

const root = fileURLToPath(new URL('../', import.meta.url));
const tools = path.join(root, '.tools');
const filename = 'OpenJDK21U-jdk_x64_windows_hotspot_21.0.13_9.zip';
const url = `https://github.com/adoptium/temurin21-binaries/releases/download/jdk-21.0.13%2B9/${filename}`;
await mkdir(tools, { recursive: true });
const checksumResponse = await fetch(`${url}.sha256.txt`, { signal: AbortSignal.timeout(30000) });
if (!checksumResponse.ok) throw new Error(`Checksum HTTP ${checksumResponse.status}`);
const expected = (await checksumResponse.text()).trim().split(/\s+/)[0].toLowerCase();
if (!/^[a-f0-9]{64}$/.test(expected)) throw new Error('Invalid SHA-256');
const target = path.join(tools, filename);
try {
    const existing = createHash('sha256').update(await readFile(target)).digest('hex');
    if (existing === expected) { console.log(`JDK verificado: ${target}`); process.exit(0); }
} catch (e) { if (e.code !== 'ENOENT') throw e; }
const response = await fetch(url, { signal: AbortSignal.timeout(180000) });
if (!response.ok) throw new Error(`Download HTTP ${response.status}`);
const hash = createHash('sha256');
const temporary = `${target}.partial`;
await pipeline(response.body, new Transform({ transform(chunk, _, done) { hash.update(chunk); done(null, chunk); } }), createWriteStream(temporary));
if (hash.digest('hex') !== expected) {
    await rm(temporary);
    throw new Error('SHA-256 mismatch');
}
await rename(temporary, target);
await writeFile(`${target}.sha256`, expected + '\n');
console.log(`JDK descargado y verificado: ${target}`);
console.log('Extrae el ZIP en .tools y ejecuta .\\Compilar.ps1');
