-- | Una sola noción de identidad: convierte los nombres que aparecen en
-- la radio y la bitácora ("Petrov", "jefe", "Luka"...) en la persona de
-- personal.csv, y deja constancia de cómo se decidió.
module Halley.Identidad
  ( Resolucion (..)
  , resolverNombre
  , mencionados
  , personaPorCargo
  ) where

import Data.List (find, nub)
import Halley.Referencia (Persona (..))
import Halley.Texto (levenshtein, normalizar, tokens)
import Halley.Tipos (Confianza (..))

data Resolucion
  = Directa Persona                      -- ^ nombre completo o apellido: así escribe la fuente
  | PorAlias Persona Confianza String    -- ^ otra forma de nombrarla; String = explicación
  | Desconocida
  deriving (Eq, Show)

-- | Máxima distancia de edición para considerar un nombre "parecido".
distanciaMaxima :: Int
distanciaMaxima = 2

-- | Reglas, en orden. La primera que da UN solo candidato gana; si una
-- regla da varios candidatos, no se adivina y se pasa a la siguiente.
--
--   1. nombre completo exacto            -> Directa
--   2. apellido exacto                   -> Directa
--   3. nombre de pila exacto             -> alias confirmado
--   4. palabra del cargo ("jefe")        -> alias confirmado
--   5. nombre o apellido parecido (≤ 2)  -> alias PROBABLE
--   6. nada                              -> Desconocida
resolverNombre :: [Persona] -> String -> Resolucion
resolverNombre personas nombre =
  case filter ((== n) . normalizar . perNombre) personas of
    [p] -> Directa p
    _ -> case unico (\p -> apellido p == n) of
      Just p -> Directa p
      Nothing -> case unico (\p -> pila p == n) of
        Just p -> PorAlias p Confirmada ("'" ++ nombre ++ "' es el nombre de pila de " ++ perNombre p)
        Nothing -> case unico (\p -> n `elem` tokens (perCargo p)) of
          Just p -> PorAlias p Confirmada ("'" ++ nombre ++ "' es el cargo de " ++ perNombre p ++ " (" ++ perCargo p ++ ")")
          Nothing -> case unico parecido of
            Just p -> PorAlias p Probable
              ( "'" ++ nombre ++ "' no está en personal.csv; se parece a " ++ perNombre p
                ++ " (distancia de edición " ++ show (distancia p) ++ "). Identidad probable, no confirmada" )
            Nothing -> Desconocida
  where
    n = normalizar nombre
    pila p = case tokens (perNombre p) of
      (x : _) -> x
      [] -> ""
    apellido p = case tokens (perNombre p) of
      [] -> ""
      xs -> last xs
    distancia p = minimum [levenshtein n (pila p), levenshtein n (apellido p)]
    parecido p = length n >= 3 && distancia p <= distanciaMaxima
    unico cond = case filter cond personas of
      [p] -> Just p
      _   -> Nothing

-- | Personas nombradas en un texto por su nombre de pila o su apellido.
-- No intenta resolver apodos ambiguos como "Doc" o "la doctora".
mencionados :: [Persona] -> String -> [String]
mencionados personas texto =
  nub [perTarjeta p | t <- tokens texto, p <- personas, t `elem` tokens (perNombre p)]

-- | Busca a la persona cuyo cargo contiene una palabra ("jefe").
personaPorCargo :: [Persona] -> String -> Maybe Persona
personaPorCargo personas palabra = find (\p -> normalizar palabra `elem` tokens (perCargo p)) personas
