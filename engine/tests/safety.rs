use duplicados_engine::{move_selected, recoverable, scan, MoveRequest, Report};
use std::fs;
use std::path::Path;
use tempfile::TempDir;

fn report(path: &Path, threads: usize) -> Report {
    scan(path.to_str().unwrap(), threads, |_, _, _| {}).unwrap()
}

fn fixture() -> TempDir {
    let tmp = tempfile::tempdir().unwrap();
    fs::create_dir(tmp.path().join("nested")).unwrap();
    fs::write(tmp.path().join("original.txt"), "contenido idéntico").unwrap();
    fs::write(tmp.path().join("nested/copia.txt"), "contenido idéntico").unwrap();
    fs::write(tmp.path().join("diferente.txt"), "contenido distinto").unwrap();
    tmp
}

#[test]
fn finds_renamed_duplicates_and_same_size_differences() {
    let tmp = fixture();
    fs::write(tmp.path().join("same-size-a"), "abc").unwrap();
    fs::write(tmp.path().join("same-size-b"), "xyz").unwrap();
    let result = report(tmp.path(), 4);
    assert_eq!(result.scanned, 5);
    assert_eq!(result.groups.len(), 1);
    assert_eq!(result.groups[0].files.len(), 2);
    assert_eq!(recoverable(&result.groups), "contenido idéntico".len() as u64);
}

#[test]
fn concurrent_and_sequential_return_identical_groups() {
    let tmp = fixture();
    let a = report(tmp.path(), 1);
    let b = report(tmp.path(), 4);
    assert_eq!(serde_json::to_value(a.groups).unwrap(), serde_json::to_value(b.groups).unwrap());
}

#[test]
fn handles_empty_files_and_unicode_paths() {
    let tmp = tempfile::tempdir().unwrap();
    fs::write(tmp.path().join("vacío.txt"), "").unwrap();
    fs::write(tmp.path().join("otra copia 日本語.txt"), "").unwrap();
    let r = report(tmp.path(), 2);
    assert_eq!(r.groups.len(), 1);
    assert_eq!(recoverable(&r.groups), 0);
}

#[test]
fn empty_directory_and_invalid_input() {
    let tmp = tempfile::tempdir().unwrap();
    assert!(report(tmp.path(), 1).groups.is_empty());
    assert!(scan(tmp.path().to_str().unwrap(), 0, |_, _, _| {}).is_err());
    assert!(scan(tmp.path().to_str().unwrap(), 33, |_, _, _| {}).is_err());
    assert!(scan(tmp.path().join("missing").to_str().unwrap(), 1, |_, _, _| {}).is_err());
}

#[test]
fn refuses_to_move_every_copy() {
    let tmp = fixture();
    let destination = tempfile::tempdir().unwrap();
    let r = report(tmp.path(), 1);
    let selected = r.groups[0].files.clone();
    let paths = selected.clone();
    assert!(move_selected(MoveRequest { report: r, selected, destination: destination.path().to_str().unwrap().into() }).is_err());
    assert!(paths.iter().all(|p| Path::new(p).exists()));
}

#[test]
fn refuses_files_changed_since_scan() {
    let tmp = fixture();
    let destination = tempfile::tempdir().unwrap();
    let r = report(tmp.path(), 1);
    let chosen = r.groups[0].files[1].clone();
    fs::write(&chosen, "modificado").unwrap();
    assert!(move_selected(MoveRequest { report: r, selected: vec![chosen.clone()], destination: destination.path().to_str().unwrap().into() }).is_err());
    assert_eq!(fs::read_to_string(chosen).unwrap(), "modificado");
}

#[test]
fn moves_verified_copy_with_a_recovery_journal() {
    let tmp = fixture();
    let destination = tempfile::tempdir().unwrap();
    let r = report(tmp.path(), 1);
    let keeper = r.groups[0].files[0].clone();
    let chosen = r.groups[0].files[1].clone();
    let result = move_selected(MoveRequest { report: r, selected: vec![chosen.clone()], destination: destination.path().to_str().unwrap().into() }).unwrap();
    assert!(result.warnings.is_empty());
    assert_eq!(result.moved.len(), 1);
    assert!(Path::new(&keeper).exists());
    assert!(!Path::new(&chosen).exists());
    assert_eq!(fs::read(&keeper).unwrap(), fs::read(&result.moved[0].1).unwrap());
    let log = fs::read_to_string(result.manifest).unwrap();
    assert_eq!(log.lines().count(), 3);
    assert!(log.contains("\"status\":\"moved\""));
}

#[test]
fn rejects_unknown_selection_and_nested_destination() {
    let tmp = fixture();
    let destination = tempfile::tempdir().unwrap();
    let r = report(tmp.path(), 1);
    assert!(move_selected(MoveRequest { report: r.clone(), selected: vec!["unlisted".into()], destination: destination.path().to_str().unwrap().into() }).is_err());
    assert!(move_selected(MoveRequest { selected: vec![r.groups[0].files[1].clone()], report: r, destination: tmp.path().join("nested").to_str().unwrap().into() }).is_err());
}

#[test]
fn never_overwrites_an_existing_review_session() {
    let tmp = fixture();
    let destination = tempfile::tempdir().unwrap();
    fs::create_dir(destination.path().join("revision-0001")).unwrap();
    fs::write(destination.path().join("revision-0001/keep.txt"), "existing").unwrap();
    let r = report(tmp.path(), 1);
    let result = move_selected(MoveRequest { selected: vec![r.groups[0].files[1].clone()], report: r, destination: destination.path().to_str().unwrap().into() }).unwrap();
    assert!(result.manifest.contains("revision-0002"));
    assert_eq!(fs::read_to_string(destination.path().join("revision-0001/keep.txt")).unwrap(), "existing");
}

#[test]
fn rejects_duplicate_paths_in_untrusted_reports() {
    let tmp = fixture();
    let destination = tempfile::tempdir().unwrap();
    let mut r = report(tmp.path(), 1);
    let duplicate = r.groups[0].files[0].clone();
    r.groups[0].files.push(duplicate);
    let selected = vec![r.groups[0].files[1].clone()];
    let result = move_selected(MoveRequest { report: r, selected, destination: destination.path().to_str().unwrap().into() });
    assert!(result.unwrap_err().contains("repite rutas"));
}

#[cfg(unix)]
#[test]
fn ignores_symbolic_links() {
    let tmp = fixture();
    std::os::unix::fs::symlink(tmp.path().join("original.txt"), tmp.path().join("link.txt")).unwrap();
    let r = report(tmp.path(), 2);
    assert_eq!(r.scanned, 3);
    assert_eq!(r.groups[0].files.len(), 2);
}
