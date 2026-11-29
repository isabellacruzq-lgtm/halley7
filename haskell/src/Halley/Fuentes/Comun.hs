-- | Funciones compartidas por los lectores de las seis fuentes.
module Halley.Fuentes.Comun
  ( registrosCsv
  , registrosConContinuacion
  , quitarDuplicados
  , conProblema
  ) where

import Data.List (find)
import Halley.Texto (lineasArchivo, recortar)
import Halley.Tipos

-- | Registros de un CSV: cada línea no vacía después de la cabecera.
-- Devuelve también la cabecera, que no es evidencia.
registrosCsv :: Fuente -> String -> (Maybe String, [Registro])
registrosCsv fuente contenido = case filter (not . null . recortar) (lineasArchivo contenido) of
  [] -> (Nothing, [])
  (cabecera : filas) -> (Just cabecera, zipWith (Registro fuente) [1 ..] filas)

-- | Para archivos de texto libre (radio, bitácora): la primera línea es
-- un encabezado; un registro empieza en cada línea que cumple 'esInicio'
-- y las líneas siguientes que no lo cumplen son su continuación.
registrosConContinuacion :: Fuente -> (String -> Bool) -> String -> (Maybe String, [Registro])
registrosConContinuacion fuente esInicio contenido =
  case filter (not . null . recortar) (lineasArchivo contenido) of
    [] -> (Nothing, [])
    (cabecera : resto) -> (Just cabecera, zipWith (Registro fuente) [1 ..] (agrupar resto))
  where
    agrupar = reverse . map (unlinesSinFinal . reverse) . foldl paso []
    paso grupos linea
      | esInicio linea = [linea] : grupos
      | otherwise = case grupos of
          (g : gs) -> (linea : g) : gs
          []       -> [[linea]]    -- texto suelto antes del primer registro
    unlinesSinFinal = foldr1 (\a b -> a ++ "\n" ++ b)

-- | Detecta registros repetidos dentro de una misma fuente. El primero se
-- usa; las copias quedan como DUPLICADO apuntando al original.
quitarDuplicados :: [Registro] -> ([Registro], [Problema])
quitarDuplicados = foldl paso ([], [])
  where
    paso (vistos, problemas) reg =
      case find (mismoContenido reg) vistos of
        Nothing -> (vistos ++ [reg], problemas)
        Just original ->
          ( vistos
          , problemas ++
              [ Problema (refDe reg) Duplicado
                  ("Idéntico al registro " ++ show (regNumero original) ++ " de " ++ archivoFuente (regFuente reg)
                   ++ "; se usa solo el primero")
                  (Just (refDe original)) False ]
          )
    mismoContenido a b = regFuente a == regFuente b && recortar (regCrudo a) == recortar (regCrudo b)

-- | Agrega un problema a un análisis.
conProblema :: Problema -> Analisis -> Analisis
conProblema p an = an { anProblemas = anProblemas an ++ [p] }
