-- | energia.json: cada elemento de "registros" es un registro de evidencia.
module Halley.Fuentes.Energia
  ( registrosEnergia
  , analizarEnergia
  ) where

import Halley.Json
import Halley.Referencia (modulosDe)
import Halley.Tiempo (intervaloExacto, parsearISO)
import Halley.Tipos

-- | Corta el archivo en registros conservando el texto original de cada uno.
-- Si no se encuentra el arreglo "registros", todo el archivo queda como un
-- único registro (que después se marcará como corrupto).
registrosEnergia :: String -> [Registro]
registrosEnergia contenido0 = case elementosCrudos "registros" contenido of
  Just elementos -> zipWith (Registro Energia) [1 ..] elementos
  Nothing        -> [Registro Energia 1 contenido]
  where
    -- sin \r ni BOM: el mismo archivo da los mismos registros en Windows y Linux
    contenido = filter (`notElem` "\r\xFEFF") contenido0

analizarEnergia :: Contexto -> Registro -> Analisis
analizarEnergia ctx reg = case parsearJson (regCrudo reg) of
  Left err -> soloProblemas [problema reg Corrupto ("JSON inválido: " ++ err)]
  Right obj -> case (campo "ts" obj >>= comoTexto, campo "tipo" obj >>= comoTexto) of
    (Nothing, _) -> soloProblemas [problema reg Incompleto "Falta el campo \"ts\""]
    (Just ts, tipo) -> case parsearISO ts of
      Nothing -> soloProblemas [problema reg FormatoHora ("Fecha/hora inválida '" ++ ts ++ "'")]
      Just instante -> segunTipo (intervaloExacto instante) tipo obj
  where
    modulos = modulosDe (ctxEstacion ctx)

    segunTipo intervalo tipo obj = case tipo of
      Just "lectura" -> case campo "consumo_kw" obj >>= comoObjeto of
        Nothing -> soloProblemas [problema reg Incompleto "Lectura sin \"consumo_kw\""]
        Just pares -> foldMap (lectura intervalo) pares
      Just "corte" -> case campo "afecta" obj >>= comoArreglo of
        Nothing -> soloProblemas [problema reg Incompleto "Corte sin la lista \"afecta\""]
        Just xs ->
          let nota = maybe "" (" Nota: " ++) (campo "nota" obj >>= comoTexto)
          in foldMap (corte intervalo nota) xs
      Just "restablecido" ->
        soloEventos [(eventoBase reg EnergiaRestablecida intervalo) { evDetalle = "Energía restablecida" }]
      otro -> soloProblemas [problema reg Otro ("Tipo de registro desconocido: " ++ maybe "(sin tipo)" show otro)]

    lectura intervalo (modulo, v) = case comoNumero v of
      Just kw | modulo `elem` modulos ->
        soloEventos [(eventoBase reg LecturaConsumo intervalo)
          { evModulo = Just modulo, evValor = Just kw, evDetalle = "Consumo de " ++ modulo ++ ": " ++ show kw ++ " kW" }]
      Just _ -> soloProblemas [usado Otro ("Módulo desconocido en consumo_kw: " ++ modulo)]
      Nothing -> soloProblemas [usado Corrupto ("Consumo no numérico para " ++ modulo)]

    corte intervalo nota v = case comoTexto v of
      Just modulo | modulo `elem` modulos ->
        soloEventos [(eventoBase reg CorteEnergia intervalo)
          { evModulo = Just modulo, evDetalle = "Corte de energía en " ++ modulo ++ "." ++ nota }]
      _ -> soloProblemas [usado Otro ("Módulo desconocido en \"afecta\": " ++ show v)]

    -- el resto del registro sí se usa; solo se ignora el dato malo
    usado motivo detalle = Problema (refDe reg) motivo detalle Nothing True
