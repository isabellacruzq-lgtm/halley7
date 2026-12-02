-- | C1: integra las seis fuentes en una única línea de tiempo.
--
-- 'integrar' es una función PURA: recibe el texto de los ocho archivos y
-- devuelve el resultado (o un error fatal si los archivos de referencia
-- no sirven). Leer y escribir archivos queda en app/Main.hs.
module Halley.Integracion
  ( Archivos (..)
  , Resultado (..)
  , integrar
  , fechaDelCaso
  ) where

import Data.List (group, sort, sortOn)
import Data.Maybe (fromMaybe, mapMaybe)
import Halley.Fuentes.Bitacora
import Halley.Json (campo, comoTexto, parsearJson)
import Halley.Fuentes.Comun
import Halley.Fuentes.Energia
import Halley.Fuentes.EnVivo
import Halley.Fuentes.Presencia
import Halley.Fuentes.Radio
import Halley.Fuentes.Tarjetas
import Halley.Fuentes.Temperatura
import Halley.Referencia
import Halley.Texto (dividir, lineasArchivo)
import Halley.Tiempo
import Halley.Tipos
import Halley.Validacion (validarCruzado)

-- | El contenido (texto) de los ocho archivos y, si existe, el de las lecturas en vivo.
data Archivos = Archivos
  { arPersonal    :: String
  , arEstacion    :: String
  , arTarjetas    :: String
  , arRadio       :: String
  , arEnergia     :: String
  , arPresencia   :: String
  , arTemperatura :: String
  , arBitacora    :: String
  , arVivo        :: String   -- ^ lecturas en vivo (JSON, una por línea); "" si no hay
  }

data Resultado = Resultado
  { resEstacion  :: Estacion
  , resFecha     :: Fecha
  , resRegistros :: [Registro]   -- ^ TODOS los registros originales, sin tocar
  , resAnalisis  :: Analisis     -- ^ eventos ordenados + problemas + alias
  }

integrar :: Archivos -> Either String Resultado
integrar ar = do
  personas <- parsearPersonal (arPersonal ar)
  puertas <- parsearEstacion (arEstacion ar)
  fecha <- maybe (Left "No se pudo deducir la fecha del caso (no hay horas ISO válidas en tarjetas.csv ni energia.json)")
                 Right (fechaDelCaso ar)
  let ctx = Contexto (Estacion personas puertas) fecha
      (cabRadio, regRadio) = registrosConContinuacion Radio esInicioRadio (arRadio ar)
      (_, regBitacora) = registrosConContinuacion Bitacora esInicioBitacora (arBitacora ar)
      fechaDeRadio = fromMaybe fecha (cabRadio >>= fechaRadio)

      registros = concat
        [ snd (registrosCsv Tarjetas (arTarjetas ar))
        , regRadio
        , registrosEnergia (arEnergia ar)
        , snd (registrosCsv Presencia (arPresencia ar))
        , snd (registrosCsv Temperatura (arTemperatura ar))
        , regBitacora
        , registrosEnVivo (arVivo ar)
        ]

      -- Las copias exactas no se analizan, pero quedan registradas.
      (unicos, duplicados) = quitarDuplicados registros

      analizar r = case regFuente r of
        Tarjetas    -> analizarTarjeta ctx r
        Radio       -> analizarRadio fechaDeRadio ctx r
        Energia     -> analizarEnergia ctx r
        Presencia   -> analizarPresencia ctx r
        Temperatura -> analizarTemperatura ctx r
        Bitacora    -> analizarBitacora ctx r
        EnVivo      -> analizarEnVivo ctx r

      porRegistro = foldMap analizar unicos
      analisis = validarCruzado
                   (porRegistro <> soloProblemas (duplicados ++ consistenciaDias ctx regBitacora))

  pure Resultado
    { resEstacion = ctxEstacion ctx
    , resFecha = fecha
    , resRegistros = registros
    , resAnalisis = analisis
        { anEventos = ordenarLinea (anEventos analisis)
        , anProblemas = sortOn (\p -> (prRegistro p, prMotivo p)) (anProblemas analisis)
        }
    }

-- | Orden de la línea de tiempo: por hora de inicio y, si empatan,
-- por fuente y número de registro (así el orden es siempre el mismo).
ordenarLinea :: [Evento] -> [Evento]
ordenarLinea = sortOn (\e -> (desde (evIntervalo e), evOrigen e, evTipo e, evModulo e))

-- | La fecha del caso es la más frecuente entre las horas ISO completas de
-- tarjetas.csv y energia.json. Se usa para fuentes que solo dan la hora
-- (presencia) o el día sin año (bitácora).
fechaDelCaso :: Archivos -> Maybe Fecha
fechaDelCaso ar = case sortOn (negate . length) (group (sort fechas)) of
  ((f : _) : _) -> Just f
  _ -> Nothing
  where
    fechas = map fechaDe (mapMaybe parsearISO candidatos)
    candidatos =
      [ head (dividir ',' l) | l <- drop 1 (lineasArchivo (arTarjetas ar)) ]
      ++ [ ts | r <- registrosEnergia (arEnergia ar)
              , Right obj <- [parsearJson (regCrudo r)]
              , Just ts <- [campo "ts" obj >>= comoTexto] ]
