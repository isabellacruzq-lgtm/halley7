# C1 · Integración de evidencia (Haskell)

Responsable: Ethan.

Lee las seis fuentes de `../datos`, valida cada registro y construye **una sola línea de tiempo** con una sola noción de hora (UTC) y una sola noción de identidad (la tarjeta de `personal.csv`). Ningún registro se descarta sin dejar rastro. El resultado es un JSON que recibe Java.

## Requisitos

- GHC 9.x con `runghc` en el PATH (viene con GHCup).
- No necesita paquetes extra: solo usa `base` y `filepath`, que vienen con GHC.
- No hace falta compilar ni generar `.exe`: `runghc` interpreta el código.

Para comprobarlo en PowerShell:

```powershell
ghc --version
runghc --version
```

## Ejecutar

Desde la carpeta `haskell/`:

```powershell
runghc -isrc app/Main.hs --datos ../datos
```

El JSON sale por la salida estándar. Para guardarlo en un archivo:

```powershell
runghc -isrc app/Main.hs --datos ../datos --salida salida.json
```

Códigos de salida: `0` = bien, `1` = no se pudo leer o los archivos de referencia están mal, `2` = argumentos incorrectos. Aunque falle, siempre escribe un JSON con `"ok": false` y el campo `"error"`.

## Pruebas

```powershell
runghc -isrc test/Pruebas.hs
```

Son 45 pruebas: funciones puras (fechas, JSON, identidades) y la integración completa con los archivos reales.

## Cómo lo llama Java (contrato para la rama de integración)

```java
ProcessBuilder pb = new ProcessBuilder("runghc", "-isrc", "app/Main.hs", "--datos", "../datos");
pb.directory(new File("haskell"));
// leer pb.start().getInputStream() como UTF-8 y parsear el JSON
```

Esta parte la escribe la rama de Java. Este componente solo garantiza el formato de salida.

## Estructura

| Archivo | Qué hace |
|---|---|
| `app/Main.hs` | Único lugar con IO: lee los 8 archivos, llama a `integrar` y escribe el JSON |
| `src/Halley/Integracion.hs` | `integrar :: Archivos -> Either String Resultado` (pura). Compone todo |
| `src/Halley/Tipos.hs` | Tipos algebraicos: `Registro`, `Evento`, `Problema`, `Analisis` (es un `Monoid`) |
| `src/Halley/Tiempo.hs` | Fechas y horas UTC, intervalos para horas al minuto o aproximadas |
| `src/Halley/Texto.hs` | Utilidades de texto, normalización y distancia de edición |
| `src/Halley/Json.hs` | JSON propio: parser con combinadores y codificador |
| `src/Halley/Referencia.hs` | `personal.csv` y `estacion.csv` (si están mal, el error es fatal) |
| `src/Halley/Identidad.hs` | Resuelve nombres ("Petrov", "jefe", "Luka") a una persona |
| `src/Halley/Fuentes/*.hs` | Un lector por fuente (tarjetas, radio, energía, presencia, temperatura, bitácora) |
| `src/Halley/Validacion.hs` | Validaciones que cruzan fuentes, encadenadas con `(.)` |
| `src/Halley/Salida.hs` | Convierte el resultado al JSON de salida |
| `test/Pruebas.hs` | Pruebas |
| `ejemplo-salida.json` | Salida real con los datos del anexo A |

## Formato de salida

```json
{
  "ok": true,
  "version_formato": 1,
  "zona_horaria": "UTC",
  "fecha_caso": "2041-06-14",
  "resumen": { "registros": 58, "eventos": 74, "problemas": 11, "por_fuente": [...], "por_motivo": {...} },
  "registros":     [ { "fuente": "tarjetas", "numero": 1, "contenido_crudo": "..." } ],
  "linea_tiempo":  [ { "id": "E001", "fuente": "...", "registro": 1, "tipo": "TARJETA",
                       "desde": "2041-06-14T00:12:04Z", "hasta": "...", "precision": "EXACTA",
                       "persona": "IV-07", "persona_nombre": "...", "identidad": "CONFIRMADA",
                       "tarjeta": "IV-07", "modulo": "DOR", "modulo_destino": "LAB-A", "puerta": "P2",
                       "resultado": "OK", "valor": null, "detalle": "...", "menciona": [] } ],
  "problemas":     [ { "fuente": "tarjetas", "registro": 5, "motivo": "DUPLICADO", "detalle": "...",
                       "relacionado": { "fuente": "tarjetas", "registro": 4 }, "se_uso": false } ],
  "alias_personas": [ { "alias": "jefe", "persona": "JS-01", "fuente": "radio", "registro": 6, "confianza": "CONFIRMADA", "nota": "..." } ],
  "alias_modulos":  [ { "alias": "LAB_B", "modulo": "LAB-B", "fuente": "presencia", "registro": 4, "nota": "..." } ]
}
```

- Cada registro se identifica por `(fuente, numero)`. Java guarda `registros` en `evidencia_original` y con ese par enlaza eventos, problemas y alias.
- `motivo` usa los mismos valores que el ENUM de `registro_invalido` en MySQL.
- `precision`: `EXACTA` (al segundo), `MINUTO` (`desde`–`hasta` cubre el minuto), `APROXIMADA` (±5 min) y `DIA` (solo se conoce la fecha).
- `identidad`: `CONFIRMADA`, `PROBABLE` (nombre parecido, no confirmado) o `INCIERTA` (tarjeta reportada perdida: no se sabe quién la usó).

## Decisiones (para la bitácora)

- **Fecha del caso**: es la fecha más frecuente en las horas ISO de `tarjetas.csv` y `energia.json`. Se usa en `presencia.csv` (solo trae hora) y en `bitacora.txt` (trae día sin año).
- **Horas no exactas**: la radio y la presencia van al minuto. Se guardan como intervalo, no se inventan segundos.
- **Duplicados**: se usa el primero. La copia queda como `DUPLICADO` apuntando al original.
- **Identidad**: el orden es nombre completo, apellido, nombre de pila, cargo ("jefe") y nombre parecido. "Luka" se asigna a Lucas Petrov solo como `PROBABLE`. "Doc" y "la doctora" no se resuelven porque son ambiguos.
- **Contradicciones**: no se borra ninguna de las dos versiones. Se marcan, se relacionan entre sí y C2 decide qué se puede afirmar.
- **Alternativa descartada**: usar `aeson` para el JSON. Se descartó para no depender de Cabal en Windows y para que el parser sea parte del trabajo funcional (combinadores `Functor`/`Applicative`/`Monad`/`Alternative`).
