# halley 7
Proyecto Final de Paradigmas de Programación

# Integrantes:
Isabella Cruz Quintero
Ethan Jacobo Lopez Marulanda

# Docente
John Harold Morales Velez

## Cómo iniciar el sistema

Todo el sistema se arranca con un único archivo: **`iniciar.bat`** (doble clic, o `iniciar.bat` desde la carpeta del proyecto).

### Antes de la primera vez

1. **MySQL Server** instalado y encendido (y MySQL Workbench para administrarlo).
2. **Programas** (el script comprueba que estén y te dice cuál falta):
   - Java 17 o superior y Maven (`mvn`)
   - SWI-Prolog (`swipl`)
   - Haskell GHC (`runghc`)
3. **Base de datos**: en MySQL Workbench ejecuta, en este orden, `db/database.sql` y `db/c4_concurrencia.sql`.
4. **Clave de MySQL**: `iniciar.bat` crea `config/config.properties` a partir del ejemplo y lo abre; escribe tu usuario y clave. Ese archivo no se sube a Git.

### Qué hace `iniciar.bat`

Comprueba los programas y la configuración, y arranca el programa principal de Java. Java comprueba MySQL, **ejecuta Haskell** para integrar la evidencia, y muestra un menú de consola donde cada consulta se responde ejecutando **Prolog**. No hace falta lanzar nada a mano por cada lenguaje.

Menú: hacer una consulta, ver consultas anteriores, ver alertas, actualizar la evidencia, ver el estado.

### Estado de la integración

| Parte | Estado en `iniciar.bat` |
|---|---|
| C1 Haskell (integración de evidencia) | integrado: Java lo ejecuta |
| C2 Prolog (consultas) | integrado: Java lo ejecuta en cada consulta |
| C4 Java (consultas simultáneas, versiones, alertas) | integrado |
| C3 Julia (lecturas en vivo por HTTP) | **pendiente**: falta el servidor HTTP en Java |
| C5 Custodia | **pendiente** de conectar al menú (vive en `custodia-java/`) |
| C6 Informes | **pendiente** de conectar al menú (vive en `informes-java/`) |

## Lecturas en vivo (Julia -> Java -> Haskell)

Al abrir el menú, Java escucha en `http://127.0.0.1:8080/api/evidencia` (puerto configurable con `recepcion.puerto` en `config.properties`).

- `POST` con una lectura JSON (el formato de `julia/`). Responde `201 {"aceptado":true,"id":"..."}` **después** de guardarla en disco; si el `id` ya llegó, responde `200` con `"duplicado":true` y no la guarda otra vez. JSON inválido, `origen` distinto de `SIMULADA_EN_VIVO` o `tipo` desconocido: `400`.
- Las lecturas se guardan en `evidencia-vivo/en-vivo.jsonl` (una por línea; no está en Git). Los archivos de `datos/` no se tocan.
- Tras cada lectura nueva, Java vuelve a ejecutar Haskell con `--vivo evidencia-vivo/en-vivo.jsonl`. Haskell las integra como fuente `en_vivo` junto a las seis del caso, con las mismas reglas. Si el resultado cambió nace una versión nueva (las anteriores no cambian) y se reevalúan las consultas con alertas.
- Menú, opción 6: inicia o detiene el simulador de Julia (necesita `julia` en el PATH y haber hecho `Pkg.instantiate()` una vez, ver `julia/README.md`). Su salida queda en `evidencia-vivo/simulador.log`.
- Probar sin Julia (PowerShell): `curl.exe -X POST http://127.0.0.1:8080/api/evidencia -d "{...}"`.
- Las fechas en vivo son de hoy, no del caso de 2041: los eventos conviven en la línea de tiempo pero no se mezclan con los del caso.
