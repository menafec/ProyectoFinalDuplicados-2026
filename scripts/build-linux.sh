#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
cargo test --manifest-path engine/Cargo.toml
cargo build --release --manifest-path engine/Cargo.toml
mkdir -p app/resources/linux
cp engine/target/release/duplicados-engine app/resources/linux/
chmod +x app/resources/linux/duplicados-engine
bash ./gradlew --no-daemon :app:desktopTest :app:createDistributable
echo 'Aplicación: app/build/compose/binaries/main/app/duplicados/'
