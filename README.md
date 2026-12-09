# Duplicados

Proyecto final: aplicación local de escritorio para encontrar archivos exactamente iguales, revisar copias extra y moverlas a una carpeta de revisión. Motor en Rust e interfaz compartida con Kotlin Multiplataforma y Compose Multiplatform, dirigida a Windows y Linux mediante JVM.

## Estado real de esta entrega

Actualización del 8 de diciembre de 2026: el motor Rust y la aplicación Kotlin ya compilan en Windows. Pasaron 15 pruebas Rust y 5 pruebas Kotlin, incluidas dos de interacción de la pantalla. El paquete con Java y motor integrados abrió su ventana y detectó los 10 archivos y 3 grupos de demostración.

La prueba de integración del motor verificó un movimiento real sin eliminar la última copia. El experimento de 72 archivos de 1 MiB obtuvo medianas de 166 ms (una tarea) y 113 ms (cuatro tareas), una aceleración observada de 1.47 veces con caché caliente. La memoria del motor se midió con archivos de 16 y 64 MiB: máximo observado entre 3.85 y 4.48 MiB, sin incluir Kotlin.

Se corrigieron las pruebas locales de Rust GNU omitiendo únicamente sus símbolos de depuración (`[profile.test] debug = 0`). Se usa el proxy que Windows ya tiene configurado para descargar dependencias, sin guardar su dirección en el código. No se modificaron las protecciones de Windows. GitHub Actions aprobó también la compilación, las pruebas y el análisis del paquete real en Linux. La documentación y las cinco diapositivas incluyen los resultados. Falta grabar el video con voz propia.

## Funciones implementadas en el código

- Seleccionar una carpeta y explorar sus subcarpetas sin seguir enlaces simbólicos.
- Agrupar por tamaño, calcular SHA-256 y comparar bytes para confirmar coincidencias.
- Escoger 1, 2, 4 u 8 tareas; el motor admite entre 1 y 32.
- Consultar archivos, grupos, tamaño lógico recuperable, tiempo y avisos de lectura.
- Analizar sin bloquear la interfaz y cancelar el proceso de análisis.
- Seleccionar copias manualmente o sugerir todas salvo la primera de cada grupo.
- Impedir seleccionar la última copia de un grupo, también en el motor.
- Confirmar movimientos a una carpeta externa a la analizada; revalidar el contenido.
- Crear una sesión de revisión exclusiva y un registro `manifest.jsonl`, sin sobrescribir archivos existentes.
- Copiar y verificar antes de retirar el original; detener el resto de movimientos ante un error.

Mover a otra carpeta **no libera espacio por sí mismo**. El usuario debe revisar y después eliminar las copias de revisión mediante su administrador de archivos. La aplicación no hace esa eliminación final.

## Requisitos de desarrollo

1. **JDK 21**. Descarga oficial: [Eclipse Temurin](https://adoptium.net/temurin/releases/?version=21). Debe ser JDK, no solo JRE. Define `JAVA_HOME` o agrega Java al `PATH`.
2. **Rust estable y Cargo**: [instalación oficial](https://www.rust-lang.org/tools/install). En Windows, la opción MSVC necesita las herramientas C++ de Visual Studio y Windows SDK; sigue los [prerrequisitos oficiales](https://rust-lang.github.io/rustup/installation/windows-msvc.html).
3. Internet para descargar Gradle, crates y dependencias Maven durante la primera compilación. El uso de la aplicación compilada es local.
4. Linux: entorno de escritorio y bibliotecas gráficas de Compose/Skia; se debe validar la distribución de destino.

Gradle 8.14.3 se obtiene mediante el wrapper incluido y se verifica con SHA-256. Kotlin 2.2.20, Compose 1.9.1, coroutines 1.10.2 y serialization 1.9.0 están fijados en los archivos Gradle. El compilador Compose usa la misma versión que Kotlin, conforme a la [documentación de compatibilidad](https://kotlinlang.org/docs/multiplatform/compose-compatibility-and-versioning.html).

Opcional, si tienes Node.js, puedes descargar un JDK 21 portátil dentro del proyecto:

```powershell
node scripts/setup-java.mjs
Expand-Archive -LiteralPath .tools/OpenJDK21U-jdk_x64_windows_hotspot_21.0.13_9.zip -DestinationPath .tools
```

El script verifica el ZIP contra el checksum publicado por Adoptium. Los scripts detectan automáticamente `.tools/jdk-*`. No cambia el registro ni el PATH global.

## Usar los paquetes listos

En `Duplicados-Windows.zip`, extrae toda la carpeta y abre `Duplicados/duplicados.exe`. En Linux, extrae `Duplicados-Linux.tar.gz` con `tar -xzf Duplicados-Linux.tar.gz` y ejecuta `./duplicados/bin/duplicados` desde una sesión gráfica. Ambos incluyen Java y el motor Rust; no requieren compiladores para usarlos. Linux se validó en Ubuntu de GitHub Actions con pantalla virtual y renderizado por software; otras distribuciones pueden requerir sus bibliotecas gráficas. Si tu controlador gráfico no funciona, prueba `SKIKO_RENDER_API=SOFTWARE ./duplicados/bin/duplicados`. Los paquetes se entregan por separado del ZIP de código.

## Compilar y abrir en Windows

Desde PowerShell en esta carpeta:

```powershell
.\Compilar.ps1
.\Iniciar.ps1
```

También puedes abrir `Iniciar.cmd` después de instalar los requisitos. Si tu política local bloquea los scripts, puedes ejecutar un script concreto con `powershell.exe -NoProfile -ExecutionPolicy Bypass -File .\Compilar.ps1`; no es necesario cambiar permanentemente la política del equipo.

`Compilar.ps1` ejecuta las pruebas Rust, compila el motor, lo copia a los recursos de la aplicación y ejecuta las pruebas Kotlin y la compilación JVM. Cualquier fallo detiene el script.

Para producir una carpeta de aplicación que incluye el runtime Java:

```powershell
.\Compilar.ps1 -Empaquetar
```

Resultado: `app/build/compose/binaries/main/app/duplicados/`. Para un instalador, ejecuta `./gradlew.bat :app:packageExe` o `:app:packageMsi` después de compilar; `jpackage` puede requerir WiX en Windows. No se entrega aquí un instalador ya generado.

## Compilar en Linux

Con JDK 21 y Rust instalados:

```bash
bash scripts/build-linux.sh
```

Para abrir desde el código: `bash ./gradlew :app:run`. Para crear DEB: `bash ./gradlew :app:packageDeb` después de compilar el motor y copiarlo a recursos. Los paquetes nativos deben generarse en el sistema operativo correspondiente; consulta la [documentación de empaquetado](https://kotlinlang.org/docs/multiplatform/compose-native-distribution.html).

## Demostración

```powershell
node scripts/demo.mjs
```

El comando muestra dos rutas: carpeta para analizar y carpeta de revisión. Cada ejecución crea un ejemplo nuevo y no modifica documentos personales.

1. Abre la aplicación y elige la carpeta `ejemplo-...` indicada por el comando.
2. Analiza con 4 tareas. Se esperan 10 archivos y 3 grupos de duplicados; los dos archivos de igual tamaño con contenidos `ABC` y `XYZ` no deben agruparse.
3. Pulsa **Seleccionar copias extra**: se esperan 4 archivos seleccionados, incluido un archivo vacío.
4. Comprueba que no se puede seleccionar la última copia de un grupo.
5. Pulsa **Mover a revisión…** y elige `demo-data/Revision`, que queda fuera del ejemplo analizado.
6. Revisa el destino y `manifest.jsonl`. Analiza otra vez el ejemplo: no deben quedar grupos duplicados.
7. Para demostrar cancelación, usa una carpeta de prueba suficientemente grande y pulsa **Cancelar** durante el análisis.

No uses documentos personales para la primera prueba. No edites ni sincronices los archivos mientras se analizan o mueven.

## Arquitectura y conceptos de la materia

```text
Interfaz Compose (commonMain)
        │ estado inmutable + acciones
Cliente JVM (desktopMain), corrutinas en Dispatchers.IO
        │ stdin/stdout: JSON por línea, un proceso por solicitud
Motor Rust
        ├── exploración y agrupación por tamaño
        ├── pool Rayon limitado para hashing paralelo
        ├── comparación byte a byte y resultados deterministas
        └── revalidación y movimiento con registro
```

**Programación funcional:** `recoverableBytes`, `suggestedSelection`, `toggleSelection` y `selectedBytes` transforman colecciones y devuelven valores nuevos. La interfaz actualiza `AppState` con `copy`. En Rust, la selección de candidatos y las agregaciones usan transformaciones con iteradores; la lectura y escritura permanecen en funciones con efectos explícitos. El proyecto combina estilo funcional con operaciones de E/S; no pretende que todo su código sea funcional puro.

**Concurrencia y paralelismo:** Rust distribuye el hashing entre hilos de un pool Rayon con límite configurable. Kotlin utiliza corrutinas y `Dispatchers.IO` para no leer stdout en el hilo de interfaz. La exploración y la verificación final son secuenciales en esta versión.

**Rust:** recorre archivos, calcula hashes, compara contenido, informa errores y ejecuta movimientos. Solo stdout contiene mensajes de protocolo.

**Kotlin Multiplataforma:** modelos, funciones de dominio e interfaz están en `commonMain`. El cliente de procesos y el selector de carpetas están en `desktopMain`. Windows y Linux comparten el destino JVM de escritorio. No se declara soporte Android/iOS y no se utiliza Kotlin/Native en este alcance.

## Pruebas y medición

```powershell
cargo test --manifest-path engine/Cargo.toml
.\gradlew.bat :app:desktopTest
node scripts/benchmark.mjs
```

Las pruebas Rust cubren duplicados con otros nombres, archivos del mismo tamaño con diferente contenido, equivalencia entre modos, archivos vacíos y rutas Unicode, entradas inválidas, selección de todas las copias, cambios posteriores al análisis, movimiento con registro, selección ajena al informe y preservación de sesiones existentes. En Linux también verifican que se ignoran enlaces simbólicos. Kotlin comprueba selección, conservación de una copia, cálculos de tamaño y dos interacciones de la pantalla. Windows aprobó 15 pruebas Rust y 5 Kotlin; Linux aprobó 16 Rust y 5 Kotlin, incluida la prueba adicional de enlaces simbólicos de Unix.

El benchmark crea 72 archivos de 1 MiB: 12 grupos y 60 copias extra. Hace un calentamiento y tres mediciones por modo alternando 1 y 4 tareas; verifica que los grupos coincidan. Guarda las mediciones reales en un JSON dentro de `demo-data`. Es una prueba con caché caliente; no mide disco frío, consumo de memoria ni garantiza que 4 tareas sean más rápidas. El tiempo medido cubre el análisis del motor, excluyendo el arranque del proceso y el pintado de la interfaz.

Se ejecutaron los paquetes reales en Windows y Linux: abrieron su ventana y recibieron del motor los diez archivos y tres grupos de demostración. Se revisaron sus capturas. Las pruebas automatizadas de Compose verifican selección, conservación de una copia y disponibilidad de cancelar; la integración comprueba movimientos reales. El diálogo nativo de selección debe ensayarse en el equipo donde se grabe la exposición. La documentación y las diapositivas también tienen revisión visual.

### Evaluación de seguridad y memoria

El motor y la CLI usan `#![forbid(unsafe_code)]` para impedir bloques inseguros en el código propio. Este control no certifica las dependencias. El contenido se procesa en buffers de 64 KiB por tarea; con 32 tareas, esos buffers suman 2 MiB. La comparación usa dos buffers adicionales de 64 KiB de forma secuencial. No son cifras de RAM total: se añaden rutas, mapas, pilas y bibliotecas.

Se limita cada análisis a 20000 archivos y 2 MiB acumulados de rutas. Se rechazan análisis que excedan el presupuesto. La entrada JSON tiene un máximo de 32 MiB, los avisos se limitan a 100 más un resumen y 512 caracteres por mensaje, la profundidad a 128 y las carpetas abiertas por el explorador a 32. La exploración evita ordenar y almacenar una carpeta completa. El plan de movimientos utiliza referencias al informe para evitar repetir en memoria la ruta de la copia conservada por cada archivo.

```powershell
node scripts/verificar_motor.mjs
.\scripts\medir_memoria.ps1
.\Validar_entrega.ps1
```

La primera instrucción ejecuta una prueba real del motor y guarda evidencia por sistema. La segunda mide el máximo observado de `PeakWorkingSet64` del proceso Rust con archivos de 16 y 64 MiB, muestreando cada 10 ms; no incluye Kotlin y puede perder procesos muy breves. La tercera verifica los documentos, el límite de cinco diapositivas, las evidencias de ambos sistemas y la presencia del MP4. No evalúa la calidad oral ni predice una nota.

### Evidencia en dos plataformas

El workflow de GitHub Actions compila, prueba y empaqueta en Windows y Ubuntu. Ejecuta también la integración del motor, el benchmark y una prueba de la ventana del paquete real con análisis de los diez archivos de demostración. El modo de prueba de la interfaz se activa exclusivamente mediante `DUPLICADOS_SMOKE_FOLDER` y `DUPLICADOS_SMOKE_OUTPUT`; captura la ventana después de recibir diez archivos y tres grupos del motor. Usa `runDistributable` y exige que el motor esté dentro del paquete, evitando recurrir al binario de la carpeta de desarrollo. En Linux usa Xvfb. La ejecución aprobada está en https://github.com/menafec/ProyectoFinalDuplicados-2026/actions/runs/48191858484. El repositorio es privado: el docente necesitará acceso si se entrega este enlace. El paquete Linux usa TAR.GZ para conservar los permisos ejecutables del motor y del runtime.

Al ejecutarse, cada sistema genera `.evidence/motor-<plataforma>.json`, `ui-<sistema>.png` y `ui-<sistema>.png.json`. Las capturas se inspeccionaron; hay dos pruebas automatizadas de interacción y conviene ensayar el diálogo nativo antes del video. Descarga los artefactos de evidencias y conserva sus nombres dentro de `.evidence/` antes de ejecutar el validador final. Windows y Linux comparten un destino JVM; el proyecto no declara soporte Android/iOS.

### Entrega conforme a la rúbrica

- `entrega/Documentacion_proyecto.docx`: problema, propuesta, arquitectura, seguridad y memoria, uso, pruebas, trazabilidad de los seis criterios y preguntas de defensa.
- `entrega/Presentacion_5_diapositivas.pptx`: cinco diapositivas editables con notas. Incluye resultados medidos y notas para la exposición.
- `entrega/Guion_video.docx`: narración y pautas para grabar con tu voz. Guarda el resultado como `entrega/Video_presentacion.mp4`.

El código está compilado y validado en ambos sistemas, con mediciones reales, documentación y cinco diapositivas. Falta grabar el video con voz propia y ensayar la demostración. La calificación final corresponde al docente.

## Registro y recuperación manual

Cada movimiento crea `revision-NNNN/manifest.jsonl`. Cada línea incluye una fase:

- `planned`: intención de mover; todavía no confirma una copia completa.
- `copied`: copia verificada y sincronizada; puede existir aún el original.
- `moved`: el original se retiró y la copia está en la ruta `target`.

Si ocurre una interrupción, revisa qué rutas existen y compara su contenido antes de actuar. Para restaurar un movimiento terminado, copia `target` a `source` con el administrador de archivos **sin sobrescribir archivos existentes** y verifica la copia antes de retirar el archivo de revisión. No hay restauración automática en esta versión. Un fallo entre retirar el original y escribir `moved` puede dejar el último evento en `copied`; por eso el registro se interpreta junto al estado real del sistema de archivos.

## Límites

- Solo duplicados exactos, no similitud visual, versiones ni semántica de documentos.
- El espacio mostrado es lógico: enlaces duros, compresión y deduplicación del sistema de archivos pueden cambiar el espacio físico recuperable.
- No ofrece transacciones atómicas para múltiples archivos ni protege contra modificaciones concurrentes maliciosas. Debe usarse en carpetas estables y confiables.
- Las copias de revisión conservan el contenido; no se promete preservar ACL, flujos alternativos, atributos extendidos ni marcas de tiempo.
- La verificación byte a byte y el movimiento no se paralelizan. Se conserva un informe en memoria; carpetas con millones de archivos requieren trabajo adicional.
- Las pruebas de permisos y de interfaz requieren ejecución en un equipo con las herramientas y permisos apropiados.

## Estructura

- `engine/`: biblioteca Rust, CLI JSON y pruebas.
- `app/src/commonMain/`: modelos y pantalla compartida.
- `app/src/desktopMain/`: procesos y ventana JVM.
- `app/src/commonTest/`: pruebas de lógica funcional.
- `scripts/`: entorno, compilación Linux, datos de ejemplo y benchmark.
- `.github/workflows/build.yml`: compilación y pruebas en Windows y Linux, al ejecutarse en GitHub.

