import { mkdir, writeFile, copyFile } from 'node:fs/promises';
import { spawn } from 'node:child_process';
import { fileURLToPath } from 'node:url';
import path from 'node:path';
import assert from 'node:assert/strict';
import os from 'node:os';

const root = fileURLToPath(new URL('../', import.meta.url));
const engine = process.env.DUPLICADOS_ENGINE || path.join(root, 'engine', 'target', 'release',
    process.platform === 'win32' ? 'duplicados-engine.exe' : 'duplicados-engine');
const folder = path.join(root, 'demo-data', `benchmark-${Date.now()}`);
await mkdir(folder, { recursive: true });
// 12 different MiB-sized files, with 5 identical extra copies each: 72 MiB.
for (let group = 0; group < 12; group++) {
    const source = path.join(folder, `grupo-${group}-0.bin`);
    const bytes = Buffer.alloc(1024 * 1024, group);
    await writeFile(source, bytes, { flag: 'wx' });
    for (let copy = 1; copy <= 5; copy++) await copyFile(source, path.join(folder, `grupo-${group}-${copy}.bin`));
}

function scan(threads) {
    return new Promise((resolve, reject) => {
        const child = spawn(engine, [], { stdio: ['pipe', 'pipe', 'pipe'] });
        let stdout = '', stderr = '';
        child.on('error', reject);
        child.stdout.on('data', data => { stdout += data; });
        child.stderr.on('data', data => { stderr += data; });
        child.on('close', code => {
            try {
                const events = stdout.trim().split(/\r?\n/).filter(Boolean).map(line => JSON.parse(line));
                const error = events.find(e => e.type === 'error');
                if (code !== 0 || error) throw new Error(error?.message || stderr || `Exit ${code}`);
                const report = events.find(e => e.type === 'result')?.report;
                assert.ok(report, 'El motor debe devolver un informe');
                resolve(report);
            } catch (e) { reject(e); }
        });
        child.stdin.on('error', reject);
        child.stdin.end(JSON.stringify({ command: 'scan', path: folder, threads }) + '\n');
    });
}

const baseline = await scan(1); // warmup, excluded from timing summary
assert.equal(baseline.scanned, 72);
assert.equal(baseline.groups.length, 12);
assert.equal(baseline.groups.reduce((n, g) => n + g.files.length - 1, 0), 60);
const results = [];
// Alternate order to reduce systematic cache bias; this is a warm-cache experiment.
for (const threads of [1, 4, 4, 1, 1, 4]) {
    const report = await scan(threads);
    assert.deepEqual(report.groups, baseline.groups, 'Los resultados deben ser iguales con 1 y 4 tareas');
    results.push({ threads, elapsed_ms: report.elapsed_ms });
    console.log(`${threads} tareas: ${report.elapsed_ms} ms`);
}
const median = threads => results.filter(r => r.threads === threads).map(r => r.elapsed_ms).sort((a, b) => a - b)[1];
const serial = median(1), parallel = median(4);
const summary = { status: 'measured', timestamp_utc: new Date().toISOString(),
    environment: { platform: process.platform, architecture: process.arch, os_release: os.release(), cpu: os.cpus()[0]?.model, logical_cpus: os.cpus().length, total_memory_bytes: os.totalmem(), node: process.version },
    dataset: folder, scanned: 72, duplicate_groups: 12, extra_copies: 60,
    methodology: '1 warmup; 3 runs per mode, alternating order; warm cache; wall clock measured by engine',
    results, median_sequential_ms: serial, median_concurrent_ms: parallel,
    speedup: parallel > 0 ? serial / parallel : null };
await writeFile(path.join(folder, '..', `resultado-${path.basename(folder)}.json`), JSON.stringify(summary, null, 2));
console.log(JSON.stringify(summary, null, 2));
console.log('El resultado depende del almacenamiento y la caché; no se garantiza aceleración.');
