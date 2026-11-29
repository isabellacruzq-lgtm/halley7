-- | temperatura.csv: epoch,sensor,celsius  (epoch en segundos, UTC)
module Halley.Fuentes.Temperatura
  ( analizarTemperatura
  ) where

import Data.List (isPrefixOf)
import Halley.Referencia (modulosDe)
import Halley.Texto (dividir, leerDecimal, leerNatural, recortar)
import Halley.Tiempo
import Halley.Tipos

analizarTemperatura :: Contexto -> Registro -> Analisis
analizarTemperatura ctx reg = case map recortar (dividir ',' (regCrudo reg)) of
  [epoch, sensor, celsius] -> case (leerNatural epoch, leerDecimal celsius, moduloDeSensor sensor) of
    (Nothing, _, _) -> soloProblemas [problema reg FormatoHora ("Epoch inválido: '" ++ epoch ++ "'")]
    (_, Nothing, _) -> soloProblemas [problema reg Corrupto ("Temperatura no numérica: '" ++ celsius ++ "'")]
    (_, _, Nothing) -> soloProblemas [problema reg Otro ("Sensor desconocido: '" ++ sensor ++ "'")]
    (Just s, Just grados, Just modulo) ->
      let instante = desdeEpoch s
          evento = (eventoBase reg LecturaTemperatura (intervaloExacto instante))
            { evModulo = Just modulo, evValor = Just grados
            , evDetalle = sensor ++ ": " ++ show grados ++ " °C" }
          fueraDeFecha =
            [ Problema (refDe reg) FormatoHora
                ("El epoch corresponde a " ++ formatearISO instante ++ ", fuera de la fecha del caso") Nothing True
            | fechaDe instante /= ctxFecha ctx ]
      in Analisis [evento] fueraDeFecha [] []
  campos -> soloProblemas [problema reg Corrupto ("Se esperaban 3 campos y hay " ++ show (length campos))]
  where
    -- "T-ALM" -> "ALM", solo si el módulo existe
    moduloDeSensor s
      | "T-" `isPrefixOf` s && drop 2 s `elem` modulosDe (ctxEstacion ctx) = Just (drop 2 s)
      | otherwise = Nothing
