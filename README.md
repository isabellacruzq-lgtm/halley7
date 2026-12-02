# Halley-7 — Sistema forense de la estación

**Proyecto final de Paradigmas del Lenguaje · 2026-03**  
Universidad Autónoma de Manizales  
Docente: John Harold Morales Velez  
Integrantes: Isabella Cruz Quintero - Ethan Jacobo Lopez M.

## 1. Descripción

Halley-7 es un sistema forense que reúne la evidencia de una estación antártica para investigar la desaparición de Irene Valcárcel. Integra registros de diferentes fuentes, permite realizar consultas justificadas y busca conservar la trazabilidad de la evidencia y de las respuestas.

## 2. Capacidades y distribución del trabajo

| Capacidad | Tecnología | Responsable | Estado |
|---|---|---|---|
| C1. Integrar evidencia | Haskell | Ethan | Integrado |
| C2. Responder a investigadores | Prolog | Isabella (implementación) | Integrado |
| C3. Recibir la estación en vivo | Julia | Isabella | Simulador desarrollado; integración pendiente |
| C4. Atender investigadores simultáneos | Java | Ethan | Integrado y probado |
| C5. Custodiar evidencia | Java y MySQL | Isabella | Módulo desarrollado; integración pendiente |
| C6. Producir informes | Java y MySQL | Isabella | Módulo desarrollado; integración pendiente |
| Arranque y coordinación | Java y Batch | Equipo | Arranque inicial funcional |

## 3. Arquitectura y paradigmas

```mermaid
flowchart TD
    D[Ocho archivos del anexo A] --> H[Haskell · C1]
    H -->|JSON| J[Java · coordinación y C4]
    J -->|Pregunta y versión JSON| P[Prolog · C2]
    P -->|Respuesta JSON| J
    J -->|JDBC| M[(MySQL)]
    U[Julia · C3] -. HTTP JSON pendiente .-> J
    J -. Integración pendiente .-> C[Java · C5]
    C --> M
    M --> I[Java · C6]
    J -. Menú pendiente .-> I
```

- **Haskell:** el paradigma funcional facilita transformar, validar y normalizar registros mediante funciones y tipos, separando la lógica de los efectos de lectura y escritura.
- **Prolog:** los hechos, reglas, unificación y búsqueda permiten razonar sobre ubicaciones, permisos y recorridos sin confundir la falta de evidencia con una afirmación falsa.
- **Julia:** genera, valida, almacena temporalmente y transmite lecturas simuladas a una velocidad configurable.
- **Java:** el paradigma orientado a objetos permite separar responsabilidades en clases e interfaces. Coordina procesos, consultas concurrentes, alertas, custodia e informes.
- **MySQL:** conserva información estructurada y permite relacionar investigadores, consultas, versiones y evidencia mediante JDBC.

Las líneas discontinuas del diagrama representan conexiones pendientes de completar o verificar en el sistema principal.

## 4. Requisitos

- Windows 11, Git y Java JDK 17 o superior.
- Apache Maven.
- GHC con `runghc` disponible en PATH.
- SWI-Prolog con `swipl` disponible en PATH.
- Julia y las dependencias del proyecto Julia.
- MySQL Server 8 y MySQL Workbench.

## 5. Instalación y ejecución

Clonar el repositorio y ubicarse en la rama de desarrollo:

```powershell
git clone https://github.com/isabellacruzq-lgtm/halley7.git
cd halley7
git switch develop
```

En MySQL Workbench ejecutar, en este orden, los scripts `db/database.sql`, `db/c4_concurrencia.sql` y `custodia-java/sql/custodia.sql`. Seleccionar el esquema `halley7` antes de ejecutar el último si es necesario. No eliminar una base existente para preparar el sistema.

Crear la configuración local:

```powershell
Copy-Item config/config.properties.example config/config.properties
notepad config/config.properties
```

Configurar `bd.host`, `bd.puerto`, `bd.nombre`, `bd.usuario` y `bd.clave` con los datos locales. No publicar contraseñas ni el archivo de configuración real.

Desde la raíz del repositorio, iniciar el sistema con:

```powershell
.\iniciar.bat
```

El script comprueba Java, Maven, SWI-Prolog y Haskell, y arranca el programa principal. Java comprueba MySQL, ejecuta Haskell y presenta el menú de investigadores. **En el estado actual este comando inicia C1, C2 y C4; el arranque integrado de C3, C5 y C6 todavía está pendiente.**

## 6. Uso del sistema

Ingresar el nombre del investigador. El menú actual permite hacer consultas, revisar el historial, ver alertas, actualizar la evidencia, consultar el estado del sistema y salir.

Ejemplo de consulta de ubicación: seleccionar opción 1 y tipo 1, ingresar `IV-07`, `2041-06-14T01:20:33Z` y `GEN`. El resultado comprobado es `VERDADERO`, con cuatro registros citados. Los identificadores deben escribirse en mayúsculas.

## 7. Comunicación y persistencia

Java ejecuta Haskell y Prolog mediante procesos. Haskell genera un JSON con registros, línea de tiempo, problemas y alias. Java conserva versiones de ese JSON y envía a Prolog la pregunta junto con la ruta de la versión y los datos de referencia. Prolog devuelve estado (`verdadero`, `falso` o `desconocido`), justificación, evidencia y datos.

Julia utiliza HTTP y JSON; conserva lecturas pendientes hasta recibir confirmación. El receptor Java y la publicación de estas lecturas en las versiones consultables están pendientes de integración.

MySQL contiene las entidades del caso y las tablas adicionales `c4_version_evidencia`, `c4_consulta`, `c4_alerta`, `c5_evidencia`, `c5_version` y `c5_consulta`. C5 utiliza SHA-256 y registra correcciones por separado. C6 consulta las tablas de C5 para generar informes HTML. Falta conectar la persistencia de C4 con C5 y verificar la reconstrucción histórica completa con el motor real.

## 8. Fuentes de evidencia

| Archivo | Contenido |
|---|---|
| tarjetas.csv | Usos de tarjetas |
| radio.txt | Transcripciones de radio |
| energia.json | Consumo y cortes eléctricos |
| presencia.csv | Conteo de personas |
| temperatura.csv | Lecturas de temperatura |
| bitacora.txt | Bitácora del jefe |
| personal.csv | Personas y permisos |
| estacion.csv | Puertas y conexiones |

Se conservan registros problemáticos y sus motivos, en lugar de descartarlos silenciosamente. Se distinguen duplicados, contradicciones, registros inválidos e identidades inciertas. Los tiempos se manejan en UTC. La ausencia de registros durante un apagón no demuestra que nadie haya pasado por una puerta.

## 9. Pruebas

Desde la raíz:

```powershell
cd java
mvn test
cd ..
```

Resultado comprobado el 2 de diciembre de 2026: 46 pruebas, 0 fallos, 0 errores y 0 omitidas. Se verificaron concurrencia, versiones, integración con Prolog, ejecución de Haskell y conexión JDBC. También se comprobó el inicio del menú, historial, actualización sin cambios y cierre normal.

Las pruebas de integración completa de los seis componentes y de recepción en vivo quedan pendientes. Cada módulo tiene sus propias instrucciones de ejecución y pruebas.

## 10. Organización del repositorio

```text
halley7/
├── config/          Configuración de conexión
├── datos/           Archivos del anexo A
├── db/              Esquema y scripts SQL
├── haskell/         C1
├── prolog/          C2
├── julia/           C3
├── java/            Coordinación y C4
├── custodia-java/   C5
├── informes-java/   C6
├── iniciar.bat      Script de arranque
└── README.md
```

Se utiliza GitFlow con ramas `main`, `develop` y ramas `feature/` por componente. Los cambios se integran después de comprobar su funcionamiento.

## 11. Decisiones técnicas

| Decisión | Alternativa descartada | Justificación y comprobación |
|---|---|---|
| Coordinar desde Java | Ejecutar cada lenguaje manualmente | El launcher ya ejecuta Haskell y permite consultar Prolog desde el menú. |
| Versiones inmutables | Sobrescribir el JSON de evidencia | Las pruebas de C4 verifican que una consulta conserva su versión y que no se crean duplicados. |
| Usar JSON | Intercambiar resultados como texto libre | Permite conservar campos de respuesta y evidencia de manera estructurada. |

Esta sección resume decisiones técnicas; la bitácora fechada completa, con alternativas y pruebas, se presenta en el informe escrito según la guía.

## 12. Uso de inteligencia artificial

Se utilizó Claude como herramienta de apoyo para consultar dudas, organizar y revisar código, preparar ejemplos y orientar las pruebas. En particular, se empleó IA como apoyo en la preparación y revisión del script de arranque `iniciar.bat`. También se recibió apoyo en el desarrollo y documentación de otros componentes. 
