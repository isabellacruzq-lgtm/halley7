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
   - Java 17 o superior y Maven (`mvn`; no está en winget: descárgalo de https://maven.apache.org/download.cgi, descomprímelo y agrega su carpeta `bin` al PATH)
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
