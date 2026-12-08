#![forbid(unsafe_code)]

use rayon::prelude::*;
use serde::{Deserialize, Serialize};
use sha2::{Digest, Sha256};
use std::collections::{BTreeMap, BTreeSet};
use std::fs::{self, File, OpenOptions};
use std::io::{Read, Write};
use std::path::{Path, PathBuf};
use std::sync::atomic::{AtomicUsize, Ordering};
use std::time::Instant;
use walkdir::WalkDir;

pub const IO_BUFFER_BYTES: usize = 64 * 1024;
pub const MAX_FILES: usize = 20_000;
pub const MAX_PATH_BYTES: usize = 2 * 1024 * 1024;
const MAX_WARNINGS: usize = 100;

fn warning(warnings: &mut Vec<String>, message: String) {
    if warnings.len() < MAX_WARNINGS {
        warnings.push(message.chars().take(512).collect());
    } else if warnings.len() == MAX_WARNINGS {
        warnings.push("Se omitieron avisos adicionales para limitar el uso de memoria.".into());
    }
}

fn check_budget(files: usize, path_bytes: usize) -> Result<(), String> {
    if files > MAX_FILES || path_bytes > MAX_PATH_BYTES {
        return Err("Límite de memoria preventiva: analiza una subcarpeta más pequeña (máximo 20000 archivos y 2 MiB de rutas).".into());
    }
    Ok(())
}

#[derive(Clone, Debug, Serialize, Deserialize)]
pub struct DuplicateGroup {
    pub id: String,
    pub size: u64,
    pub files: Vec<String>,
}

#[derive(Clone, Debug, Serialize, Deserialize)]
pub struct Report {
    pub root: String,
    pub scanned: usize,
    pub candidates: usize,
    pub elapsed_ms: u64,
    pub threads: usize,
    pub groups: Vec<DuplicateGroup>,
    pub warnings: Vec<String>,
}

#[derive(Deserialize)]
pub struct MoveRequest {
    pub report: Report,
    pub selected: Vec<String>,
    pub destination: String,
}

#[derive(Debug, Serialize)]
pub struct MoveResult {
    pub moved: Vec<(String, String)>,
    pub warnings: Vec<String>,
    pub manifest: String,
}

fn regular(path: &Path) -> Result<fs::Metadata, String> {
    let metadata = fs::symlink_metadata(path).map_err(|e| format!("{}: {e}", path.display()))?;
    if !metadata.file_type().is_file() {
        return Err(format!("No es un archivo regular: {}", path.display()));
    }
    Ok(metadata)
}

fn path_text(path: &Path) -> Result<String, String> {
    path.to_str().map(str::to_owned).ok_or_else(|| format!("Ruta no representable en UTF-8: {}", path.display()))
}

fn hash(path: &Path) -> Result<String, String> {
    let before = regular(path)?;
    let mut input = File::open(path).map_err(|e| e.to_string())?;
    let mut digest = Sha256::new();
    let mut buffer = [0; IO_BUFFER_BYTES];
    loop {
        let count = input.read(&mut buffer).map_err(|e| e.to_string())?;
        if count == 0 { break; }
        digest.update(&buffer[..count]);
    }
    let after = regular(path)?;
    if before.len() != after.len() || before.modified().ok() != after.modified().ok() {
        return Err(format!("El archivo cambió durante el análisis: {}", path.display()));
    }
    Ok(format!("{:x}", digest.finalize()))
}

fn equal(a: &Path, b: &Path) -> Result<bool, String> {
    if regular(a)?.len() != regular(b)?.len() { return Ok(false); }
    let mut a = File::open(a).map_err(|e| e.to_string())?;
    let mut b = File::open(b).map_err(|e| e.to_string())?;
    let mut left = [0; IO_BUFFER_BYTES];
    let mut right = [0; IO_BUFFER_BYTES];
    loop {
        // read_exact handles short reads from either file consistently.
        let count = a.read(&mut left).map_err(|e| e.to_string())?;
        if count == 0 {
            return b.read(&mut right[..1]).map(|n| n == 0).map_err(|e| e.to_string());
        }
        match b.read_exact(&mut right[..count]) {
            Ok(()) => {},
            Err(e) if e.kind() == std::io::ErrorKind::UnexpectedEof => return Ok(false),
            Err(e) => return Err(e.to_string()),
        }
        if left[..count] != right[..count] { return Ok(false); }
    }
}

// Pure transformations: deterministic grouping and aggregate calculations.
fn size_candidates(entries: Vec<(u64, String)>) -> Vec<(u64, Vec<String>)> {
    entries.into_iter().fold(BTreeMap::<u64, Vec<String>>::new(), |mut acc, (size, path)| {
        acc.entry(size).or_default().push(path);
        acc
    }).into_iter().filter(|(_, paths)| paths.len() > 1).collect()
}

pub fn recoverable(groups: &[DuplicateGroup]) -> u64 {
    groups.iter().map(|g| g.size.saturating_mul(g.files.len().saturating_sub(1) as u64)).sum()
}

pub fn scan<F>(root: &str, threads: usize, progress: F) -> Result<Report, String>
where F: Fn(&str, usize, usize) + Sync {
    if !(1..=32).contains(&threads) { return Err("El número de tareas debe estar entre 1 y 32".into()); }
    let start = Instant::now();
    let root = fs::canonicalize(root).map_err(|e| format!("No se pudo abrir la carpeta: {e}"))?;
    if !root.is_dir() { return Err("Selecciona una carpeta".into()); }
    let mut entries = Vec::new();
    let mut warnings = Vec::new();
    let mut path_bytes = 0usize;
    progress("exploring", 0, 0);
    // Do not sort directory entries: sorting can buffer an arbitrarily large directory.
    for entry in WalkDir::new(&root).follow_links(false).max_open(32).max_depth(128) {
        match entry {
            Ok(entry) if entry.file_type().is_file() => {
                match (entry.metadata(), path_text(entry.path())) {
                    (Ok(meta), Ok(path)) => {
                        path_bytes = path_bytes.saturating_add(path.len());
                        check_budget(entries.len() + 1, path_bytes)?;
                        entries.push((meta.len(), path));
                    },
                    (Err(e), _) => warning(&mut warnings, e.to_string()),
                    (_, Err(e)) => warning(&mut warnings, e),
                }
                if entries.len() % 200 == 0 { progress("exploring", entries.len(), 0); }
            },
            Ok(entry) if entry.file_type().is_dir() && entry.depth() == 128 => {
                warning(&mut warnings, format!("Límite de profundidad: no se exploró {}", entry.path().display()));
            },
            Ok(_) => {}, // Symlinks and special files are deliberately excluded.
            Err(e) => warning(&mut warnings, e.to_string()),
        }
    }
    let scanned = entries.len();
    let jobs: Vec<_> = size_candidates(entries).into_iter()
        .flat_map(|(size, paths)| paths.into_iter().map(move |path| (size, path)))
        .collect();
    let total = jobs.len();
    let completed = AtomicUsize::new(0);
    let pool = rayon::ThreadPoolBuilder::new().num_threads(threads).build().map_err(|e| e.to_string())?;
    progress("hashing", 0, total);
    let hashed: Vec<_> = pool.install(|| {
        jobs.par_iter().map(|(size, path)| {
                let result = hash(Path::new(path)).map(|digest| (*size, digest, path.clone()))
                    .map_err(|e| format!("{path}: {e}"));
                let n = completed.fetch_add(1, Ordering::Relaxed) + 1;
                if n % 20 == 0 || n == total { progress("hashing", n, total); }
                result
            }).collect()
    });
    let mut buckets = BTreeMap::<(u64, String), Vec<String>>::new();
    for item in hashed {
        match item {
            Ok((size, digest, path)) => buckets.entry((size, digest)).or_default().push(path),
            Err(e) => warning(&mut warnings, e),
        }
    }
    let mut groups = Vec::new();
    progress("verifying", 0, buckets.len());
    for (index, ((size, digest), mut paths)) in buckets.into_iter().enumerate() {
        paths.sort();
        // Split even a hypothetical hash collision into byte-identical groups.
        let mut verified: Vec<Vec<String>> = Vec::new();
        for path in paths {
            let mut matched = false;
            for group in &mut verified {
                match equal(Path::new(&group[0]), Path::new(&path)) {
                    Ok(true) => { group.push(path.clone()); matched = true; break; },
                    Ok(false) => {},
                    Err(e) => { warning(&mut warnings, e); },
                }
            }
            if !matched { verified.push(vec![path]); }
        }
        for (part, files) in verified.into_iter().enumerate() {
            if files.len() > 1 { groups.push(DuplicateGroup { id: format!("{digest}:{part}"), size, files }); }
        }
        progress("verifying", index + 1, 0);
    }
    groups.sort_by(|a, b| b.size.cmp(&a.size).then(a.id.cmp(&b.id)));
    Ok(Report { root: path_text(&root)?, scanned, candidates: total,
        elapsed_ms: start.elapsed().as_millis() as u64, threads, groups, warnings })
}

fn log_event(log: &mut File, value: serde_json::Value) -> Result<(), String> {
    writeln!(log, "{value}").map_err(|e| e.to_string())?;
    log.sync_all().map_err(|e| e.to_string())
}

fn validate_report(report: &Report) -> Result<(), String> {
    let mut seen = BTreeSet::new();
    let mut path_bytes = 0usize;
    if report.groups.len() > MAX_FILES / 2 || report.warnings.len() > MAX_WARNINGS + 1 {
        return Err("Informe excesivamente grande".into());
    }
    for group in &report.groups {
        if group.files.len() < 2 { return Err("Grupo inválido".into()); }
        let digest = group.id.split(':').next().unwrap_or("");
        if digest.len() != 64 || !digest.bytes().all(|b| b.is_ascii_hexdigit()) {
            return Err("Hash SHA-256 inválido en el informe".into());
        }
        for path in &group.files {
            if !seen.insert(path) { return Err("El informe repite rutas".into()); }
            path_bytes = path_bytes.saturating_add(path.len());
            check_budget(seen.len(), path_bytes)?;
        }
    }
    Ok(())
}

// Recheck report membership, filesystem identity, hashes and retained copy before moving.
pub fn move_selected(request: MoveRequest) -> Result<MoveResult, String> {
    validate_report(&request.report)?;
    if request.selected.len() > MAX_FILES { return Err("Demasiados archivos seleccionados".into()); }
    let selected: BTreeSet<_> = request.selected.into_iter().collect();
    if selected.is_empty() { return Err("No se seleccionaron archivos".into()); }
    let root = fs::canonicalize(&request.report.root).map_err(|e| e.to_string())?;
    let destination = fs::canonicalize(&request.destination).map_err(|e| format!("La carpeta de revisión debe existir: {e}"))?;
    if !destination.is_dir() || destination.starts_with(&root) {
        return Err("La carpeta de revisión debe estar fuera de la carpeta analizada".into());
    }
    let known: BTreeSet<_> = request.report.groups.iter().flat_map(|g| g.files.iter().cloned()).collect();
    if !selected.is_subset(&known) { return Err("La selección contiene archivos ajenos al informe".into()); }
    let mut plan = Vec::new();
    for group in &request.report.groups {
        let chosen: Vec<_> = group.files.iter().filter(|p| selected.contains(*p)).collect();
        if chosen.is_empty() { continue; }
        let keeper = group.files.iter().find(|p| !selected.contains(*p))
            .ok_or("Debes conservar al menos una copia de cada grupo")?;
        let expected = group.id.split(':').next().ok_or("Hash inválido")?;
        for path in chosen {
            for name in [path, keeper] {
                regular(Path::new(name))?;
                let canonical = fs::canonicalize(name).map_err(|e| e.to_string())?;
                if !canonical.starts_with(&root) || path_text(&canonical)? != *name {
                    return Err("Una ruta cambió o quedó fuera de la carpeta analizada".into());
                }
            }
            if regular(Path::new(path))?.len() != group.size || hash(Path::new(path))? != expected ||
                hash(Path::new(keeper))? != expected || !equal(Path::new(path), Path::new(keeper))? {
                return Err(format!("El contenido cambió; vuelve a analizar: {path}"));
            }
            // Borrow report strings: cloning a long keeper for every copy wastes memory.
            plan.push((path.as_str(), keeper.as_str(), expected));
        }
    }
    // Dedicated directory, exclusively created; never overwrite an existing review session.
    let mut number = 1u64;
    let session = loop {
        let folder = destination.join(format!("revision-{number:04}"));
        match fs::create_dir(&folder) {
            Ok(()) => break folder,
            Err(e) if e.kind() == std::io::ErrorKind::AlreadyExists => number += 1,
            Err(e) => return Err(e.to_string()),
        }
    };
    let manifest = session.join("manifest.jsonl");
    let mut journal = OpenOptions::new().write(true).create_new(true).open(&manifest).map_err(|e| e.to_string())?;
    let mut result = MoveResult { moved: Vec::new(), warnings: Vec::new(), manifest: path_text(&manifest)? };
    for (index, &(source, keeper, expected)) in plan.iter().enumerate() {
        let target: PathBuf = session.join(format!("{:04}-{}", index + 1,
            Path::new(source).file_name().ok_or("Nombre inválido")?.to_string_lossy()));
        let operation = (|| -> Result<(), String> {
            if hash(Path::new(source))? != expected || hash(Path::new(keeper))? != expected ||
                !equal(Path::new(source), Path::new(keeper))? {
                return Err("El archivo o la copia conservada cambió; se omitió".into());
            }
            log_event(&mut journal, serde_json::json!({"status":"planned","source":source,"target":target,"sha256":expected}))?;
            let mut output = OpenOptions::new().write(true).create_new(true).open(&target).map_err(|e| e.to_string())?;
            let mut input = File::open(source).map_err(|e| e.to_string())?;
            std::io::copy(&mut input, &mut output).map_err(|e| e.to_string())?;
            output.sync_all().map_err(|e| e.to_string())?;
            drop(output);
            drop(input);
            if hash(&target)? != expected || hash(Path::new(keeper))? != expected ||
                !equal(Path::new(source), &target)? {
                return Err("La verificación falló; el original se conserva".into());
            }
            log_event(&mut journal, serde_json::json!({"status":"copied","source":source,"target":target}))?;
            fs::remove_file(source).map_err(|e| e.to_string())?;
            // Record success before journaling so partial reports remain truthful on disk errors.
            result.moved.push((source.to_owned(), path_text(&target)?));
            log_event(&mut journal, serde_json::json!({"status":"moved","source":source,"target":target}))?;
            Ok(())
        })();
        if let Err(e) = operation {
            result.warnings.push(format!("{source}: {e}"));
            break; // Preserve remaining originals after the first failure.
        }
    }
    Ok(result)
}

#[cfg(test)]
mod resource_tests {
    use super::*;

    #[test]
    fn accepts_budget_boundary_and_rejects_excess() {
        assert!(check_budget(MAX_FILES, MAX_PATH_BYTES).is_ok());
        assert!(check_budget(MAX_FILES + 1, 1).is_err());
        assert!(check_budget(1, MAX_PATH_BYTES + 1).is_err());
    }

    #[test]
    fn bounds_warning_count_and_message_length() {
        let mut warnings = Vec::new();
        for _ in 0..1000 { warning(&mut warnings, "x".repeat(2000)); }
        assert_eq!(warnings.len(), MAX_WARNINGS + 1);
        assert!(warnings.iter().all(|s| s.chars().count() <= 512));
    }
}
