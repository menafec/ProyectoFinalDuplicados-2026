import { mkdir, writeFile } from 'node:fs/promises';
import { fileURLToPath } from 'node:url';
import path from 'node:path';

const base = fileURLToPath(new URL('../demo-data/', import.meta.url));
const input = path.join(base, `ejemplo-${Date.now()}`);
await mkdir(path.join(input, 'Apuntes'), { recursive: true });
await mkdir(path.join(input, 'Respaldos'), { recursive: true });
await mkdir(path.join(base, 'Revision'), { recursive: true });
const samples = [
    ['Apuntes/programacion.txt', 'Programación funcional: funciones puras y datos inmutables.\n'],
    ['Respaldos/programacion-copia.txt', 'Programación funcional: funciones puras y datos inmutables.\n'],
    ['Respaldos/otro-nombre.txt', 'Programación funcional: funciones puras y datos inmutables.\n'],
    ['Apuntes/concurrencia.txt', 'Concurrencia: varias tareas progresan durante un mismo intervalo.\n'],
    ['Respaldos/concurrencia-respaldo.txt', 'Concurrencia: varias tareas progresan durante un mismo intervalo.\n'],
    ['Apuntes/unico.txt', 'Este archivo debe conservarse y no aparecer como duplicado.\n'],
    ['vacio-a.txt', ''], ['vacio-b.txt', ''],
    ['mismo-tamano-a.txt', 'ABC'], ['mismo-tamano-b.txt', 'XYZ'],
];
for (const [name, content] of samples) await writeFile(path.join(input, name), content, { flag: 'wx' });
const evidence = fileURLToPath(new URL('../.evidence/', import.meta.url));
await mkdir(evidence, { recursive: true });
await writeFile(path.join(evidence, 'demo-config.json'), JSON.stringify({ input, review: path.join(base, 'Revision'), expected_files: 10, expected_groups: 3 }, null, 2));
console.log(`Carpeta para analizar: ${input}`);
console.log(`Carpeta de revisión: ${path.join(base, 'Revision')}`);
console.log('Resultado esperado: 10 archivos, 3 grupos y 4 copias extra (incluido un archivo vacío).');
