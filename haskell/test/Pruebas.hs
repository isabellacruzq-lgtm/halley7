-- | Pruebas del componente C1. No usan bibliotecas externas: cada prueba
-- es un nombre y un Bool. Se ejecutan desde la carpeta haskell/ con:
--
--   runghc -isrc test/Pruebas.hs
--
-- Las pruebas de integración leen los archivos reales de ../datos.
module Main (main) where

import Control.Monad (unless)
import Data.List (isInfixOf, sort)
import Halley.Identidad
import Halley.Integracion
import Halley.Json
import Halley.Referencia
import Halley.Texto
import Halley.Tiempo
import Halley.Tipos
import System.Exit (exitFailure)
import System.IO

main :: IO ()
main = do
  hSetEncoding stdout utf8
  archivos <- leerDatos "../datos"
  let resultados = pruebasPuras ++ pruebasIntegracion archivos ++ pruebasEnVivo archivos
  mapM_ mostrar resultados
  let fallidas = [n | (n, False) <- resultados]
  putStrLn ""
  putStrLn (show (length resultados - length fallidas) ++ " de " ++ show (length resultados) ++ " pruebas correctas")
  unless (null fallidas) exitFailure
  where
    mostrar (nombre, ok) = putStrLn ((if ok then "[OK]    " else "[FALLA] ") ++ nombre)

-- ---------------------------------------------------------------------
-- Funciones puras
-- ---------------------------------------------------------------------

pruebasPuras :: [(String, Bool)]
pruebasPuras =
  [ ("epoch 0 es 1970-01-01T00:00:00Z", formatearISO (desdeEpoch 0) == "1970-01-01T00:00:00Z")
  , ("epoch de temperatura.csv cae el 14/06/2041 a la 01:30 UTC",
      formatearISO (desdeEpoch 2254786200) == "2041-06-14T01:30:00Z")
  , ("ISO -> instante -> ISO da lo mismo",
      fmap formatearISO (parsearISO "2041-06-14T02:40:05") == Just "2041-06-14T02:40:05Z")
  , ("hora corrupta '0#:4?:1?' se rechaza", parsearISO "2041-06-14T0#:4?:1?" == Nothing)
  , ("fecha imposible 31/02 se rechaza", parsearISO "2041-02-31T00:00:00" == Nothing)
  , ("hora 25:00 se rechaza", parsearHora ':' "25:00" == Nothing)
  , ("presencia '01.30' se lee como 01:30", parsearHora '.' "01.30" == Just (1, 30))
  , ("intervalo al minuto dura 59 s",
      let Intervalo (Instante a) (Instante b) _ = intervaloMinuto (Fecha 2041 6 14) 1 47 in b - a == 59)
  , ("levenshtein luka/lucas = 2", levenshtein "luka" "lucas" == 2)
  , ("normalizar quita tildes", normalizar " Valcárcel " == "valcarcel")
  , ("leerDecimal '-38.2'", leerDecimal "-38.2" == Just (-38.2))
  , ("leerDecimal rechaza '12.'", leerDecimal "12." == Nothing)
  , ("JSON: leer y volver a escribir", fmap codificar (parsearJson "{\"a\": [1, 2.5, \"x\"], \"b\": null}")
                                         == Right "{\n  \"a\": [1, 2.5, \"x\"],\n  \"b\": null\n}")
  , ("JSON: texto con tildes y comillas", parsearJson "\"Volvi\\u00f3 \\\"ya\\\"\"" == Right (JTexto "Volvió \"ya\""))
  , ("JSON: rechaza basura al final", either (const True) (const False) (parsearJson "{} x"))
  , ("JSON: elementosCrudos separa 2 elementos",
      fmap length (elementosCrudos "registros" "{\"registros\": [ {\"a\": \"]\"}, {\"b\": [1,2]} ]}") == Just 2)
  , ("identidad: 'Petrov' es Lucas Petrov (directo)", esDirecta (resolver "Petrov") "LP-04")
  , ("identidad: 'Marta Ruiz' (nombre completo)", esDirecta (resolver "Marta Ruiz") "MR-03")
  , ("identidad: 'jefe' es alias confirmado de Okafor", esAlias (resolver "jefe") "JS-01" Confirmada)
  , ("identidad: 'Luka' es alias PROBABLE de Petrov", esAlias (resolver "Luka") "LP-04" Probable)
  , ("identidad: 'Zoe' es desconocida", resolver "Zoe" == Desconocida)
  , ("menciones: 'Irene' y 'Kimura'", mencionados personasPrueba "¿Has visto a Irene? Kimura tiene fiebre" == ["IV-07", "AK-05"])
  ]
  where
    resolver = resolverNombre personasPrueba
    esDirecta (Directa p) t = perTarjeta p == t
    esDirecta _ _ = False
    esAlias (PorAlias p c _) t c' = perTarjeta p == t && c == c'
    esAlias _ _ _ = False

personasPrueba :: [Persona]
personasPrueba =
  [ Persona "JS-01" "Tomás Okafor" "Jefe de estación" []
  , Persona "DV-02" "Daniel Vidal" "Médico" []
  , Persona "MR-03" "Marta Ruiz" "Ingeniera eléctrica" []
  , Persona "LP-04" "Lucas Petrov" "Radiooperador" []
  , Persona "AK-05" "Aiko Kimura" "Bióloga" []
  , Persona "IV-07" "Irene Valcárcel" "Glacióloga" []
  ]

-- ---------------------------------------------------------------------
-- Integración con los archivos reales
-- ---------------------------------------------------------------------

pruebasIntegracion :: Archivos -> [(String, Bool)]
pruebasIntegracion ar = case integrar ar of
  Left err -> [("la integración no debe fallar: " ++ err, False)]
  Right res ->
    let regs = resRegistros res
        an = resAnalisis res
        evs = anEventos an
        probs = anProblemas an
        hay fu n motivo = any (\p -> prRegistro p == (fu, n) && prMotivo p == motivo) probs
        cuantos fu = length (filter ((== fu) . regFuente) regs)
        usados = [evOrigen e | e <- evs]
        conProblema = [prRegistro p | p <- probs]
    in
      [ ("fecha del caso = 2041-06-14", resFecha res == Fecha 2041 6 14)
      , ("se leen 13 registros de tarjetas", cuantos Tarjetas == 13)
      , ("se leen 8 mensajes de radio", cuantos Radio == 8)
      , ("se leen 4 registros de energía", cuantos Energia == 4)
      , ("se leen 15 registros de presencia", cuantos Presencia == 15)
      , ("se leen 14 registros de temperatura", cuantos Temperatura == 14)
      , ("se leen 4 entradas de bitácora", cuantos Bitacora == 4)
      , ("el contenido crudo no se modifica",
          any (\r -> regCrudo r == "2041-06-14T0#:4?:1?,AK-0?,P2,DO") regs)
      , ("ningún registro se pierde sin rastro (todos tienen evento o problema)",
          all (\r -> refDe r `elem` usados || refDe r `elem` conProblema) regs)
      , ("tarjetas 5 es DUPLICADO de la 4",
          any (\p -> prRegistro p == (Tarjetas, 5) && prMotivo p == Duplicado && prRelacionado p == Just (Tarjetas, 4)) probs)
      , ("el duplicado no entra a la línea de tiempo", (Tarjetas, 5) `notElem` usados)
      , ("tarjetas 7 es CORRUPTO y no se usa", hay Tarjetas 7 Corrupto && (Tarjetas, 7) `notElem` usados)
      , ("LAB_B se reconoce como alias de LAB-B", hay Presencia 4 Alias)
      , ("'jefe' y 'Luka' quedan como alias", hay Radio 6 Alias && hay Radio 8 Alias)
      , ("LP-04 usada tras reportarse perdida: contradicción e identidad incierta",
          hay Tarjetas 8 Contradictorio
          && any (\e -> evOrigen e == (Tarjetas, 8) && evIdentidad e == Just Incierta) evs)
      , ("la radio dice 'se fue la luz' 7 min después del corte", hay Radio 4 Contradictorio)
      , ("'sin luz aquí en radio' choca con 'RAD continua con baterias'", hay Radio 5 Contradictorio)
      , ("la bitácora 'sin luz' en el comedor SÍ coincide con el corte", not (hay Bitacora 3 Contradictorio))
      , ("el corte afecta a 6 módulos (no a RAD)",
          sort [m | e <- evs, evTipo e == CorteEnergia, Just m <- [evModulo e]] == sort ["COM", "DOR", "LAB-A", "LAB-B", "GEN", "ALM"])
      , ("la línea de tiempo está ordenada por hora",
          let ts = map (desde . evIntervalo) evs in and (zipWith (<=) ts (drop 1 ts)))
      , ("todos los eventos usan módulos de estacion.csv",
          all (maybe True (`elem` modulosDe (resEstacion res)) . evModulo) evs)
      , ("la caída de temperatura del almacén queda entre 01:50 y 01:55",
          [v | e <- evs, evTipo e == LecturaTemperatura, evModulo e == Just "ALM"
             , let h = formatearHora (desde (evIntervalo e)), h == "01:50:00" || h == "01:55:00"
             , Just v <- [evValor e]] == [11.8, 2.9])
      , ("los detalles no inventan identidades en 'la doctora'",
          not (any (\e -> "doctora sigue" `isInfixOf` evDetalle e && "IV-07" `elem` evMenciona e) evs))
      ]

-- ---------------------------------------------------------------------
-- Lecturas en vivo (fuente EnVivo)
-- ---------------------------------------------------------------------

-- Seis lecturas: tres buenas, un módulo que no existe, un JSON roto y una copia exacta.
lecturasVivo :: String
lecturasVivo = unlines
  [ "{\"id\":\"a1\",\"origen\":\"SIMULADA_EN_VIVO\",\"fecha_hora\":\"2026-12-02T20:15:03.123Z\",\"tipo\":\"tarjeta\",\"tarjeta\":\"IV-07\",\"puerta\":\"P4\",\"modulo\":\"LAB-B\",\"modulo_destino\":\"GEN\",\"resultado\":\"OK\"}"
  , "{\"id\":\"a2\",\"origen\":\"SIMULADA_EN_VIVO\",\"fecha_hora\":\"2026-12-02T20:15:05.500Z\",\"tipo\":\"presencia\",\"modulo\":\"GEN\",\"valor\":3}"
  , "{\"id\":\"a3\",\"origen\":\"SIMULADA_EN_VIVO\",\"fecha_hora\":\"2026-12-02T20:15:07.001Z\",\"tipo\":\"temperatura\",\"modulo\":\"ALM\",\"valor\":21.5,\"unidad\":\"C\"}"
  , "{\"id\":\"a4\",\"origen\":\"SIMULADA_EN_VIVO\",\"fecha_hora\":\"2026-12-02T20:15:09.001Z\",\"tipo\":\"presencia\",\"modulo\":\"XXX\",\"valor\":2}"
  , "esto no es json"
  , "{\"id\":\"a1\",\"origen\":\"SIMULADA_EN_VIVO\",\"fecha_hora\":\"2026-12-02T20:15:03.123Z\",\"tipo\":\"tarjeta\",\"tarjeta\":\"IV-07\",\"puerta\":\"P4\",\"modulo\":\"LAB-B\",\"modulo_destino\":\"GEN\",\"resultado\":\"OK\"}"
  ]

pruebasEnVivo :: Archivos -> [(String, Bool)]
pruebasEnVivo base =
  case (integrar base, integrar base { arVivo = lecturasVivo }) of
    (Right sin, Right con) ->
      let evVivo = [e | e <- anEventos (resAnalisis con), fst (evOrigen e) == EnVivo]
          probVivo = [p | p <- anProblemas (resAnalisis con), fst (prRegistro p) == EnVivo]
          delCaso r = [e | e <- anEventos (resAnalisis r), fst (evOrigen e) /= EnVivo]
      in [ ("sin lecturas en vivo no hay registros EnVivo", null [r | r <- resRegistros sin, regFuente r == EnVivo])
         , ("las seis lecturas en vivo quedan como registros, sin tocar", length [r | r <- resRegistros con, regFuente r == EnVivo] == 6)
         , ("las tres lecturas válidas son eventos", length evVivo == 3)
         , ("la hora con milisegundos y Z se interpreta bien", any (\e -> formatearISO (desde (evIntervalo e)) == "2026-12-02T20:15:03Z") evVivo)
         , ("la tarjeta en vivo se valida como la de tarjetas.csv (identidad confirmada)", any (\e -> evTipo e == UsoTarjeta && evPersona e == Just "IV-07" && evIdentidad e == Just Confirmada) evVivo)
         , ("un módulo inexistente, un JSON roto y una copia exacta son problemas", length probVivo == 3 && map prMotivo probVivo == [Otro, Corrupto, Duplicado])
         , ("las lecturas en vivo no cambian los eventos del caso", delCaso sin == delCaso con)
         ]
    _ -> [("la integración con y sin lecturas en vivo funciona", False)]

leerDatos :: FilePath -> IO Archivos
leerDatos dir =
  Archivos <$> l "personal.csv" <*> l "estacion.csv" <*> l "tarjetas.csv" <*> l "radio.txt"
           <*> l "energia.json" <*> l "presencia.csv" <*> l "temperatura.csv" <*> l "bitacora.txt" <*> pure ""
  where
    l nombre = do
      h <- openFile (dir ++ "/" ++ nombre) ReadMode
      hSetEncoding h utf8
      s <- hGetContents h
      length s `seq` hClose h
      return s
