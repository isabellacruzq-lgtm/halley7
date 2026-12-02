# C4 — Atención simultánea de varios investigadores (Java)

Responsable: Ethan · Rama: `feature/concurrencia-java` · Paquete: `halley7.concurrencia`

## 1. Qué hace

- Varios investigadores hacen preguntas **al mismo tiempo**; cada pregunta se responde ejecutando el motor **Prolog** (C2). Java no repite ninguna regla de deducción: solo lo lanza, le envía la pregunta en JSON y lee la respuesta en JSON.
- Cada consulta usa **una versión fija de la evidencia** (un "snapshot" del `salida.json` de Haskell). Si llega evidencia nueva mientras tanto, esa consulta no se entera; las consultas posteriores usan la versión nueva.
- Se guarda en MySQL quién preguntó, la pregunta, la respuesta, la fecha, el estado y la versión usada. Se pueden recuperar después.
- Un investigador puede pedir **alertas**: cuando llega una versión nueva se vuelve a preguntar a Prolog y, si la respuesta cambió, se guarda una alerta (nunca duplicada).
- Un error en una consulta queda registrado en esa consulta y no afecta a las demás.

## 2. Requisitos e instalación

1. Lo del proyecto: Java 17, Maven, MySQL, SWI-Prolog (`swipl` en el PATH), y `config/config.properties` con tu usuario/clave de MySQL (copiado de `config/config.properties.example`).
2. Instalar las tablas de C4 (después de `db/database.sql`):

   ```powershell
   mysql -u root -p halley7 < db/c4_concurrencia.sql
   ```

   El script **no modifica ni borra** ninguna tabla existente; solo agrega `c4_version_evidencia`, `c4_consulta` y `c4_alerta` y reutiliza la tabla `investigador`.
   Si usas el usuario limitado `halley7_app`, descomenta los `GRANT` del final del script.
3. Configuración opcional en `config/config.properties` (hay valores por defecto): `prolog.comando=swipl`.

### Por qué tablas nuevas y no `consulta`/`respuesta`/`alerta`

| Tabla existente | Por qué no sirve para C4 |
|---|---|
| `respuesta` | exige `id_version` de `version_linea_tiempo`, que a su vez exige filas reales de `evidencia_original` con su cadena de hashes (eso pertenece a C5), y tiene triggers que prohíben actualizar. C4 trabaja con copias del JSON de Haskell. |
| `consulta` | no tiene estado (EN_CURSO / ERROR) ni la versión usada. |
| `alerta` | `id_evidencia_nueva` es obligatorio y apunta a `evidencia_original`; C4 alerta por *versión* de evidencia, no por un registro suelto. |

## 3. Cómo se ejecuta

**Pruebas** (desde la carpeta `java/`):

```powershell
mvn test
```

Las pruebas de C4 necesitan MySQL encendido, `swipl` instalado y un usuario de `config.properties` que pueda crear bases (por ejemplo `root`). **No usan tu base `halley7`**: crean y vacían su propia base `halley7_test_c4`.

**Ejemplo funcional** (dos investigadores, evidencia que llega durante una consulta y alertas), desde `java/`:

```powershell
mvn -q compile org.codehaus.mojo:exec-maven-plugin:3.1.0:java -Dexec.mainClass=halley7.concurrencia.Demo
```

Salida real de una ejecución (los tiempos son segundos desde el inicio; la demo añade una pausa de 1,5 s por consulta solo para que se vea la simultaneidad):

```text
=== Escena 1: dos investigadores, la misma pregunta, al mismo tiempo (versión 1) ===
  0.21s   [consulta-1] empieza a consultar con la versión 1
  0.21s   [consulta-2] empieza a consultar con la versión 1
  1.87s   [consulta-2] terminó la versión 1 -> desconocido
  1.87s   [consulta-1] terminó la versión 1 -> desconocido

=== Escena 2: llega evidencia nueva MIENTRAS Beto consulta ===
  1.94s   [consulta-3] empieza a consultar con la versión 1
  1.94s   llegó la evidencia completa: ahora la versión actual es la 2
  3.59s   [consulta-3] terminó la versión 1 -> desconocido      <- conserva la versión 1
  3.60s   [consulta-4] empieza a consultar con la versión 2
  5.21s   [consulta-4] terminó la versión 2 -> verdadero        <- la consulta nueva usa la 2

=== Escena 3: alertas ===
  alertas nuevas al reevaluar la versión 2: 1
  ALERTA para Ana (demo): Consulta #1: la respuesta pasó de 'desconocido' a 'verdadero' con la versión 2 de la evidencia.
  reevaluar la misma versión otra vez: 0 alertas nuevas (no se duplica)
```

La pregunta es `ubicacion` de `IV-07` en `GEN` a las 01:20:33. La versión 1 es la evidencia de Haskell **sin** el pase de tarjeta `E008`; la versión 2 es la completa.

## 4. Cómo usarlo desde otro código (integración con `iniciar.bat`)

```java
Conexiones bd = ConexionBD::obtenerConexion;
GestorEvidencia gestor = new GestorEvidencia(Path.of("versiones-evidencia"));
gestor.publicar(Path.of("haskell/salida.json"));            // versión 1 (cada vez que Haskell genere evidencia nueva: otra llamada)

MotorProlog prolog = new MotorProlog("swipl", Path.of("prolog"), Path.of("datos"), Duration.ofSeconds(60), gestor);
ConsultaRepository consultas = new ConsultaRepository(bd);
ServicioConsultas servicio = new ServicioConsultas(gestor, prolog, consultas, 4);
ServicioAlertas alertas = new ServicioAlertas(prolog, consultas, new AlertaRepository(bd), 2);
alertas.escuchar(gestor);                                    // cada versión nueva reevalúa las alertas sola

Investigador ana = new InvestigadorRepository(bd).crear("Ana", "Agencia");
Consulta c = servicio.consultar(ana, "{\"tipo\":\"energia\",\"modulo\":\"COM\",\"hora\":\"2041-06-14T02:00:00Z\"}", true).get();
```

`consultar()` devuelve un `CompletableFuture`: quien pregunta no se queda bloqueado hasta que decida llamar a `get()`.

## 5. Las clases (qué hace cada una)

| Clase | Responsabilidad |
|---|---|
| `GestorEvidencia` | Administra las versiones: copia cada `salida.json` nuevo a `v<N>/salida.json` (solo lectura), calcula su SHA-256, avisa a los oyentes. |
| `VersionEvidencia` | Datos de una versión: número, archivo, huella, fecha (inmutable). |
| `MotorConsultas` | Interfaz: "dada una versión y una pregunta, devuelve una respuesta". Permite usar un motor falso en las pruebas. |
| `MotorProlog` | Implementa `MotorConsultas` con `ProcessBuilder`: ejecuta `swipl -q -s main.pl -- <versión> <datos>`, envía la pregunta por stdin, lee el JSON de stdout, controla el tiempo máximo y comprueba la huella de la versión antes de consultar. |
| `RespuestaConsulta` | Interpreta la respuesta JSON de Prolog (`estado`, `justificacion`, `evidencia`, `datos`) y calcula la *huella* para comparar respuestas. |
| `ServicioConsultas` | Pool de hilos (`ExecutorService`) + `CompletableFuture`: asigna la versión, registra la consulta, llama al motor, guarda el resultado o el error. |
| `ConsultaRepository` | JDBC (`PreparedStatement`) sobre `c4_consulta` y `c4_version_evidencia`. |
| `InvestigadorRepository` | Crea/busca investigadores en la tabla existente `investigador`. |
| `Consulta` | Una pregunta con su estado (`PENDIENTE`, `EN_CURSO`, `COMPLETADA`, `ERROR`), versión y respuesta. |
| `ServicioAlertas` | Reevalúa las consultas suscritas cuando llega una versión nueva, compara y crea alertas. Usa su propio pool de hilos. |
| `AlertaRepository` / `Alerta` | Guardan y recuperan alertas (`c4_alerta`). |
| `Conexiones` | Entrega una conexión JDBC nueva cada vez (nunca compartida). |
| `Json` | Lector/escritor JSON mínimo (sin librerías). |
| `ConsultaException` | Error al responder una consulta. |
| `Demo` | Ejemplo ejecutable. |

## 6. Cómo se garantizan la concurrencia y la consistencia

- **Versión asignada al preguntar.** `ServicioConsultas.consultar()` lee `gestor.actual()` en el mismo instante en que se pregunta, antes de entregar el trabajo al pool. Aunque la consulta espere turno o tarde, su versión ya está decidida.
- **Archivos inmutables.** Una versión se escribe completa en un archivo temporal, se mueve a su lugar (`ATOMIC_MOVE`) y se marca solo lectura; nunca se vuelve a escribir. Una versión nueva es *otro* archivo. Antes de consultar, `MotorProlog` verifica que el SHA-256 siga igual.
- **Nada compartido que cambie.** Cada consulta tiene su propia conexión JDBC (se abre y se cierra en cada operación), su propio proceso Prolog y su propia copia de la versión. El único dato compartido es "cuál es la versión actual" (`volatile`), y publicar una versión está protegido con `synchronized`.
- **No se bloquea el sistema.** Las consultas corren en un pool de hilos y `consultar()` devuelve de inmediato; una consulta lenta ocupa un hilo, no a todos. Las alertas usan un pool distinto, así reevaluar no frena las consultas normales. Prolog tiene un tiempo máximo (`MotorProlog`) y los procesos se destruyen si se pasan.
- **Aislamiento de errores.** Todo error (Prolog, JSON inválido, tiempo agotado, error inesperado) se captura dentro de la consulta y queda en su fila como `ERROR`.
- **Consistencia.** Misma pregunta + misma versión ⇒ mismo archivo de entrada ⇒ misma respuesta de Prolog (comprobado con Prolog real).
- **Sin alertas duplicadas.** Se compara la huella (estado + evidencia + datos) con la última respuesta conocida; si es igual no se crea nada. Además, la base tiene `UNIQUE (id_consulta, version_nueva)`.

## 7. Pruebas

| Archivo | Qué comprueba |
|---|---|
| `ConcurrenciaTest` | Dos investigadores a la vez (con `CountDownLatch`: ambas consultas esperan *dentro* del motor a que la otra también esté dentro, así la prueba falla si se ejecutan una tras otra); misma pregunta ⇒ misma respuesta; evidencia nueva durante una consulta (conserva la v1, las nuevas usan la v2, el motor lee el archivo *después* de publicar la v2); registro y recuperación de consultas por investigador; errores aislados; una consulta detenida no bloquea otras; alertas (cambio ⇒ alerta, sin cambio ⇒ nada, sin duplicados, sin bloquear consultas, un fallo no impide las demás); reinicio; 40 consultas simultáneas sin mezclar datos. |
| `IntegracionPrologTest` | Lo mismo con **Prolog real**, la evidencia real de Haskell (`haskell/ejemplo-salida.json`) y MySQL: la respuesta cambia de `desconocido` a `verdadero` al llegar `E008` y se genera una sola alerta; evidencia irrelevante (temperaturas) no genera alerta. |
| `MotorPrologTest` | Comunicación real con `swipl`: respuestas válidas, determinismo, versión alterada rechazada, comando inexistente, tiempo máximo. |
| `GestorEvidenciaTest` | Versiones numeradas, inmutabilidad, contenido repetido, evidencia inválida, reapertura. |
| `JsonTest` | El lector/escritor JSON. |

Las esperas usan `CountDownLatch` y `Future.get(tiempo)`; no se usa `Thread.sleep` para demostrar simultaneidad.

## 8. Qué se verificó y qué no

Verificado ejecutando: las 34 pruebas pasan (3 ejecuciones seguidas), con SWI-Prolog 9.0.4 real, la evidencia real de Haskell y MariaDB 10.11 con su driver JDBC; y la demo completa. También se compiló con `--release 17`.

No verificado: `mvn test` no se pudo ejecutar donde se desarrolló (Maven sin acceso a internet), así que las pruebas se ejecutaron con el lanzador de consola de JUnit; y no se probó con **MySQL 8 + Connector/J 8.4** (el que usa el proyecto), solo con MariaDB. El SQL usa únicamente características comunes, pero conviene que la primera ejecución en tu PC lo confirme.

## 9. Limitaciones

- Solo se versiona `salida.json` (la evidencia de Haskell). `personal.csv` y `estacion.csv` son datos de referencia fijos que Prolog lee de `datos/`.
- Si Prolog no puede cargar el archivo, devuelve `desconocido` con el mensaje de error en la justificación (así lo define C2); Java lo guarda como respuesta, no como `ERROR`.
- En un sistema con una locale no UTF-8, `swipl` escribe avisos de codificación por stderr; no afectan al resultado (Java solo lee stdout).

## 10. Comandos Git

```powershell
git switch develop
git pull origin develop
git fetch --all
git switch -c feature/concurrencia-java

git add db/c4_concurrencia.sql
git commit -m "feat(database): agregar tablas de versiones, consultas y alertas de C4"

git add java/src/main/java/halley7/concurrencia
git commit -m "feat(java): implementar consultas concurrentes con versiones de evidencia y alertas"

git add java/src/test/java/halley7/concurrencia
git commit -m "test(java): agregar pruebas de concurrencia, versiones y alertas"

git add java/C4-concurrencia.md
git commit -m "docs: documentar funcionamiento del componente C4"

git push -u origin feature/concurrencia-java
```

## 11. Actualizar la evidencia ejecutando Haskell

`EjecutorHaskell` lanza el componente C1 (`runghc -isrc app/Main.hs --datos ../datos --salida <temporal>`) y
`ActualizadorEvidencia` publica el resultado como versión nueva **solo si el contenido cambió**.

```java
EjecutorHaskell haskell = new EjecutorHaskell("runghc", Path.of("../haskell"), Path.of("../datos"), Duration.ofSeconds(120));
ActualizadorEvidencia actualizador = new ActualizadorEvidencia(haskell, gestor);

gestor.alPublicar(v -> alertas.reevaluar(v));      // evidencia nueva -> se reevalúan las consultas con alertas
ActualizadorEvidencia.Resultado r = actualizador.actualizar();   // una vez
actualizador.vigilar(Duration.ofMinutes(1));       // o cada minuto, en un hilo aparte
```

- Si Haskell falla (datos dañados, no instalado, tarda demasiado) **no se publica nada**: la versión actual sigue intacta y las consultas siguen funcionando.
- Dos `actualizar()` a la vez se ponen en fila: nunca corren dos Haskell juntos ni se publica dos veces lo mismo.
- Requiere `runghc` en el PATH. Pruebas: `ActualizadorEvidenciaTest` (Haskell real, sin MySQL).
