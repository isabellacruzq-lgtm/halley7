-- | Utilidades puras para trabajar con texto.
-- Nada de este módulo hace IO: todas son funciones de String a algo.
module Halley.Texto
  ( recortar
  , dividir
  , lineasArchivo
  , normalizar
  , tokens
  , contiene
  , levenshtein
  , leerNatural
  , leerDecimal
  ) where

import Data.Char (isAlpha, isDigit, isSpace, toLower)
import Data.List (dropWhileEnd, isInfixOf)

-- | Quita espacios al inicio y al final.
recortar :: String -> String
recortar = dropWhileEnd isSpace . dropWhile isSpace

-- | Divide un texto por un separador. dividir ',' "a,b,,c" == ["a","b","","c"]
dividir :: Char -> String -> [String]
dividir sep texto = case break (== sep) texto of
  (antes, [])       -> [antes]
  (antes, _ : resto) -> antes : dividir sep resto

-- | Separa un archivo en líneas, quitando el BOM de UTF-8 y los '\r'
-- de Windows. Así el mismo archivo da el mismo resultado en cualquier sistema.
lineasArchivo :: String -> [String]
lineasArchivo = map (filter (/= '\r')) . lines . filter (/= '\xFEFF')

-- | Minúsculas y sin tildes: "Valcárcel" -> "valcarcel".
-- Sirve para comparar nombres escritos de formas distintas.
normalizar :: String -> String
normalizar = map (quitarTilde . toLower) . recortar
  where
    quitarTilde c = case c of
      'á' -> 'a'
      'é' -> 'e'
      'í' -> 'i'
      'ó' -> 'o'
      'ú' -> 'u'
      'ü' -> 'u'
      'ñ' -> 'n'
      _   -> c

-- | Palabras normalizadas de un texto, ignorando la puntuación.
-- tokens "¿Alguien ha visto a Irene?" == ["alguien","ha","visto","a","irene"]
tokens :: String -> [String]
tokens = words . map (\c -> if isAlpha c then c else ' ') . normalizar

-- | ¿El texto contiene la frase? (sin importar mayúsculas ni tildes)
contiene :: String -> String -> Bool
contiene frase texto = normalizar frase `isInfixOf` normalizar texto

-- | Distancia de edición entre dos palabras (cuántas letras hay que
-- cambiar, quitar o poner). levenshtein "luka" "lucas" == 2
levenshtein :: String -> String -> Int
levenshtein a b = last (foldl siguienteFila [0 .. length a] b)
  where
    siguienteFila filaAnterior@(primero : _) letraB =
      scanl calcular (primero + 1) (zip3 a filaAnterior (tail filaAnterior))
      where
        calcular izquierda (letraA, diagonal, arriba) =
          minimum [arriba + 1, izquierda + 1, diagonal + (if letraA == letraB then 0 else 1)]
    siguienteFila [] _ = []

-- | Lee un número natural escrito solo con dígitos.
leerNatural :: String -> Maybe Integer
leerNatural s
  | not (null s) && all isDigit s = Just (read s)
  | otherwise = Nothing

-- | Lee un decimal como "-38.2" o "12". Devuelve Nothing si no es válido.
leerDecimal :: String -> Maybe Double
leerDecimal s = case s of
  ('-' : resto) -> negate <$> positivo resto
  _             -> positivo s
  where
    positivo t = case break (== '.') t of
      (entero, [])           | esDigitos entero -> Just (read entero)
      (entero, '.' : decima) | esDigitos entero && esDigitos decima -> Just (read (entero ++ "." ++ decima))
      _ -> Nothing
    esDigitos x = not (null x) && all isDigit x
