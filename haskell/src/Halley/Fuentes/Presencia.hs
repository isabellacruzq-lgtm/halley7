-- | presencia.csv: hora;modulo;personas  (hora "HH.MM", sin fecha)
module Halley.Fuentes.Presencia
  ( analizarPresencia
  , normalizarModulo
  ) where

import Data.Char (toUpper)
import Halley.Referencia (modulosDe)
import Halley.Texto (dividir, leerNatural, recortar)
import Halley.Tiempo (intervaloMinuto, parsearHora)
import Halley.Tipos

-- | Devuelve el código oficial de un módulo escrito de otra forma
-- ("LAB_B" -> "LAB-B", "lab-a" -> "LAB-A"), si se puede reconocer.
normalizarModulo :: [String] -> String -> Maybe String
normalizarModulo modulos m
  | candidato `elem` modulos = Just candidato
  | otherwise = Nothing
  where
    candidato = map (toUpper . guion) (recortar m)
    guion c = if c == '_' || c == ' ' then '-' else c

analizarPresencia :: Contexto -> Registro -> Analisis
analizarPresencia ctx reg = case map recortar (dividir ';' (regCrudo reg)) of
  [hora, modulo, personas] -> case parsearHora '.' hora of
    Nothing -> soloProblemas [problema reg FormatoHora ("Hora inválida '" ++ hora ++ "' (se esperaba HH.MM)")]
    Just (h, m) -> conHora (intervaloMinuto (ctxFecha ctx) h m) modulo personas
  campos -> soloProblemas [problema reg Corrupto ("Se esperaban 3 campos separados por ';' y hay " ++ show (length campos))]
  where
    modulos = modulosDe (ctxEstacion ctx)
    usado motivo detalle = Problema (refDe reg) motivo detalle Nothing True

    conHora intervalo "*" "SIN_ENERGIA" =
      Analisis
        [(eventoBase reg PresenciaSinDatos intervalo) { evDetalle = "Sensores de presencia sin energía: no hay conteo en ningún módulo" }]
        [usado Incompleto "Registro sin conteo ('*;SIN_ENERGIA'): los sensores no funcionan sin energía"]
        [] []
    conHora intervalo modulo personas = case leerNatural personas of
      Nothing -> soloProblemas [problema reg Corrupto ("Número de personas inválido: '" ++ personas ++ "'")]
      Just n
        | modulo `elem` modulos -> soloEventos [evento modulo n]
        | Just oficial <- normalizarModulo modulos modulo ->
            Analisis
              [evento oficial n]
              [usado Alias ("Módulo escrito '" ++ modulo ++ "'; se interpreta como " ++ oficial)]
              []
              [AliasModulo modulo oficial (refDe reg) "Detectado en presencia.csv (formato distinto al de estacion.csv)"]
        | otherwise -> soloProblemas [problema reg Otro ("Módulo desconocido: '" ++ modulo ++ "'")]
      where
        evento m n = (eventoBase reg ConteoPresencia intervalo)
          { evModulo = Just m, evValor = Just (fromInteger n)
          , evDetalle = show n ++ (if n == 1 then " persona en " else " personas en ") ++ m }
