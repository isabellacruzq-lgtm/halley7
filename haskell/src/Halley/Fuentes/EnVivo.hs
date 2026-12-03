-- | en-vivo.jsonl: lecturas que el simulador de Julia envía en tiempo real.
--
-- Cada línea es un JSON como los que manda Julia, por ejemplo:
--
--   {"id":"...","origen":"SIMULADA_EN_VIVO","fecha_hora":"2026-12-02T20:15:03.123Z",
--    "tipo":"tarjeta","tarjeta":"IV-07","puerta":"P4","modulo":"LAB-B",
--    "modulo_destino":"GEN","resultado":"OK"}
--
-- Hay tres tipos de lectura: "tarjeta", "presencia" y "temperatura".
-- Las lecturas se integran en la misma línea de tiempo que las seis fuentes del
-- caso, con las mismas reglas (la tarjeta se valida igual que en tarjetas.csv).
-- Las fechas son horas reales de hoy, no del caso histórico: así se distinguen.
module Halley.Fuentes.EnVivo
  ( registrosEnVivo
  , analizarEnVivo
  ) where

import Data.List (isSuffixOf)
import Halley.Fuentes.Tarjetas (usoDeTarjeta)
import Halley.Json (Json, campo, comoNumero, comoTexto, parsearJson)
import Halley.Referencia (modulosDe)
import Halley.Texto (lineasArchivo, recortar)
import Halley.Tiempo (intervaloExacto, parsearISO)
import Halley.Tipos

-- | Cada línea no vacía es un registro (no hay cabecera).
registrosEnVivo :: String -> [Registro]
registrosEnVivo = zipWith (Registro EnVivo) [1 ..] . filter (not . null . recortar) . lineasArchivo

analizarEnVivo :: Contexto -> Registro -> Analisis
analizarEnVivo ctx reg = case parsearJson (regCrudo reg) of
  Left err -> soloProblemas [problema reg Corrupto ("La lectura en vivo no es un JSON válido: " ++ err)]
  Right obj -> case texto "tipo" obj of
    Just "tarjeta"     -> tarjeta obj
    Just "presencia"   -> presencia obj
    Just "temperatura" -> temperatura obj
    Just otro          -> soloProblemas [problema reg Otro ("Tipo de lectura desconocido: '" ++ otro ++ "'")]
    Nothing            -> soloProblemas [problema reg Incompleto "La lectura no indica su 'tipo'"]
  where
    modulos = modulosDe (ctxEstacion ctx)

    texto nombre obj = campo nombre obj >>= comoTexto

    -- Julia manda "2026-12-02T20:15:03.123Z"; la integración trabaja con "2026-12-02T20:15:03".
    horaDe obj = texto "fecha_hora" obj >>= \fh -> fmap (const (sinFraccion fh)) (parsearISO (sinFraccion fh))
    sinFraccion fh = quitarZ (takeWhile (/= '.') fh)
    quitarZ fh = if "Z" `isSuffixOf` fh then init fh else fh

    sinHora = soloProblemas [problema reg FormatoHora "La lectura no trae una fecha_hora ISO válida"]

    tarjeta obj = case (horaDe obj, texto "tarjeta" obj, texto "puerta" obj, texto "modulo" obj,
                        texto "modulo_destino" obj, texto "resultado" obj) of
      (Nothing, _, _, _, _, _) -> sinHora
      (Just fh, Just t, Just p, Just de, Just hacia, Just r) -> usoDeTarjeta ctx reg fh t p de hacia r
      _ -> soloProblemas [problema reg Incompleto "Lectura de tarjeta sin tarjeta, puerta, módulo, módulo_destino o resultado"]

    presencia obj = case (horaDe obj, texto "modulo" obj, campo "valor" obj >>= comoNumero) of
      (Nothing, _, _) -> sinHora
      (Just fh, Just m, Just n)
        | m `notElem` modulos -> soloProblemas [problema reg Otro ("Módulo desconocido: '" ++ m ++ "'")]
        | n < 0 || n /= fromInteger (round n) -> soloProblemas [problema reg Corrupto ("Número de personas inválido: " ++ show n)]
        | otherwise -> conInstante fh (\i -> (eventoBase reg ConteoPresencia (intervaloExacto i))
            { evModulo = Just m, evValor = Just n
            , evDetalle = show (round n :: Integer) ++ " personas en " ++ m ++ " (en vivo)" })
      _ -> soloProblemas [problema reg Incompleto "Lectura de presencia sin módulo o valor"]

    temperatura obj = case (horaDe obj, texto "modulo" obj, campo "valor" obj >>= comoNumero) of
      (Nothing, _, _) -> sinHora
      (Just fh, Just m, Just grados)
        | m `notElem` modulos -> soloProblemas [problema reg Otro ("Módulo desconocido: '" ++ m ++ "'")]
        | otherwise -> conInstante fh (\i -> (eventoBase reg LecturaTemperatura (intervaloExacto i))
            { evModulo = Just m, evValor = Just grados
            , evDetalle = m ++ ": " ++ show grados ++ " °C (en vivo)" })
      _ -> soloProblemas [problema reg Incompleto "Lectura de temperatura sin módulo o valor"]

    -- La hora ya se comprobó en 'horaDe'; aquí solo se construye el evento.
    conInstante fh hacer = maybe sinHora (soloEventos . (: []) . hacer) (parsearISO fh)
