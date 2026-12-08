import { spawn } from 'node:child_process';
import { mkdir, writeFile, readFile } from 'node:fs/promises';
import { fileURLToPath } from 'node:url';
import path from 'node:path';
import assert from 'node:assert/strict';

const root = fileURLToPath(new URL('../', import.meta.url));
const engine = process.env.DUPLICADOS_ENGINE || path.join(root, 'engine/target/release', process.platform === 'win32' ? 'duplicados-engine.exe' : 'duplicados-engine');
const dataset = path.join(root, 'demo-data', `smoke-${Date.now()}`);
const input = path.join(dataset, 'entrada');
const review = path.join(dataset, 'revision');
await mkdir(input, { recursive: true });
await mkdir(review);
await writeFile(path.join(input, 'uno.txt'), 'contenido idéntico\n');
await writeFile(path.join(input, 'copia con acento é.txt'), 'contenido idéntico\n');
await writeFile(path.join(input, 'distinto.txt'), 'otro contenido\n');

function request(payload, expectError = false) {
    return new Promise((resolve, reject) => {
        const child = spawn(engine, [], { stdio: ['pipe', 'pipe', 'pipe'] });
        let output = '', error = '';
        const timer = setTimeout(() => { child.kill(); reject(new Error('Tiempo de espera agotado')); }, 30000);
        child.on('error', e => { clearTimeout(timer); reject(e); });
        child.stdout.on('data', chunk => { output += chunk; });
        child.stderr.on('data', chunk => { error += chunk; });
        child.stdin.on('error', reject);
        child.on('close', code => {
            clearTimeout(timer);
            try {
                const events = output.trim().split(/\r?\n/).filter(Boolean).map(line => JSON.parse(line));
                assert.ok(events.length, 'El motor debe emitir JSON');
                if (expectError) { assert.notEqual(code, 0); assert.equal(events.at(-1).type, 'error'); }
                else { assert.equal(code, 0, error || output); assert.ok(!events.some(e => e.type === 'error')); }
                resolve(events);
            } catch (e) { reject(e); }
        });
        child.stdin.end(JSON.stringify(payload) + '\n');
    });
}

const first = (await request({ command: 'scan', path: input, threads: 1 })).find(e => e.type === 'result').report;
const concurrent = (await request({ command: 'scan', path: input, threads: 4 })).find(e => e.type === 'result').report;
assert.equal(first.scanned, 3);
assert.equal(first.groups.length, 1);
assert.deepEqual(first.groups, concurrent.groups);
await request({ command: 'move', report: first, selected: first.groups[0].files, destination: review }, true);
const selected = [first.groups[0].files[1]];
const moved = (await request({ command: 'move', report: first, selected, destination: review })).find(e => e.type === 'moved').result;
assert.equal(moved.moved.length, 1);
assert.deepEqual(moved.warnings, []);
assert.equal(await readFile(moved.moved[0][1], 'utf8'), 'contenido idéntico\n');
const final = (await request({ command: 'scan', path: input, threads: 4 })).find(e => e.type === 'result').report;
assert.equal(final.groups.length, 0);
await mkdir(path.join(root, '.evidence'), { recursive: true });
await writeFile(path.join(root, '.evidence', `motor-${process.platform}.json`), JSON.stringify({
    status: 'passed', platform: process.platform, architecture: process.arch, timestamp_utc: new Date().toISOString(),
    assertions: ['CLI JSON', '3 archivos', '1 grupo', 'igualdad secuencial/concurrente', 'rechazo de todas las copias', 'movimiento verificado', 'sin duplicados después'],
    dataset, report: first, moved,
}, null, 2));
console.log(`Prueba del motor aprobada en ${process.platform}. Evidencia en .evidence/`);
